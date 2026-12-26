package de.foobarmc;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;

/**
 * Zero-dependency, lazy-initialized Beefweb REST client using Java's built-in HttpClient.
 * Creates no background threads or polling loops.
 */
public final class BeefwebClient {
	// Keep commas literal because Beefweb splits list parameters on ',' before percent-decoding
	public static final String QUERY_COLUMNS = "%25artist%25,%25title%25,%25album%25";

	private HttpClient httpClient;

	public record PlayerStatus(
			String state,
			String artist,
			String title,
			String album,
			double position,
			double duration,
			double volumeValue,
			double volumeMin,
			double volumeMax,
			String volumeType,
			boolean muted,
			String playbackMode,
			String playlistId,
			int itemIndex
	) {
		public boolean isPlaying() {
			return "playing".equalsIgnoreCase(state);
		}

		public boolean isPaused() {
			return "paused".equalsIgnoreCase(state);
		}

		public boolean isStopped() {
			return "stopped".equalsIgnoreCase(state);
		}

		public String trackKey() {
			return (playlistId == null ? "" : playlistId) + ":" + itemIndex + ":"
					+ (artist == null ? "" : artist) + ":" + (title == null ? "" : title);
		}

		public int volumePercent() {
			if (muted) {
				return 0;
			}
			double span = volumeMax - volumeMin;
			if (span <= 0.0001) {
				return 100;
			}
			if ("db".equalsIgnoreCase(volumeType)) {
				if (volumeValue <= volumeMin + 0.01) {
					return 0;
				}
				double clamped = Math.min(volumeMax, Math.max(volumeMin, volumeValue));
				return (int) Math.clamp(Math.round(Math.pow(10.0, (clamped - volumeMax) / 20.0) * 100.0), 0, 100);
			}
			return (int) Math.clamp(Math.round(((volumeValue - volumeMin) / span) * 100.0), 0, 100);
		}

		public double percentToRawVolume(int percent) {
			int p = Math.clamp(percent, 0, 100);
			if (p == 0) {
				return volumeMin;
			}
			if ("db".equalsIgnoreCase(volumeType)) {
				double db = volumeMax + 20.0 * Math.log10(p / 100.0);
				return Math.clamp(db, volumeMin, volumeMax);
			}
			return volumeMin + (volumeMax - volumeMin) * (p / 100.0);
		}

		public String formattedTrack() {
			String a = artist == null ? "" : artist.trim();
			String t = title == null ? "" : title.trim();
			if (!a.isEmpty() && !t.isEmpty()) {
				return a + " – " + t;
			}
			if (!t.isEmpty()) {
				return t;
			}
			if (!a.isEmpty()) {
				return a;
			}
			return "";
		}

		public String displayTitle() {
			String t = title == null ? "" : title.trim();
			if (!t.isEmpty()) return t;
			String a = artist == null ? "" : artist.trim();
			if (!a.isEmpty()) return a;
			return isStopped() ? FoobarText.tr("foobarmc.state.stopped") : FoobarText.tr("foobarmc.hud.unknown_track");
		}

		public String formattedTime() {
			if (duration > 0) {
				return formatSeconds(position) + " / " + formatSeconds(duration);
			}
			if (position > 0) {
				return formatSeconds(position);
			}
			return "";
		}

		public String stateLabel() {
			return switch (state == null ? "" : state.toLowerCase(Locale.ROOT)) {
				case "playing" -> FoobarText.tr("foobarmc.state.playing");
				case "paused" -> FoobarText.tr("foobarmc.state.paused");
				case "stopped" -> FoobarText.tr("foobarmc.state.stopped");
				default -> state == null || state.isBlank() ? FoobarText.tr("foobarmc.state.unknown") : state;
			};
		}

		public String stateSymbol() {
			return switch (state == null ? "" : state.toLowerCase(Locale.ROOT)) {
				case "playing" -> "▶";
				case "paused" -> "❚❚";
				case "stopped" -> "■";
				default -> "♪";
			};
		}

		public PlayerStatus withPosition(double newPosition) {
			double clamped = Math.max(0.0, duration > 0 ? Math.min(duration, newPosition) : newPosition);
			return new PlayerStatus(state, artist, title, album, clamped, duration,
					volumeValue, volumeMin, volumeMax, volumeType, muted, playbackMode, playlistId, itemIndex);
		}
	}

	public static final class BeefwebException extends RuntimeException {
		public BeefwebException(String message) {
			super(message);
		}

		public BeefwebException(String message, Throwable cause) {
			super(message, cause);
		}
	}

	public synchronized HttpClient client(FoobarConfig config) {
		if (httpClient == null) {
			int connectMs = Math.min(config.beefwebTimeoutMs, 600);
			// Explicitly use HTTP/1.1 to avoid h2c upgrade issues with Beefweb's embedded HTTP server
			httpClient = HttpClient.newBuilder()
					.version(HttpClient.Version.HTTP_1_1)
					.connectTimeout(Duration.ofMillis(connectMs))
					.build();
		}
		return httpClient;
	}

	public boolean isReachable(FoobarConfig config) {
		try {
			HttpRequest req = requestBuilder(config, "/api/player")
					.timeout(Duration.ofMillis(Math.min(config.beefwebTimeoutMs, 500)))
					.GET()
					.build();
			HttpResponse<Void> resp = client(config).send(req, HttpResponse.BodyHandlers.discarding());
			return resp.statusCode() >= 200 && resp.statusCode() < 300;
		} catch (Exception e) {
			return false;
		}
	}

	public PlayerStatus getStatus(FoobarConfig config) {
		String body = sendGet(config, "/api/query?player=true&trcolumns=" + QUERY_COLUMNS);
		return parsePlayerStatus(body);
	}

	public static PlayerStatus parsePlayerStatus(String body) {
		try {
			JsonObject root = JsonParser.parseString(body).getAsJsonObject();
			return parsePlayerStatus(root);
		} catch (BeefwebException e) {
			throw e;
		} catch (Exception e) {
			throw new BeefwebException("Failed to parse Beefweb JSON: " + e.getMessage(), e);
		}
	}

	public static PlayerStatus parsePlayerStatus(JsonObject root) {
		if (root == null || !root.has("player") || !root.get("player").isJsonObject()) {
			throw new BeefwebException("Unerwartete Beefweb-Antwort (kein 'player'-Objekt).");
		}
		JsonObject player = root.getAsJsonObject("player");

		String state = getString(player, "playbackState", "unknown");
		String playbackMode = "";
		if (player.has("playbackMode") && player.has("playbackModes") && player.get("playbackModes").isJsonArray()) {
			int idx = player.get("playbackMode").getAsInt();
			JsonArray modes = player.getAsJsonArray("playbackModes");
			if (idx >= 0 && idx < modes.size()) {
				playbackMode = modes.get(idx).getAsString();
			}
		}

		String artist = "";
		String title = "";
		String album = "";
		String playlistId = "";
		int itemIndex = -1;
		double position = 0;
		double duration = 0;
		if (player.has("activeItem") && player.get("activeItem").isJsonObject()) {
			JsonObject active = player.getAsJsonObject("activeItem");
			position = getDouble(active, "position", 0);
			duration = getDouble(active, "duration", 0);
			playlistId = getString(active, "playlistId", "");
			itemIndex = getInt(active, "index", -1);
			if (active.has("columns") && active.get("columns").isJsonArray()) {
				JsonArray cols = active.getAsJsonArray("columns");
				if (cols.size() > 0 && !cols.get(0).isJsonNull()) artist = cols.get(0).getAsString();
				if (cols.size() > 1 && !cols.get(1).isJsonNull()) title = cols.get(1).getAsString();
				if (cols.size() > 2 && !cols.get(2).isJsonNull()) album = cols.get(2).getAsString();
			}
		}

		double volVal = 0;
		double volMin = -100;
		double volMax = 0;
		String volType = "db";
		boolean muted = false;
		if (player.has("volume") && player.get("volume").isJsonObject()) {
			JsonObject vol = player.getAsJsonObject("volume");
			volVal = getDouble(vol, "value", 0);
			volMin = getDouble(vol, "min", -100);
			volMax = getDouble(vol, "max", 0);
			volType = getString(vol, "type", "db");
			muted = getBoolean(vol, "isMuted", false);
		}

		return new PlayerStatus(state, artist, title, album, position, duration,
				volVal, volMin, volMax, volType, muted, playbackMode, playlistId, itemIndex);
	}

	/**
	 * Fetches current track artwork bytes, or null if none is available (e.g. HTTP 404).
	 */
	public byte[] fetchArtworkBytes(FoobarConfig config) {
		try {
			HttpRequest req = requestBuilder(config, "/api/artwork/current")
					.timeout(Duration.ofMillis(Math.max(config.beefwebTimeoutMs, 2000)))
					.GET()
					.build();
			HttpResponse<byte[]> resp = client(config).send(req, HttpResponse.BodyHandlers.ofByteArray());
			if (resp.statusCode() >= 200 && resp.statusCode() < 300 && resp.body() != null && resp.body().length > 0) {
				// Basic guard against absurdly huge files (> 8 MB)
				if (resp.body().length <= 8 * 1024 * 1024) {
					return resp.body();
				}
			}
			return null;
		} catch (Exception e) {
			return null;
		}
	}

	public void play(FoobarConfig config) {
		sendPost(config, "/api/player/play");
	}

	public void pause(FoobarConfig config) {
		sendPost(config, "/api/player/pause");
	}

	public String playPause(FoobarConfig config) {
		PlayerStatus status = getStatus(config);
		if (status.isStopped()) {
			sendPost(config, "/api/player/play");
			return "playing";
		}
		sendPost(config, "/api/player/pause/toggle");
		return status.isPlaying() ? "paused" : "playing";
	}

	public void stop(FoobarConfig config) {
		sendPost(config, "/api/player/stop");
	}

	public void next(FoobarConfig config) {
		sendPost(config, "/api/player/next");
	}

	public void previous(FoobarConfig config) {
		sendPost(config, "/api/player/previous");
	}

	public void random(FoobarConfig config) {
		sendPost(config, "/api/player/play/random");
	}

	public int setVolumePercent(FoobarConfig config, int percent) {
		int clamped = Math.clamp(percent, 0, 100);
		PlayerStatus status = getStatus(config);
		double raw = status.percentToRawVolume(clamped);
		String formatted = String.format(Locale.ROOT, "%.2f", raw);
		sendPost(config, "/api/player?volume=" + formatted + (clamped > 0 && status.muted() ? "&isMuted=false" : ""));
		return clamped;
	}

	public int adjustVolumePercent(FoobarConfig config, int deltaPercent) {
		PlayerStatus status = getStatus(config);
		int current = status.muted() ? 0 : status.volumePercent();
		int target = Math.clamp(current + deltaPercent, 0, 100);
		return setVolumePercent(config, target);
	}

	public boolean toggleMute(FoobarConfig config) {
		PlayerStatus status = getStatus(config);
		boolean nextMuted = !status.muted();
		sendPost(config, "/api/player?isMuted=" + nextMuted);
		return nextMuted;
	}

	public double seekAbsolute(FoobarConfig config, double seconds) {
		double target = Math.max(0.0, seconds);
		sendPost(config, "/api/player?position=" + String.format(Locale.ROOT, "%.2f", target));
		return target;
	}

	public double seekRelative(FoobarConfig config, double deltaSeconds) {
		PlayerStatus status = getStatus(config);
		double target = Math.max(0.0, status.position() + deltaSeconds);
		if (status.duration() > 0) {
			target = Math.min(status.duration(), target);
		}
		return seekAbsolute(config, target);
	}

	private String sendGet(FoobarConfig config, String pathAndQuery) {
		try {
			HttpRequest req = requestBuilder(config, pathAndQuery)
					.timeout(Duration.ofMillis(config.beefwebTimeoutMs))
					.GET()
					.build();
			HttpResponse<String> resp = client(config).send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			if (resp.statusCode() == 401 || resp.statusCode() == 403) {
				throw new BeefwebException("Beefweb authentication failed (HTTP " + resp.statusCode() + "). Check /fb beefweb auth.");
			}
			if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
				throw new BeefwebException("Beefweb error (HTTP " + resp.statusCode() + ").");
			}
			return resp.body();
		} catch (BeefwebException e) {
			throw e;
		} catch (Exception e) {
			throw new BeefwebException("Beefweb unreachable (" + config.beefwebUrl + ").", e);
		}
	}

	private void sendPost(FoobarConfig config, String pathAndQuery) {
		try {
			HttpRequest req = requestBuilder(config, pathAndQuery)
					.timeout(Duration.ofMillis(config.beefwebTimeoutMs))
					.POST(HttpRequest.BodyPublishers.noBody())
					.build();
			HttpResponse<Void> resp = client(config).send(req, HttpResponse.BodyHandlers.discarding());
			if (resp.statusCode() == 401 || resp.statusCode() == 403) {
				throw new BeefwebException("Beefweb-Auth fehlgeschlagen (HTTP " + resp.statusCode() + ").");
			}
			if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
				throw new BeefwebException("Beefweb error (HTTP " + resp.statusCode() + ").");
			}
		} catch (BeefwebException e) {
			throw e;
		} catch (Exception e) {
			throw new BeefwebException("Beefweb unreachable (" + config.beefwebUrl + ").", e);
		}
	}

	public HttpRequest.Builder requestBuilder(FoobarConfig config, String pathAndQuery) {
		HttpRequest.Builder builder = HttpRequest.newBuilder()
				.uri(URI.create(config.beefwebUrl + pathAndQuery));
		if (!config.beefwebUsername.isEmpty() || !config.beefwebPassword.isEmpty()) {
			String creds = config.beefwebUsername + ":" + config.beefwebPassword;
			String encoded = Base64.getEncoder().encodeToString(creds.getBytes(StandardCharsets.UTF_8));
			builder.header("Authorization", "Basic " + encoded);
		}
		return builder;
	}

	private static String getString(JsonObject obj, String key, String fallback) {
		JsonElement el = obj.get(key);
		return el != null && !el.isJsonNull() ? el.getAsString() : fallback;
	}

	private static int getInt(JsonObject obj, String key, int fallback) {
		JsonElement el = obj.get(key);
		return el != null && !el.isJsonNull() ? el.getAsInt() : fallback;
	}

	private static double getDouble(JsonObject obj, String key, double fallback) {
		JsonElement el = obj.get(key);
		return el != null && !el.isJsonNull() ? el.getAsDouble() : fallback;
	}

	private static boolean getBoolean(JsonObject obj, String key, boolean fallback) {
		JsonElement el = obj.get(key);
		return el != null && !el.isJsonNull() ? el.getAsBoolean() : fallback;
	}

	public static String formatSeconds(double seconds) {
		long total = Math.max(0, Math.round(seconds));
		long hours = total / 3600;
		long minutes = (total % 3600) / 60;
		long secs = total % 60;
		if (hours > 0) {
			return String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, secs);
		}
		return String.format(Locale.ROOT, "%02d:%02d", minutes, secs);
	}
}
