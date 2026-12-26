package de.foobarmc;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Supplier;

public final class FoobarCommands {
	private FoobarCommands() {
	}

	public static void register(FoobarController controller) {
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) -> {
			dispatcher.register(buildRoot("foobar", controller));
			dispatcher.register(buildRoot("fb", controller));
		});
	}

	private static LiteralArgumentBuilder<FabricClientCommandSource> buildRoot(String rootName, FoobarController controller) {
		LiteralArgumentBuilder<FabricClientCommandSource> hudNode = ClientCommands.literal("hud")
				.executes(ctx -> {
					FoobarMcClient.toggleHud();
					return Command.SINGLE_SUCCESS;
				})
				.then(ClientCommands.literal("on").executes(ctx -> setHudEnabled(ctx.getSource(), controller, true)))
				.then(ClientCommands.literal("off").executes(ctx -> setHudEnabled(ctx.getSource(), controller, false)))
				.then(ClientCommands.literal("move").executes(ctx -> {
					FoobarMcClient.openHudMoveScreenDeferred();
					return Command.SINGLE_SUCCESS;
				}))
				.then(ClientCommands.literal("drag").executes(ctx -> {
					FoobarMcClient.openHudMoveScreenDeferred();
					return Command.SINGLE_SUCCESS;
				}))
				.then(ClientCommands.literal("status").executes(ctx -> showHudDiagnostics(ctx.getSource(), controller)))
				.then(buildChoiceNode("mode", FoobarConfig.HUD_MODES, v -> {
					FoobarConfig cfg = controller.getConfig();
					cfg.hudMode = v;
					cfg.save();
					FoobarMcClient.onConfigUpdated();
				}, "foobarmc.gui.mode"))
				.then(buildChoiceNode("design", FoobarConfig.HUD_DESIGNS, v -> {
					FoobarConfig cfg = controller.getConfig();
					cfg.hudDesign = v;
					cfg.save();
					FoobarMcClient.onConfigUpdated();
				}, "foobarmc.gui.design"))
				.then(buildChoiceNode("pos", FoobarConfig.HUD_POSITIONS, v -> {
					FoobarConfig cfg = controller.getConfig();
					cfg.hudPosition = v;
					cfg.save();
					FoobarMcClient.onConfigUpdated();
				}, "foobarmc.gui.position"))
				.then(ClientCommands.literal("cover")
						.then(ClientCommands.literal("on").executes(ctx -> setHudCover(ctx.getSource(), controller, true)))
						.then(ClientCommands.literal("off").executes(ctx -> setHudCover(ctx.getSource(), controller, false))));

		return ClientCommands.literal(rootName)
				.requires(FabricClientCommandSource::attended)
				.executes(ctx -> async(controller::toggleProcess))
				.then(ClientCommands.literal("start").executes(ctx -> async(controller::startOrResumePlayback)))
				.then(ClientCommands.literal("play").executes(ctx -> async(controller::startOrResumePlayback)))
				.then(ClientCommands.literal("pause").executes(ctx -> async(controller::pause)))
				.then(ClientCommands.literal("toggle").executes(ctx -> async(controller::playPause)))
				.then(ClientCommands.literal("pp").executes(ctx -> async(controller::playPause)))
				.then(ClientCommands.literal("stop").executes(ctx -> async(controller::stopPlayback)))
				.then(ClientCommands.literal("next").executes(ctx -> async(controller::next)))
				.then(ClientCommands.literal("prev").executes(ctx -> async(controller::previous)))
				.then(ClientCommands.literal("rand").executes(ctx -> async(controller::random)))
				.then(ClientCommands.literal("random").executes(ctx -> async(controller::random)))
				.then(ClientCommands.literal("show").executes(ctx -> async(controller::showWindow)))
				.then(ClientCommands.literal("hide").executes(ctx -> async(controller::hideWindow)))
				.then(ClientCommands.literal("launch").executes(ctx -> async(controller::launchProcess)))
				.then(ClientCommands.literal("exit").executes(ctx -> async(controller::exitProcess)))
				.then(ClientCommands.literal("quit").executes(ctx -> async(controller::exitProcess)))
				.then(ClientCommands.literal("kill").executes(ctx -> async(controller::killProcess)))
				.then(ClientCommands.literal("status").executes(ctx -> async(controller::getStatus)))
				.then(ClientCommands.literal("now").executes(ctx -> async(controller::getStatus)))
				.then(hudNode)
				.then(ClientCommands.literal("settings").executes(ctx -> openGui()))
				.then(ClientCommands.literal("gui").executes(ctx -> openGui()))
				.then(ClientCommands.literal("menu").executes(ctx -> openGui()))
				.then(ClientCommands.literal("vol")
						.then(ClientCommands.literal("up").executes(ctx -> async(controller::volumeUp)))
						.then(ClientCommands.literal("down").executes(ctx -> async(controller::volumeDown)))
						.then(ClientCommands.literal("mute").executes(ctx -> async(controller::toggleMute)))
						.then(ClientCommands.argument("percent", IntegerArgumentType.integer(0, 100))
								.executes(ctx -> {
									int pct = IntegerArgumentType.getInteger(ctx, "percent");
									return async(() -> controller.setVolumePercent(pct));
								})))
				.then(ClientCommands.literal("seek")
						.then(ClientCommands.argument("position", StringArgumentType.word())
								.executes(ctx -> {
									String pos = StringArgumentType.getString(ctx, "position");
									return async(() -> controller.seek(pos));
								})))
				.then(ClientCommands.literal("cmd")
						.then(ClientCommands.argument("menuCommand", StringArgumentType.greedyString())
								.executes(ctx -> {
									String menuCmd = StringArgumentType.getString(ctx, "menuCommand");
									return async(() -> controller.customMenuCommand(menuCmd));
								})))
				.then(ClientCommands.literal("path")
						.executes(ctx -> showPath(ctx.getSource(), controller.getConfig()))
						.then(ClientCommands.argument("executablePath", StringArgumentType.greedyString())
								.executes(ctx -> {
									String raw = FoobarConfig.stripOuterQuotes(StringArgumentType.getString(ctx, "executablePath").trim());
									FoobarConfig cfg = controller.getConfig();
									cfg.executablePath = raw;
									cfg.save();
									FoobarMcClient.onConfigUpdated();
									return showPath(ctx.getSource(), cfg);
								})))
				.then(ClientCommands.literal("mode")
						.executes(ctx -> {
							ctx.getSource().sendFeedback(prefix()
									.append(FoobarText.comp("foobarmc.msg.mode_current", controller.getConfig().mode)
											.withStyle(ChatFormatting.GRAY)));
							return Command.SINGLE_SUCCESS;
						})
						.then(ClientCommands.literal("cli").executes(ctx -> setMode(ctx.getSource(), controller, "cli")))
						.then(ClientCommands.literal("auto").executes(ctx -> setMode(ctx.getSource(), controller, "auto")))
						.then(ClientCommands.literal("beefweb").executes(ctx -> setMode(ctx.getSource(), controller, "beefweb"))))
				.then(ClientCommands.literal("beefweb")
						.then(ClientCommands.literal("on").executes(ctx -> {
							setMode(ctx.getSource(), controller, "auto");
							return async(controller::testBeefweb);
						}))
						.then(ClientCommands.literal("off").executes(ctx -> setMode(ctx.getSource(), controller, "cli")))
						.then(ClientCommands.literal("test").executes(ctx -> async(controller::testBeefweb)))
						.then(ClientCommands.literal("url")
								.then(ClientCommands.argument("url", StringArgumentType.greedyString())
										.executes(ctx -> {
											FoobarConfig cfg = controller.getConfig();
											cfg.beefwebUrl = StringArgumentType.getString(ctx, "url");
											cfg.save();
											FoobarMcClient.onConfigUpdated();
											ctx.getSource().sendFeedback(prefix().append(
													FoobarText.comp("foobarmc.msg.url_set", cfg.beefwebUrl)
															.withStyle(ChatFormatting.GREEN)));
											return Command.SINGLE_SUCCESS;
										})))
						.then(ClientCommands.literal("auth")
								.then(ClientCommands.literal("clear").executes(ctx -> {
									FoobarConfig cfg = controller.getConfig();
									cfg.beefwebUsername = "";
									cfg.beefwebPassword = "";
									cfg.save();
									FoobarMcClient.onConfigUpdated();
									ctx.getSource().sendFeedback(prefix().append(
											FoobarText.comp("foobarmc.msg.auth_cleared")
													.withStyle(ChatFormatting.YELLOW)));
									return Command.SINGLE_SUCCESS;
								}))
								.then(ClientCommands.argument("user", StringArgumentType.string())
										.then(ClientCommands.argument("password", StringArgumentType.greedyString())
												.executes(ctx -> {
													FoobarConfig cfg = controller.getConfig();
													cfg.beefwebUsername = StringArgumentType.getString(ctx, "user");
													cfg.beefwebPassword = StringArgumentType.getString(ctx, "password");
													cfg.save();
													FoobarMcClient.onConfigUpdated();
													ctx.getSource().sendFeedback(prefix().append(
															FoobarText.comp("foobarmc.msg.auth_saved", cfg.beefwebUsername)
																	.withStyle(ChatFormatting.GREEN)));
													return Command.SINGLE_SUCCESS;
												})))))
				.then(ClientCommands.literal("feedback")
						.then(ClientCommands.literal("actionbar").executes(ctx -> setFeedback(ctx.getSource(), controller, "actionbar")))
						.then(ClientCommands.literal("chat").executes(ctx -> setFeedback(ctx.getSource(), controller, "chat")))
						.then(ClientCommands.literal("both").executes(ctx -> setFeedback(ctx.getSource(), controller, "both")))
						.then(ClientCommands.literal("off").executes(ctx -> setFeedback(ctx.getSource(), controller, "off"))))
				.then(ClientCommands.literal("reload").executes(ctx -> {
					FoobarMcClient.reloadConfig();
					ctx.getSource().sendFeedback(prefix().append(
							FoobarText.comp("foobarmc.msg.reloaded", FoobarConfig.getConfigPath().getFileName())
									.withStyle(ChatFormatting.GREEN)));
					return Command.SINGLE_SUCCESS;
				}))
				.then(ClientCommands.literal("help").executes(ctx -> showHelp(ctx.getSource())));
	}

	private static LiteralArgumentBuilder<FabricClientCommandSource> buildChoiceNode(
			String name, String[] values, java.util.function.Consumer<String> setter, String labelKey) {
		LiteralArgumentBuilder<FabricClientCommandSource> node = ClientCommands.literal(name);
		for (String v : values) {
			node.then(ClientCommands.literal(v).executes(ctx -> {
				setter.accept(v);
				ctx.getSource().sendFeedback(prefix().append(
						Component.literal(FoobarText.tr(labelKey) + ": " + v).withStyle(ChatFormatting.GREEN)));
				return Command.SINGLE_SUCCESS;
			}));
		}
		return node;
	}

	private static int openGui() {
		FoobarMcClient.openSettingsScreenDeferred();
		return Command.SINGLE_SUCCESS;
	}

	private static int async(Supplier<FoobarController.ActionResult> action) {
		FoobarMcClient.runAsync(action);
		return Command.SINGLE_SUCCESS;
	}

	private static int setHudEnabled(FabricClientCommandSource source, FoobarController controller, boolean enabled) {
		FoobarConfig cfg = controller.getConfig();
		cfg.hudEnabled = enabled;
		boolean autoSwitched = false;
		if (enabled && "cli".equals(cfg.mode)) {
			cfg.mode = "auto";
			autoSwitched = true;
		}
		cfg.save();
		FoobarMcClient.onConfigUpdated();
		String msg = FoobarText.tr("foobarmc.msg.hud_state",
				FoobarText.tr(enabled ? "foobarmc.common.on" : "foobarmc.common.off"));
		if (autoSwitched) {
			msg += " · " + FoobarText.tr("foobarmc.gui.auto_switched");
		}
		source.sendFeedback(prefix().append(
				Component.literal(msg).withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.YELLOW)));
		return Command.SINGLE_SUCCESS;
	}

	private static int setHudCover(FabricClientCommandSource source, FoobarController controller, boolean enabled) {
		FoobarConfig cfg = controller.getConfig();
		cfg.hudShowCover = enabled;
		cfg.save();
		FoobarMcClient.onConfigUpdated();
		source.sendFeedback(prefix().append(
				FoobarText.comp("foobarmc.msg.hud_cover",
						FoobarText.tr(enabled ? "foobarmc.common.on" : "foobarmc.common.off"))
						.withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.YELLOW)));
		return Command.SINGLE_SUCCESS;
	}

	private static int showHudDiagnostics(FabricClientCommandSource source, FoobarController controller) {
		FoobarConfig cfg = controller.getConfig();
		BeefwebEventStream stream = FoobarMcClient.getEventStream();
		String sseState = (stream != null && stream.isConnected()) ? "OK" : "OFF";
		BeefwebClient.PlayerStatus s = stream == null ? null : stream.getInterpolatedStatus();
		String track = (s == null || s.formattedTrack().isEmpty()) ? "-" : s.formattedTrack();
		String visible = FoobarHudRenderer.diagnoseVisibility(cfg);
		source.sendFeedback(prefix().append(
				FoobarText.comp("foobarmc.msg.hud_diag",
						FoobarText.tr(cfg.hudEnabled ? "foobarmc.common.on" : "foobarmc.common.off"),
						cfg.hudMode, cfg.hudDesign, cfg.hudPosition,
						cfg.mode, sseState, track, visible)
						.withStyle(ChatFormatting.AQUA)));
		return Command.SINGLE_SUCCESS;
	}

	private static int setMode(FabricClientCommandSource source, FoobarController controller, String mode) {
		FoobarConfig cfg = controller.getConfig();
		cfg.mode = mode;
		cfg.save();
		FoobarMcClient.onConfigUpdated();
		source.sendFeedback(prefix().append(
				FoobarText.comp("foobarmc.msg.mode_set", cfg.mode).withStyle(ChatFormatting.GREEN)));
		return Command.SINGLE_SUCCESS;
	}

	private static int setFeedback(FabricClientCommandSource source, FoobarController controller, String feedback) {
		FoobarConfig cfg = controller.getConfig();
		cfg.feedback = feedback;
		cfg.save();
		source.sendFeedback(prefix().append(
				FoobarText.comp("foobarmc.msg.feedback_set", cfg.feedback).withStyle(ChatFormatting.GREEN)));
		return Command.SINGLE_SUCCESS;
	}

	private static int showPath(FabricClientCommandSource source, FoobarConfig cfg) {
		String resolved = cfg.resolveExecutable();
		boolean exists = false;
		try {
			exists = Files.isRegularFile(Path.of(resolved));
		} catch (Exception ignored) {
		}
		source.sendFeedback(prefix()
				.append(Component.literal(resolved + " ").withStyle(ChatFormatting.WHITE))
				.append(FoobarText.comp(exists ? "foobarmc.msg.path_found" : "foobarmc.msg.path_missing")
						.withStyle(exists ? ChatFormatting.GREEN : ChatFormatting.RED)));
		return Command.SINGLE_SUCCESS;
	}

	private static int showHelp(FabricClientCommandSource source) {
		source.sendFeedback(FoobarText.comp("foobarmc.help.header").withStyle(ChatFormatting.GOLD));
		sendHelpLine(source, "/foobar", "foobarmc.help.toggle");
		sendHelpLine(source, "/foobar start | play", "foobarmc.help.start");
		sendHelpLine(source, "/foobar pause | toggle | stop", "foobarmc.help.playback");
		sendHelpLine(source, "/foobar next | prev | rand", "foobarmc.help.skip");
		sendHelpLine(source, "/foobar hud [on|off|status|move]", "foobarmc.help.hud");
		sendHelpLine(source, "/foobar hud mode <minimal|compact|card|full>", "foobarmc.help.hud_mode");
		sendHelpLine(source, "/foobar hud design <foobar|dark|glass|vanilla|clean>", "foobarmc.help.hud_design");
		sendHelpLine(source, "/foobar hud pos <top-left|...|custom>", "foobarmc.help.hud_pos");
		sendHelpLine(source, "/foobar settings | gui", "foobarmc.help.settings");
		sendHelpLine(source, "/foobar show | hide", "foobarmc.help.window");
		sendHelpLine(source, "/foobar launch | exit | kill", "foobarmc.help.proc");
		sendHelpLine(source, "/foobar status | now", "foobarmc.help.status");
		sendHelpLine(source, "/foobar vol up|down|mute|0-100", "foobarmc.help.vol");
		sendHelpLine(source, "/foobar seek <s|m:s|+s|-s>", "foobarmc.help.seek");
		sendHelpLine(source, "/foobar path [path]", "foobarmc.help.path");
		sendHelpLine(source, "/foobar mode <auto|beefweb|cli>", "foobarmc.help.mode");
		sendHelpLine(source, "/foobar beefweb <on|off|test|url|auth>", "foobarmc.help.beefweb");
		sendHelpLine(source, "/foobar feedback <actionbar|chat|both|off>", "foobarmc.help.feedback");
		sendHelpLine(source, "/foobar cmd <menu command>", "foobarmc.help.cmd");
		sendHelpLine(source, "/foobar reload", "foobarmc.help.reload");
		return Command.SINGLE_SUCCESS;
	}

	private static void sendHelpLine(FabricClientCommandSource source, String cmd, String descKey) {
		source.sendFeedback(Component.literal(cmd).withStyle(ChatFormatting.YELLOW)
				.append(Component.literal(" – " + FoobarText.tr(descKey)).withStyle(ChatFormatting.GRAY)));
	}

	private static net.minecraft.network.chat.MutableComponent prefix() {
		return Component.literal("[foobar] ").withStyle(ChatFormatting.GOLD);
	}
}
