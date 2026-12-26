package de.foobarmc;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class FoobarConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

	public static final String[] MODES = {"auto", "beefweb", "cli"};
	public static final String[] FEEDBACK_MODES = {"actionbar", "chat", "both", "off"};
	public static final String[] HUD_MODES = {"compact", "card", "minimal", "full"};
	public static final String[] HUD_DESIGNS = {"foobar", "dark", "glass", "vanilla", "clean"};
	public static final String[] HUD_POSITIONS = {"top-left", "top-center", "top-right", "bottom-left", "bottom-right", "custom"};

	// Process & Backend
	public String executablePath = "";
	public List<String> extraLaunchArgs = new ArrayList<>();
	/** "auto" (Beefweb SSE + CLI fallback), "beefweb", or "cli" (0 network) */
	public String mode = "auto";
	public String beefwebUrl = "http://127.0.0.1:8880";
	public String beefwebUsername = "";
	public String beefwebPassword = "";
	public int beefwebTimeoutMs = 1200;
	/** "actionbar", "chat", "both", or "off" */
	public String feedback = "actionbar";
	public int resumeWaitMs = 6000;
	public int exitWaitMs = 3000;
	public boolean forceKillOnExitTimeout = false;
	public boolean hideOnLaunch = false;
	public int seekStepSeconds = 10;
	public int volumeStepPercent = 5;
	public String cliVolumeUpCommand = "Up";
	public String cliVolumeDownCommand = "Down";
	public String cliVolumeMuteCommand = "Mute";

	// HUD Widget (powered by Beefweb SSE — zero polling)
	public boolean hudEnabled = true;
	/** "compact", "card", "minimal", or "full" */
	public String hudMode = "card";
	/** "foobar", "dark", "glass", "vanilla", or "clean" */
	public String hudDesign = "foobar";
	/** "top-left", "top-center", "top-right", "bottom-left", "bottom-right", or "custom" */
	public String hudPosition = "top-left";
	public int hudOffsetX = 8;
	public int hudOffsetY = 8;
	/** Normalized 0.0..1.0 screen position used when hudPosition == "custom" */
	public double hudCustomX = 0.02;
	public double hudCustomY = 0.03;
	public double hudScale = 1.0;
	public int hudOpacity = 90;
	public int hudMaxWidth = 220;
	public boolean hudShowCover = true;
	public boolean hudShowProgress = true;
	public boolean hudShowTime = true;
	public boolean hudShowVolume = false;
	public boolean hudShowWhenPaused = true;
	public boolean hudShowWhenStopped = false;
	public boolean hudHideInF3 = true;
	public boolean hudHideInScreens = false;

	public static Path getConfigPath() {
		return FabricLoader.getInstance().getConfigDir().resolve("foobar-mc.json");
	}

	public static FoobarConfig load() {
		Path path = getConfigPath();
		FoobarConfig config;
		if (Files.isRegularFile(path)) {
			try {
				String json = Files.readString(path, StandardCharsets.UTF_8);
				config = GSON.fromJson(json, FoobarConfig.class);
				if (config == null) {
					config = new FoobarConfig();
				}
			} catch (Exception e) {
				FoobarMcClient.LOGGER.warn("Could not read {}, using defaults: {}", path, e.getMessage());
				config = new FoobarConfig();
			}
		} else {
			config = new FoobarConfig();
			config.executablePath = detectDefaultExecutable();
			config.save();
		}
		config.normalize();
		return config;
	}

	public FoobarConfig copy() {
		FoobarConfig copy = GSON.fromJson(GSON.toJson(this), FoobarConfig.class);
		copy.normalize();
		return copy;
	}

	public void copyFrom(FoobarConfig other) {
		this.executablePath = other.executablePath;
		this.extraLaunchArgs = other.extraLaunchArgs == null ? new ArrayList<>() : new ArrayList<>(other.extraLaunchArgs);
		this.mode = other.mode;
		this.beefwebUrl = other.beefwebUrl;
		this.beefwebUsername = other.beefwebUsername;
		this.beefwebPassword = other.beefwebPassword;
		this.beefwebTimeoutMs = other.beefwebTimeoutMs;
		this.feedback = other.feedback;
		this.resumeWaitMs = other.resumeWaitMs;
		this.exitWaitMs = other.exitWaitMs;
		this.forceKillOnExitTimeout = other.forceKillOnExitTimeout;
		this.hideOnLaunch = other.hideOnLaunch;
		this.seekStepSeconds = other.seekStepSeconds;
		this.volumeStepPercent = other.volumeStepPercent;
		this.cliVolumeUpCommand = other.cliVolumeUpCommand;
		this.cliVolumeDownCommand = other.cliVolumeDownCommand;
		this.cliVolumeMuteCommand = other.cliVolumeMuteCommand;

		this.hudEnabled = other.hudEnabled;
		this.hudMode = other.hudMode;
		this.hudDesign = other.hudDesign;
		this.hudPosition = other.hudPosition;
		this.hudOffsetX = other.hudOffsetX;
		this.hudOffsetY = other.hudOffsetY;
		this.hudCustomX = other.hudCustomX;
		this.hudCustomY = other.hudCustomY;
		this.hudScale = other.hudScale;
		this.hudOpacity = other.hudOpacity;
		this.hudMaxWidth = other.hudMaxWidth;
		this.hudShowCover = other.hudShowCover;
		this.hudShowProgress = other.hudShowProgress;
		this.hudShowTime = other.hudShowTime;
		this.hudShowVolume = other.hudShowVolume;
		this.hudShowWhenPaused = other.hudShowWhenPaused;
		this.hudShowWhenStopped = other.hudShowWhenStopped;
		this.hudHideInF3 = other.hudHideInF3;
		this.hudHideInScreens = other.hudHideInScreens;
		normalize();
	}

	public void resetHudDefaults() {
		this.hudEnabled = true;
		this.hudMode = "card";
		this.hudDesign = "foobar";
		this.hudPosition = "top-left";
		this.hudOffsetX = 8;
		this.hudOffsetY = 8;
		this.hudCustomX = 0.02;
		this.hudCustomY = 0.03;
		this.hudScale = 1.0;
		this.hudOpacity = 90;
		this.hudMaxWidth = 220;
		this.hudShowCover = true;
		this.hudShowProgress = true;
		this.hudShowTime = true;
		this.hudShowVolume = false;
		this.hudShowWhenPaused = true;
		this.hudShowWhenStopped = false;
		this.hudHideInF3 = true;
		this.hudHideInScreens = false;
	}

	public void save() {
		normalize();
		Path path = getConfigPath();
		try {
			Files.createDirectories(path.getParent());
			Files.writeString(path, GSON.toJson(this), StandardCharsets.UTF_8);
		} catch (IOException e) {
			FoobarMcClient.LOGGER.error("Could not save config ({}): {}", path, e.getMessage());
		}
	}

	public void normalize() {
		if (executablePath == null) {
			executablePath = "";
		} else {
			executablePath = stripOuterQuotes(executablePath.trim());
		}
		if (extraLaunchArgs == null) {
			extraLaunchArgs = new ArrayList<>();
		}
		mode = pickOrDefault(mode, MODES, "auto");
		if (beefwebUrl == null || beefwebUrl.isBlank()) {
			beefwebUrl = "http://127.0.0.1:8880";
		} else {
			beefwebUrl = beefwebUrl.trim();
			while (beefwebUrl.endsWith("/")) {
				beefwebUrl = beefwebUrl.substring(0, beefwebUrl.length() - 1);
			}
		}
		if (beefwebUsername == null) beefwebUsername = "";
		if (beefwebPassword == null) beefwebPassword = "";
		beefwebTimeoutMs = Math.clamp(beefwebTimeoutMs, 250, 10000);
		feedback = pickOrDefault(feedback, FEEDBACK_MODES, "actionbar");
		resumeWaitMs = Math.clamp(resumeWaitMs, 1000, 30000);
		exitWaitMs = Math.clamp(exitWaitMs, 500, 15000);
		seekStepSeconds = Math.clamp(seekStepSeconds, 1, 300);
		volumeStepPercent = Math.clamp(volumeStepPercent, 1, 50);
		if (cliVolumeUpCommand == null || cliVolumeUpCommand.isBlank()) cliVolumeUpCommand = "Up";
		if (cliVolumeDownCommand == null || cliVolumeDownCommand.isBlank()) cliVolumeDownCommand = "Down";
		if (cliVolumeMuteCommand == null || cliVolumeMuteCommand.isBlank()) cliVolumeMuteCommand = "Mute";

		hudMode = pickOrDefault(hudMode, HUD_MODES, "card");
		hudDesign = pickOrDefault(hudDesign, HUD_DESIGNS, "foobar");
		hudPosition = pickOrDefault(hudPosition, HUD_POSITIONS, "top-left");
		hudOffsetX = Math.clamp(hudOffsetX, -400, 400);
		hudOffsetY = Math.clamp(hudOffsetY, -400, 400);
		if (Double.isNaN(hudCustomX) || Double.isInfinite(hudCustomX)) hudCustomX = 0.02;
		if (Double.isNaN(hudCustomY) || Double.isInfinite(hudCustomY)) hudCustomY = 0.03;
		hudCustomX = Math.clamp(hudCustomX, 0.0, 1.0);
		hudCustomY = Math.clamp(hudCustomY, 0.0, 1.0);
		if (Double.isNaN(hudScale) || Double.isInfinite(hudScale)) hudScale = 1.0;
		hudScale = Math.clamp(hudScale, 0.6, 1.6);
		hudOpacity = Math.clamp(hudOpacity, 20, 100);
		hudMaxWidth = Math.clamp(hudMaxWidth, 140, 360);
	}

	public boolean isBeefwebStreamAllowed() {
		return hudEnabled && !"cli".equals(mode);
	}

	public String resolveExecutable() {
		if (executablePath != null && !executablePath.isBlank()) {
			Path configured = Path.of(executablePath);
			if (Files.isRegularFile(configured)) {
				return configured.toString();
			}
			return executablePath;
		}
		return detectDefaultExecutable();
	}

	public static String detectDefaultExecutable() {
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		if (os.contains("win")) {
			List<String> candidates = new ArrayList<>();
			addEnvCandidate(candidates, System.getenv("ProgramFiles"), "foobar2000\\foobar2000.exe");
			addEnvCandidate(candidates, System.getenv("ProgramW6432"), "foobar2000\\foobar2000.exe");
			addEnvCandidate(candidates, System.getenv("ProgramFiles(x86)"), "foobar2000\\foobar2000.exe");
			addEnvCandidate(candidates, System.getenv("LOCALAPPDATA"), "Programs\\foobar2000\\foobar2000.exe");
			candidates.add("C:\\Program Files\\foobar2000\\foobar2000.exe");
			candidates.add("C:\\Program Files (x86)\\foobar2000\\foobar2000.exe");

			for (String candidate : candidates) {
				try {
					if (Files.isRegularFile(Path.of(candidate))) {
						return candidate;
					}
				} catch (Exception ignored) {
				}
			}
			return "C:\\Program Files\\foobar2000\\foobar2000.exe";
		}
		return "foobar2000.exe";
	}

	private static void addEnvCandidate(List<String> list, String envValue, String suffix) {
		if (envValue != null && !envValue.isBlank()) {
			String sep = envValue.endsWith("\\") || envValue.endsWith("/") ? "" : "\\";
			list.add(envValue + sep + suffix);
		}
	}

	public static String stripOuterQuotes(String input) {
		if (input.length() >= 2) {
			if ((input.startsWith("\"") && input.endsWith("\""))
					|| (input.startsWith("'") && input.endsWith("'"))) {
				return input.substring(1, input.length() - 1).trim();
			}
		}
		return input;
	}

	private static String pickOrDefault(String value, String[] allowed, String fallback) {
		String low = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
		for (String option : allowed) {
			if (option.equals(low)) {
				return option;
			}
		}
		return fallback;
	}
}
