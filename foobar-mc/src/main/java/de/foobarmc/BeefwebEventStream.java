package de.foobarmc;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.Executor;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;

/**
 * Event-driven Beefweb SSE subscriber (/api/query/updates).
 * Consumes 0% CPU while idle (blocks on socket read) and automatically shuts down
 * when the HUD is disabled or CLI-only mode is selected.
 */
public final class BeefwebEventStream {
	private final BeefwebClient beefweb;
	private final Consumer<CoverUpdate> coverConsumer;
	private final Executor coverExecutor;

	public record CoverUpdate(String trackKey, byte[] imageBytes) {
	}

	private volatile FoobarConfig config;
	private volatile boolean running = false;
	private volatile Thread thread;
	private volatile InputStream activeStream;

	private volatile BeefwebClient.PlayerStatus currentStatus;
	private volatile long statusReceivedAtNanos;
	private volatile boolean connected = false;
	private volatile String lastError = "";
	private volatile String lastCoverKey = "";
	private volatile int generation = 0;

	public BeefwebEventStream(BeefwebClient beefweb, Consumer<CoverUpdate> coverConsumer, Executor coverExecutor) {
		this.beefweb = beefweb;
		this.coverConsumer = coverConsumer;
		this.coverExecutor = coverExecutor;
	}

	public synchronized void applyConfig(FoobarConfig newConfig) {
		boolean urlOrAuthChanged = this.config == null
				|| !this.config.beefwebUrl.equals(newConfig.beefwebUrl)
				|| !this.config.beefwebUsername.equals(newConfig.beefwebUsername)
				|| !this.config.beefwebPassword.equals(newConfig.beefwebPassword);
		boolean coverTurnedOn = this.config != null && !this.config.hudShowCover && newConfig.hudShowCover;

		this.config = newConfig;

		if (!newConfig.isBeefwebStreamAllowed()) {
			stop();
			return;
		}
		if (urlOrAuthChanged) {
			lastCoverKey = "";
			currentStatus = null;
			connected = false;
			restart();
			return;
		}
		if (!running) {
			start();
		} else if (coverTurnedOn && currentStatus != null) {
			lastCoverKey = "";
			maybeFetchCover(newConfig, currentStatus);
		}
	}

	public synchronized void start() {
		if (running || config == null || !config.isBeefwebStreamAllowed()) {
			return;
		}
		running = true;
		final int gen = ++generation;
		Thread t = new Thread(() -> runLoop(gen), "foobar-mc-sse");
		t.setDaemon(true);
		this.thread = t;
		t.start();
	}

	public synchronized void stop() {
		running = false;
		generation++;
		connected = false;
		currentStatus = null;
		lastCoverKey = "";
		closeActiveStream();
		Thread t = this.thread;
		if (t != null) {
			t.interrupt();
			LockSupport.unpark(t);
			this.thread = null;
		}
	}

	public synchronized void restart() {
		stop();
		start();
	}

	public void wakeNow() {
		Thread t = this.thread;
		if (t != null && running) {
			LockSupport.unpark(t);
		} else if (config != null && config.isBeefwebStreamAllowed()) {
			start();
		}
	}

	public boolean isConnected() {
		return connected;
	}

	public String getLastError() {
		return lastError;
	}

	public void publishStatus(BeefwebClient.PlayerStatus status) {
		this.currentStatus = status;
		this.statusReceivedAtNanos = System.nanoTime();
		this.connected = true;
		this.lastError = "";
		FoobarConfig cfg = this.config;
		if (cfg != null && status != null) {
			maybeFetchCover(cfg, status);
		}
	}

	/**
	 * Returns current player status with locally interpolated playback position (0 polling!).
	 */
	public BeefwebClient.PlayerStatus getInterpolatedStatus() {
		BeefwebClient.PlayerStatus snap = this.currentStatus;
		if (snap == null) {
			return null;
		}
		if (!snap.isPlaying()) {
			return snap;
		}
		double elapsed = (System.nanoTime() - statusReceivedAtNanos) / 1_000_000_000.0;
		if (elapsed <= 0) {
			return snap;
		}
		return snap.withPosition(snap.position() + elapsed);
	}

	private void runLoop(int gen) {
		long backoffMs = 2500L;
		while (running && gen == generation) {
			FoobarConfig cfg = this.config;
			if (cfg == null || !cfg.isBeefwebStreamAllowed()) {
				break;
			}
			try {
				// 1. Grab initial snapshot immediately so HUD populates right away
				BeefwebClient.PlayerStatus initial = beefweb.getStatus(cfg);
				if (!running || gen != generation) break;
				publishStatus(initial);
				backoffMs = 2500L;

				// 2. Subscribe to event-driven SSE stream (/api/query/updates)
				HttpRequest req = beefweb.requestBuilder(cfg, "/api/query/updates?player=true&trcolumns=" + BeefwebClient.QUERY_COLUMNS)
						.header("Accept", "text/event-stream")
						.header("Cache-Control", "no-cache")
						.GET()
						.build();

				HttpResponse<InputStream> resp = beefweb.client(cfg).send(req, HttpResponse.BodyHandlers.ofInputStream());
				if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
					closeQuietly(resp.body());
					throw new BeefwebClient.BeefwebException("SSE HTTP " + resp.statusCode());
				}

				try (InputStream is = resp.body();
					 BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
					this.activeStream = is;
					StringBuilder dataBuf = new StringBuilder();
					String line;
					while (running && gen == generation && (line = reader.readLine()) != null) {
						if (line.isEmpty()) {
							if (dataBuf.length() > 0) {
								handleEventData(cfg, dataBuf.toString());
								dataBuf.setLength(0);
							}
							continue;
						}
						if (line.startsWith(":")) {
							// SSE heartbeat comment — ignore
							continue;
						}
						if (line.startsWith("data:")) {
							String payload = line.substring(5);
							if (payload.startsWith(" ")) {
								payload = payload.substring(1);
							}
							if (dataBuf.length() > 0) {
								dataBuf.append('\n');
							}
							dataBuf.append(payload);
						}
					}
				} finally {
					this.activeStream = null;
				}
			} catch (Exception e) {
				if (!running || gen != generation) break;
				String errMsg = e.getMessage() == null ? "Not connected" : e.getMessage();
				if (connected || !errMsg.equals(lastError)) {
					FoobarMcClient.LOGGER.info("Beefweb SSE disconnected ({}): {}", cfg.beefwebUrl, errMsg);
				}
				connected = false;
				currentStatus = null;
				lastError = errMsg;
				coverConsumer.accept(new CoverUpdate("", null));
				lastCoverKey = "";
			}

			if (!running || gen != generation) break;
			// Quiet backoff before next reconnect attempt; wakes instantly on wakeNow()
			LockSupport.parkNanos(backoffMs * 1_000_000L);
			backoffMs = Math.min(backoffMs * 2L, 15_000L);
		}
		if (gen == generation) {
			connected = false;
		}
	}

	private void handleEventData(FoobarConfig cfg, String json) {
		try {
			BeefwebClient.PlayerStatus status = BeefwebClient.parsePlayerStatus(json);
			this.currentStatus = status;
			this.statusReceivedAtNanos = System.nanoTime();
			this.connected = true;
			this.lastError = "";
			maybeFetchCover(cfg, status);
		} catch (Exception e) {
			FoobarMcClient.LOGGER.debug("Failed to parse SSE event: {}", e.getMessage());
		}
	}

	private void maybeFetchCover(FoobarConfig cfg, BeefwebClient.PlayerStatus status) {
		if (!cfg.hudShowCover) {
			return;
		}
		String key = status.isStopped() ? "" : status.trackKey();
		if (key.equals(lastCoverKey)) {
			return;
		}
		lastCoverKey = key;
		if (key.isEmpty()) {
			coverConsumer.accept(new CoverUpdate("", null));
			return;
		}
		// Fetch on lightweight async worker so SSE stream never blocks on artwork I/O
		coverExecutor.execute(() -> {
			byte[] bytes = beefweb.fetchArtworkBytes(cfg);
			if (key.equals(lastCoverKey)) {
				coverConsumer.accept(new CoverUpdate(key, bytes));
			}
		});
	}

	private void closeActiveStream() {
		InputStream is = this.activeStream;
		this.activeStream = null;
		closeQuietly(is);
	}

	private static void closeQuietly(InputStream is) {
		if (is != null) {
			try {
				is.close();
			} catch (Exception ignored) {
			}
		}
	}
}
