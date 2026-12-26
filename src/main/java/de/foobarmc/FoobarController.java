package de.foobarmc;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Lightweight process & playback controller supporting both zero-plugin CLI switches
 * and optional Beefweb HTTP API + event-driven SSE HUD stream.
 */
public final class FoobarController {
	public record ActionResult(boolean ok, String message, boolean forceChat) {
		public static ActionResult ok(String message) {
			return new ActionResult(true, message, false);
		}

		public static ActionResult okChat(String message) {
			return new ActionResult(true, message, true);
		}

		public static ActionResult fail(String message) {
			return new ActionResult(false, message, false);
		}

		public static ActionResult failChat(String message) {
			return new ActionResult(false, message, true);
		}
	}

	private final BeefwebClient beefweb = new BeefwebClient();
	private final BeefwebEventStream eventStream;
	private volatile FoobarConfig config;

	private volatile long cachedPid = -1L;
	private volatile boolean cachedBeefwebReachable = false;

	public FoobarController(FoobarConfig config, BeefwebEventStream eventStream) {
		this.config = config;
		this.eventStream = eventStream;
	}

	public BeefwebClient getBeefweb() {
		return beefweb;
	}

	public FoobarConfig getConfig() {
		return config;
	}

	public void setConfig(FoobarConfig config) {
		this.config = config;
		invalidateBeefwebCache();
	}

	public void invalidateBeefwebCache() {
		cachedPid = -1L;
		cachedBeefwebReachable = false;
	}

	public ActionResult toggleProcess() {
		Optional<ProcessHandle> existing = findProcess();
		if (existing.isPresent()) {
			return exitProcess(existing.get());
		}
		return launchProcess();
	}

	public ActionResult launchProcess() {
		if (findProcess().isPresent()) {
			return ActionResult.ok(FoobarText.tr("foobarmc.msg.already_running"));
		}
		String exe = resolveValidatedExecutable();
		if (exe == null) {
			return missingExecutableResult();
		}
		try {
			List<String> cmd = buildCommand(exe, config.hideOnLaunch ? List.of("/hide") : List.of());
			startDetached(cmd);
			boolean up = waitForProcessState(true, Math.min(config.resumeWaitMs, 4000));
			invalidateBeefwebCache();
			if (eventStream != null) {
				eventStream.wakeNow();
			}
			return ActionResult.ok(FoobarText.tr(up ? "foobarmc.msg.started" : "foobarmc.msg.starting"));
		} catch (IOException e) {
			return ActionResult.fail(FoobarText.tr("foobarmc.msg.launch_failed", e.getMessage()));
		}
	}

	public ActionResult exitProcess() {
		Optional<ProcessHandle> existing = findProcess();
		if (existing.isEmpty()) {
			return ActionResult.ok(FoobarText.tr("foobarmc.msg.not_running"));
		}
		return exitProcess(existing.get());
	}

	private ActionResult exitProcess(ProcessHandle handle) {
		String exe = resolveValidatedExecutable();
		if (exe != null) {
			try {
				runCliSwitch(exe, List.of("/exit"));
			} catch (IOException e) {
				FoobarMcClient.LOGGER.warn("Could not send /exit: {}", e.getMessage());
			}
		} else {
			handle.destroy();
		}

		boolean closed = waitForProcessState(false, config.exitWaitMs);
		invalidateBeefwebCache();
		if (closed) {
			return ActionResult.ok(FoobarText.tr("foobarmc.msg.exited"));
		}
		if (config.forceKillOnExitTimeout) {
			findProcess().ifPresent(ProcessHandle::destroyForcibly);
			waitForProcessState(false, 1500);
			return ActionResult.ok(FoobarText.tr("foobarmc.msg.exited_forced"));
		}
		return ActionResult.fail(FoobarText.tr("foobarmc.msg.exit_timeout"));
	}

	public ActionResult killProcess() {
		Optional<ProcessHandle> existing = findProcess();
		if (existing.isEmpty()) {
			return ActionResult.ok(FoobarText.tr("foobarmc.msg.not_running"));
		}
		boolean requested = existing.get().destroyForcibly();
		boolean closed = waitForProcessState(false, 2500);
		invalidateBeefwebCache();
		if (closed) {
			return ActionResult.ok(FoobarText.tr("foobarmc.msg.killed"));
		}
		return ActionResult.fail(FoobarText.tr(requested ? "foobarmc.msg.kill_pending" : "foobarmc.msg.kill_denied"));
	}

	public ActionResult startOrResumePlayback() {
		Optional<ProcessHandle> existing = findProcess();
		boolean wasRunning = existing.isPresent();
		if (!wasRunning) {
			String exe = resolveValidatedExecutable();
			if (exe == null) {
				return missingExecutableResult();
			}
			try {
				List<String> args = config.hideOnLaunch ? List.of("/hide") : List.of();
				startDetached(buildCommand(exe, args));
			} catch (IOException e) {
				return ActionResult.fail(FoobarText.tr("foobarmc.msg.launch_failed", e.getMessage()));
			}

			boolean started = waitForProcessState(true, config.resumeWaitMs);
			if (!started) {
				return ActionResult.fail(FoobarText.tr("foobarmc.msg.start_timeout"));
			}
			invalidateBeefwebCache();

			if ("beefweb".equals(config.mode)) {
				waitForBeefweb(Math.min(config.resumeWaitMs, 4000));
			} else {
				sleepQuietly(650);
			}
			if (eventStream != null) {
				eventStream.wakeNow();
			}
			existing = findProcess();
		}

		if (existing.isPresent() && shouldUseBeefweb(existing.get())) {
			try {
				BeefwebClient.PlayerStatus before = beefweb.getStatus(config);
				if (before.isPlaying()) {
					publishToStream(before);
					String track = before.formattedTrack();
					return ActionResult.ok(track.isEmpty()
							? FoobarText.tr("foobarmc.msg.already_playing")
							: FoobarText.tr("foobarmc.msg.already_playing_track", track));
				}
				beefweb.play(config);
				String track = tryReadAndPublishTrack(wasRunning ? 120 : 250);
				if (wasRunning) {
					return ActionResult.ok(track.isEmpty()
							? FoobarText.tr("foobarmc.msg.resumed")
							: FoobarText.tr("foobarmc.msg.resumed_track", track));
				}
				return ActionResult.ok(track.isEmpty()
						? FoobarText.tr("foobarmc.msg.started_playing")
						: FoobarText.tr("foobarmc.msg.started_playing_track", track));
			} catch (BeefwebClient.BeefwebException e) {
				if ("beefweb".equals(config.mode)) {
					return ActionResult.fail(e.getMessage());
				}
			}
		}

		ActionResult cli = sendCliSwitch("/play");
		if (!cli.ok()) {
			return cli;
		}
		return ActionResult.ok(FoobarText.tr(wasRunning ? "foobarmc.msg.resumed" : "foobarmc.msg.started_resumed"));
	}

	public ActionResult pause() {
		return playbackAction(FoobarText.tr("foobarmc.msg.paused"), beefweb::pause, "/pause");
	}

	public ActionResult playPause() {
		Optional<ProcessHandle> proc = findProcess();
		if (proc.isEmpty()) {
			return ActionResult.fail(FoobarText.tr("foobarmc.msg.not_running_start"));
		}
		if (shouldUseBeefweb(proc.get())) {
			try {
				String newState = beefweb.playPause(config);
				String track = tryReadAndPublishTrack(100);
				if ("playing".equals(newState)) {
					return ActionResult.ok(track.isEmpty()
							? FoobarText.tr("foobarmc.msg.resumed")
							: FoobarText.tr("foobarmc.msg.resumed_track", track));
				}
				return ActionResult.ok(track.isEmpty()
						? FoobarText.tr("foobarmc.msg.paused")
						: FoobarText.tr("foobarmc.msg.paused_track", track));
			} catch (BeefwebClient.BeefwebException e) {
				if ("beefweb".equals(config.mode)) {
					return ActionResult.fail(e.getMessage());
				}
			}
		}
		return sendCliSwitch("/playpause", FoobarText.tr("foobarmc.msg.toggled"));
	}

	public ActionResult stopPlayback() {
		return playbackAction(FoobarText.tr("foobarmc.msg.stopped"), beefweb::stop, "/stop");
	}

	public ActionResult next() {
		return playbackActionWithTrack(FoobarText.tr("foobarmc.msg.next"), beefweb::next, "/next");
	}

	public ActionResult previous() {
		return playbackActionWithTrack(FoobarText.tr("foobarmc.msg.prev"), beefweb::previous, "/prev");
	}

	public ActionResult random() {
		return playbackActionWithTrack(FoobarText.tr("foobarmc.msg.random"), beefweb::random, "/rand");
	}

	public ActionResult showWindow() {
		return requireRunningCli("/show", FoobarText.tr("foobarmc.msg.shown"));
	}

	public ActionResult hideWindow() {
		return requireRunningCli("/hide", FoobarText.tr("foobarmc.msg.hidden"));
	}

	public ActionResult customMenuCommand(String commandName) {
		if (commandName == null || commandName.isBlank()) {
			return ActionResult.fail(FoobarText.tr("foobarmc.msg.no_menu_cmd"));
		}
		return requireRunningCli("/command:" + commandName.trim(),
				FoobarText.tr("foobarmc.msg.menu_cmd_sent", commandName.trim()));
	}

	public ActionResult volumeUp() {
		Optional<ProcessHandle> proc = findProcess();
		if (proc.isEmpty()) {
			return ActionResult.fail(FoobarText.tr("foobarmc.msg.not_running"));
		}
		if (shouldUseBeefweb(proc.get())) {
			try {
				int pct = beefweb.adjustVolumePercent(config, config.volumeStepPercent);
				return ActionResult.ok(FoobarText.tr("foobarmc.msg.volume", pct));
			} catch (BeefwebClient.BeefwebException e) {
				if ("beefweb".equals(config.mode)) {
					return ActionResult.fail(e.getMessage());
				}
			}
		}
		return sendCliSwitch("/command:" + config.cliVolumeUpCommand, FoobarText.tr("foobarmc.msg.vol_up"));
	}

	public ActionResult volumeDown() {
		Optional<ProcessHandle> proc = findProcess();
		if (proc.isEmpty()) {
			return ActionResult.fail(FoobarText.tr("foobarmc.msg.not_running"));
		}
		if (shouldUseBeefweb(proc.get())) {
			try {
				int pct = beefweb.adjustVolumePercent(config, -config.volumeStepPercent);
				return ActionResult.ok(FoobarText.tr("foobarmc.msg.volume", pct));
			} catch (BeefwebClient.BeefwebException e) {
				if ("beefweb".equals(config.mode)) {
					return ActionResult.fail(e.getMessage());
				}
			}
		}
		return sendCliSwitch("/command:" + config.cliVolumeDownCommand, FoobarText.tr("foobarmc.msg.vol_down"));
	}

	public ActionResult toggleMute() {
		Optional<ProcessHandle> proc = findProcess();
		if (proc.isEmpty()) {
			return ActionResult.fail(FoobarText.tr("foobarmc.msg.not_running"));
		}
		if (shouldUseBeefweb(proc.get())) {
			try {
				boolean muted = beefweb.toggleMute(config);
				return ActionResult.ok(FoobarText.tr(muted ? "foobarmc.msg.muted" : "foobarmc.msg.unmuted"));
			} catch (BeefwebClient.BeefwebException e) {
				if ("beefweb".equals(config.mode)) {
					return ActionResult.fail(e.getMessage());
				}
			}
		}
		return sendCliSwitch("/command:" + config.cliVolumeMuteCommand, FoobarText.tr("foobarmc.msg.mute_toggled"));
	}

	public ActionResult setVolumePercent(int percent) {
		Optional<ProcessHandle> proc = findProcess();
		if (proc.isEmpty()) {
			return ActionResult.fail(FoobarText.tr("foobarmc.msg.not_running"));
		}
		if (!shouldUseBeefweb(proc.get())) {
			return ActionResult.failChat(FoobarText.tr("foobarmc.msg.vol_needs_beefweb"));
		}
		try {
			int applied = beefweb.setVolumePercent(config, percent);
			return ActionResult.ok(FoobarText.tr("foobarmc.msg.volume", applied));
		} catch (BeefwebClient.BeefwebException e) {
			return ActionResult.fail(e.getMessage());
		}
	}

	public ActionResult seek(String rawValue) {
		Optional<ProcessHandle> proc = findProcess();
		if (proc.isEmpty()) {
			return ActionResult.fail(FoobarText.tr("foobarmc.msg.not_running"));
		}
		if (!shouldUseBeefweb(proc.get())) {
			return ActionResult.failChat(FoobarText.tr("foobarmc.msg.seek_needs_beefweb"));
		}
		String val = rawValue.trim();
		try {
			double target;
			if (val.startsWith("+") || val.startsWith("-")) {
				double delta = Double.parseDouble(val);
				target = beefweb.seekRelative(config, delta);
			} else {
				double abs = parseTimeOrSeconds(val);
				target = beefweb.seekAbsolute(config, abs);
			}
			tryReadAndPublishTrack(60);
			return ActionResult.ok(FoobarText.tr("foobarmc.msg.position", BeefwebClient.formatSeconds(target)));
		} catch (NumberFormatException e) {
			return ActionResult.fail(FoobarText.tr("foobarmc.msg.invalid_time"));
		} catch (BeefwebClient.BeefwebException e) {
			return ActionResult.fail(e.getMessage());
		}
	}

	public ActionResult getStatus() {
		Optional<ProcessHandle> proc = findProcess();
		if (proc.isEmpty()) {
			return ActionResult.okChat(FoobarText.tr("foobarmc.msg.status_stopped", config.mode));
		}
		long pid = proc.get().pid();
		if (shouldUseBeefweb(proc.get())) {
			try {
				BeefwebClient.PlayerStatus s = beefweb.getStatus(config);
				publishToStream(s);
				StringBuilder sb = new StringBuilder();
				sb.append(s.stateLabel());
				String track = s.formattedTrack();
				if (!track.isEmpty()) {
					sb.append(" | ").append(track);
				}
				String time = s.formattedTime();
				if (!time.isEmpty()) {
					sb.append(" [").append(time).append("]");
				}
				sb.append(" | Vol: ").append(s.muted() ? FoobarText.tr("foobarmc.hud.mute") : s.volumePercent() + "%");
				if (s.playbackMode() != null && !s.playbackMode().isBlank() && !"Default".equalsIgnoreCase(s.playbackMode())) {
					sb.append(" | ").append(s.playbackMode());
				}
				return ActionResult.okChat(sb.toString());
			} catch (BeefwebClient.BeefwebException e) {
				if ("beefweb".equals(config.mode)) {
					return ActionResult.failChat(FoobarText.tr("foobarmc.msg.status_bw_err", pid, e.getMessage()));
				}
			}
		}
		return ActionResult.okChat(FoobarText.tr(
				"cli".equals(config.mode) ? "foobarmc.msg.status_running_cli" : "foobarmc.msg.status_running_nobw",
				pid, config.mode));
	}

	public ActionResult testBeefweb() {
		invalidateBeefwebCache();
		if (beefweb.isReachable(config)) {
			try {
				BeefwebClient.PlayerStatus s = beefweb.getStatus(config);
				publishToStream(s);
				if (eventStream != null) {
					eventStream.wakeNow();
				}
				String track = s.formattedTrack();
				String summary = s.stateLabel() + (track.isEmpty() ? "" : ": " + track);
				return ActionResult.okChat(FoobarText.tr("foobarmc.msg.bw_ok", config.beefwebUrl, summary));
			} catch (BeefwebClient.BeefwebException e) {
				return ActionResult.failChat(FoobarText.tr("foobarmc.msg.bw_err", e.getMessage()));
			}
		}
		return ActionResult.failChat(FoobarText.tr("foobarmc.msg.bw_unreachable", config.beefwebUrl));
	}

	public Optional<ProcessHandle> findProcess() {
		long selfPid = ProcessHandle.current().pid();
		String exe = config.resolveExecutable();
		String normalizedExe = normalizePath(exe);
		String exeName = extractFileName(normalizedExe);
		String matchName = exeName.isEmpty() ? "foobar2000.exe" : exeName;

		return ProcessHandle.allProcesses()
				.filter(ph -> ph.pid() != selfPid)
				.filter(ProcessHandle::isAlive)
				.filter(ph -> {
					Optional<String> cmd = ph.info().command();
					if (cmd.isEmpty()) {
						return false;
					}
					String normCmd = normalizePath(cmd.get());
					if (!normalizedExe.isEmpty() && normCmd.equals(normalizedExe)) {
						return true;
					}
					return normCmd.endsWith("/" + matchName) || normCmd.equals(matchName);
				})
				.findFirst();
	}

	private boolean shouldUseBeefweb(ProcessHandle proc) {
		return switch (config.mode) {
			case "beefweb" -> true;
			case "auto" -> {
				if (eventStream != null && eventStream.isConnected()) {
					yield true;
				}
				long pid = proc.pid();
				if (cachedPid == pid) {
					yield cachedBeefwebReachable;
				}
				boolean ok = beefweb.isReachable(config);
				cachedPid = pid;
				cachedBeefwebReachable = ok;
				yield ok;
			}
			default -> false;
		};
	}

	private ActionResult playbackAction(String okMessage, java.util.function.Consumer<FoobarConfig> beefwebAction, String cliSwitch) {
		Optional<ProcessHandle> proc = findProcess();
		if (proc.isEmpty()) {
			return ActionResult.fail(FoobarText.tr("foobarmc.msg.not_running_start"));
		}
		if (shouldUseBeefweb(proc.get())) {
			try {
				beefwebAction.accept(config);
				tryReadAndPublishTrack(80);
				return ActionResult.ok(okMessage);
			} catch (BeefwebClient.BeefwebException e) {
				if ("beefweb".equals(config.mode)) {
					return ActionResult.fail(e.getMessage());
				}
			}
		}
		return sendCliSwitch(cliSwitch, okMessage);
	}

	private ActionResult playbackActionWithTrack(String prefix, java.util.function.Consumer<FoobarConfig> beefwebAction, String cliSwitch) {
		Optional<ProcessHandle> proc = findProcess();
		if (proc.isEmpty()) {
			return ActionResult.fail(FoobarText.tr("foobarmc.msg.not_running_start"));
		}
		if (shouldUseBeefweb(proc.get())) {
			try {
				beefwebAction.accept(config);
				String track = tryReadAndPublishTrack(140);
				return ActionResult.ok(track.isEmpty() ? prefix + "." : prefix + ": " + track);
			} catch (BeefwebClient.BeefwebException e) {
				if ("beefweb".equals(config.mode)) {
					return ActionResult.fail(e.getMessage());
				}
			}
		}
		return sendCliSwitch(cliSwitch, prefix + ".");
	}

	private void publishToStream(BeefwebClient.PlayerStatus status) {
		if (eventStream != null && status != null) {
			eventStream.publishStatus(status);
		}
	}

	private String tryReadAndPublishTrack(long delayMs) {
		if (delayMs > 0) {
			sleepQuietly(delayMs);
		}
		try {
			BeefwebClient.PlayerStatus s = beefweb.getStatus(config);
			publishToStream(s);
			return s.formattedTrack();
		} catch (Exception ignored) {
			return "";
		}
	}

	private ActionResult requireRunningCli(String cliSwitch, String okMessage) {
		if (findProcess().isEmpty()) {
			return ActionResult.fail(FoobarText.tr("foobarmc.msg.not_running"));
		}
		return sendCliSwitch(cliSwitch, okMessage);
	}

	private ActionResult sendCliSwitch(String cliSwitch) {
		return sendCliSwitch(cliSwitch, "OK");
	}

	private ActionResult sendCliSwitch(String cliSwitch, String okMessage) {
		String exe = resolveValidatedExecutable();
		if (exe == null) {
			return missingExecutableResult();
		}
		try {
			runCliSwitch(exe, List.of(cliSwitch));
			return ActionResult.ok(okMessage);
		} catch (IOException e) {
			return ActionResult.fail(FoobarText.tr("foobarmc.msg.cli_error", e.getMessage()));
		}
	}

	private void runCliSwitch(String exe, List<String> args) throws IOException {
		Process p = new ProcessBuilder(buildCommand(exe, args))
				.redirectInput(ProcessBuilder.Redirect.PIPE)
				.redirectOutput(ProcessBuilder.Redirect.DISCARD)
				.redirectError(ProcessBuilder.Redirect.DISCARD)
				.start();
		try {
			p.getOutputStream().close();
		} catch (IOException ignored) {
		}
		try {
			p.waitFor(3, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private void startDetached(List<String> command) throws IOException {
		Process p = new ProcessBuilder(command)
				.redirectOutput(ProcessBuilder.Redirect.DISCARD)
				.redirectError(ProcessBuilder.Redirect.DISCARD)
				.start();
		try {
			p.getOutputStream().close();
		} catch (IOException ignored) {
		}
	}

	private List<String> buildCommand(String exe, List<String> args) {
		List<String> cmd = new ArrayList<>();
		if (config.extraLaunchArgs != null) {
			for (String prefix : config.extraLaunchArgs) {
				if (prefix != null && !prefix.isBlank()) {
					cmd.add(prefix);
				}
			}
		}
		cmd.add(exe);
		cmd.addAll(args);
		return cmd;
	}

	private String resolveValidatedExecutable() {
		String exe = config.resolveExecutable();
		if (exe == null || exe.isBlank()) {
			return null;
		}
		if (exe.contains("\\") || exe.contains("/")) {
			try {
				if (Files.isRegularFile(Path.of(exe))) {
					return exe;
				}
			} catch (Exception ignored) {
			}
			return null;
		}
		return exe;
	}

	private ActionResult missingExecutableResult() {
		return ActionResult.failChat(FoobarText.tr("foobarmc.msg.exe_missing", config.resolveExecutable()));
	}

	private boolean waitForProcessState(boolean expectRunning, int timeoutMs) {
		long deadline = System.currentTimeMillis() + timeoutMs;
		while (System.currentTimeMillis() < deadline) {
			if (findProcess().isPresent() == expectRunning) {
				return true;
			}
			sleepQuietly(180);
		}
		return findProcess().isPresent() == expectRunning;
	}

	private void waitForBeefweb(int timeoutMs) {
		long deadline = System.currentTimeMillis() + timeoutMs;
		while (System.currentTimeMillis() < deadline) {
			if (beefweb.isReachable(config)) {
				return;
			}
			sleepQuietly(250);
		}
	}

	private static void sleepQuietly(long ms) {
		try {
			Thread.sleep(ms);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private static double parseTimeOrSeconds(String input) {
		if (input.contains(":")) {
			String[] parts = input.split(":");
			if (parts.length == 2) {
				return Integer.parseInt(parts[0]) * 60.0 + Double.parseDouble(parts[1]);
			}
			if (parts.length == 3) {
				return Integer.parseInt(parts[0]) * 3600.0 + Integer.parseInt(parts[1]) * 60.0 + Double.parseDouble(parts[2]);
			}
			throw new NumberFormatException("Invalid time format");
		}
		return Double.parseDouble(input);
	}

	private static String normalizePath(String path) {
		if (path == null) return "";
		return path.trim().replace('\\', '/').toLowerCase(Locale.ROOT);
	}

	private static String extractFileName(String normalizedPath) {
		int idx = normalizedPath.lastIndexOf('/');
		return idx >= 0 ? normalizedPath.substring(idx + 1) : normalizedPath;
	}
}
