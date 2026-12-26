package de.foobarmc;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

public final class FoobarMcClient implements ClientModInitializer {
	public static final String MOD_ID = "foobarmc";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private static FoobarConfig config;
	private static BeefwebEventStream eventStream;
	private static FoobarController controller;

	private static final ThreadPoolExecutor EXECUTOR = createExecutor();

	private static ThreadPoolExecutor createExecutor() {
		ThreadPoolExecutor exec = new ThreadPoolExecutor(
				1, 1, 15L, TimeUnit.SECONDS,
				new LinkedBlockingQueue<>(),
				r -> {
					Thread t = new Thread(r, "foobar-mc-worker");
					t.setDaemon(true);
					return t;
				}
		);
		exec.allowCoreThreadTimeOut(true);
		return exec;
	}

	@Override
	public void onInitializeClient() {
		config = FoobarConfig.load();
		BeefwebClient beefweb = new BeefwebClient();
		eventStream = new BeefwebEventStream(beefweb,
				update -> FoobarHudRenderer.updateCoverBytes(update.imageBytes()),
				FoobarMcClient::runSilent);
		controller = new FoobarController(config, eventStream);

		FoobarCommands.register(controller);
		FoobarKeybinds.register(controller);
		FoobarHudRenderer.register(eventStream);

		eventStream.applyConfig(config);
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> eventStream.stop());

		LOGGER.info("foobar-mc initialized (mode: {}, HUD: {}/{}/{}, path: {})",
				config.mode, config.hudEnabled ? "on" : "off", config.hudMode, config.hudDesign, config.resolveExecutable());
	}

	public static FoobarConfig getConfig() {
		return config;
	}

	public static BeefwebEventStream getEventStream() {
		return eventStream;
	}

	public static void onConfigUpdated() {
		if (controller != null) {
			controller.setConfig(config);
		}
		if (eventStream != null) {
			eventStream.applyConfig(config);
		}
	}

	public static void reloadConfig() {
		config = FoobarConfig.load();
		onConfigUpdated();
	}

	public static void toggleHud() {
		if (config == null) return;
		config.hudEnabled = !config.hudEnabled;
		boolean autoSwitched = false;
		if (config.hudEnabled && "cli".equals(config.mode)) {
			config.mode = "auto";
			autoSwitched = true;
		}
		config.save();
		onConfigUpdated();
		String msg = FoobarText.tr("foobarmc.msg.hud_state",
				FoobarText.tr(config.hudEnabled ? "foobarmc.common.on" : "foobarmc.common.off"));
		if (autoSwitched) {
			msg += " · " + FoobarText.tr("foobarmc.gui.auto_switched");
		}
		deliverFeedback(FoobarController.ActionResult.ok(msg));
	}

	public static void openSettingsScreen() {
		Minecraft mc = Minecraft.getInstance();
		mc.gui.setScreen(new FoobarSettingsScreen(mc.gui.screen()));
	}

	public static void openSettingsScreenDeferred() {
		Minecraft mc = Minecraft.getInstance();
		mc.execute(() -> mc.gui.setScreen(new FoobarSettingsScreen(mc.gui.screen())));
	}

	public static void openHudMoveScreenDeferred() {
		Minecraft mc = Minecraft.getInstance();
		mc.execute(() -> mc.gui.setScreen(new FoobarHudMoveScreen(mc.gui.screen(), config, true)));
	}

	public static void runSilent(Runnable task) {
		EXECUTOR.execute(() -> {
			try {
				task.run();
			} catch (Exception e) {
				LOGGER.debug("Background task error: {}", e.getMessage());
			}
		});
	}

	public static void runAsync(Supplier<FoobarController.ActionResult> action) {
		EXECUTOR.execute(() -> {
			FoobarController.ActionResult result;
			try {
				result = action.get();
			} catch (Exception e) {
				LOGGER.error("Error running foobar action", e);
				result = FoobarController.ActionResult.fail(FoobarText.tr("foobarmc.msg.unexpected_err", e.getMessage()));
			}
			deliverFeedback(result);
		});
	}

	private static void deliverFeedback(FoobarController.ActionResult result) {
		Minecraft mc = Minecraft.getInstance();
		mc.execute(() -> {
			if (mc.player == null || config == null) {
				return;
			}
			String mode = config.feedback;
			if ("off".equals(mode) && !result.forceChat()) {
				return;
			}

			Component msg = Component.literal("[foobar] ")
					.withStyle(ChatFormatting.GOLD)
					.append(Component.literal(result.message())
							.withStyle(result.ok() ? ChatFormatting.GREEN : ChatFormatting.RED));

			if (result.forceChat() || "chat".equals(mode)) {
				mc.player.sendSystemMessage(msg);
			} else if ("both".equals(mode)) {
				mc.player.sendOverlayMessage(msg);
				mc.player.sendSystemMessage(msg);
			} else {
				mc.player.sendOverlayMessage(msg);
			}
		});
	}
}
