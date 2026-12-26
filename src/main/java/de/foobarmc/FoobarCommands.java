package de.foobarmc;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class FoobarCommands {
	private FoobarCommands() {
	}

	public static void register(CommandDispatcher<CommandSourceStack> dispatcher, FoobarController controller) {
		dispatcher.register(buildRoot("foobar", controller));
		dispatcher.register(buildRoot("fb", controller));
	}

	private static LiteralArgumentBuilder<CommandSourceStack> buildRoot(String rootName, FoobarController controller) {
		LiteralArgumentBuilder<CommandSourceStack> hudNode = Commands.literal("hud")
				.executes(ctx -> {
					FoobarMcClient.toggleHud();
					return Command.SINGLE_SUCCESS;
				})
				.then(Commands.literal("on").executes(ctx -> setHudEnabled(ctx.getSource(), controller, true)))
				.then(Commands.literal("off").executes(ctx -> setHudEnabled(ctx.getSource(), controller, false)))
				.then(Commands.literal("move").executes(ctx -> {
					FoobarMcClient.openHudMoveScreenDeferred();
					return Command.SINGLE_SUCCESS;
				}))
				.then(Commands.literal("drag").executes(ctx -> {
					FoobarMcClient.openHudMoveScreenDeferred();
					return Command.SINGLE_SUCCESS;
				}))
				.then(Commands.literal("status").executes(ctx -> showHudDiagnostics(ctx.getSource(), controller)))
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
				.then(Commands.literal("cover")
						.then(Commands.literal("on").executes(ctx -> setHudCover(ctx.getSource(), controller, true)))
						.then(Commands.literal("off").executes(ctx -> setHudCover(ctx.getSource(), controller, false))));

		return Commands.literal(rootName)
				.executes(ctx -> async(controller::toggleProcess))
				.then(Commands.literal("start").executes(ctx -> async(controller::startOrResumePlayback)))
				.then(Commands.literal("play").executes(ctx -> async(controller::startOrResumePlayback)))
				.then(Commands.literal("pause").executes(ctx -> async(controller::pause)))
				.then(Commands.literal("toggle").executes(ctx -> async(controller::playPause)))
				.then(Commands.literal("pp").executes(ctx -> async(controller::playPause)))
				.then(Commands.literal("stop").executes(ctx -> async(controller::stopPlayback)))
				.then(Commands.literal("next").executes(ctx -> async(controller::next)))
				.then(Commands.literal("prev").executes(ctx -> async(controller::previous)))
				.then(Commands.literal("rand").executes(ctx -> async(controller::random)))
				.then(Commands.literal("random").executes(ctx -> async(controller::random)))
				.then(Commands.literal("show").executes(ctx -> async(controller::showWindow)))
				.then(Commands.literal("hide").executes(ctx -> async(controller::hideWindow)))
				.then(Commands.literal("launch").executes(ctx -> async(controller::launchProcess)))
				.then(Commands.literal("exit").executes(ctx -> async(controller::exitProcess)))
				.then(Commands.literal("quit").executes(ctx -> async(controller::exitProcess)))
				.then(Commands.literal("kill").executes(ctx -> async(controller::killProcess)))
				.then(Commands.literal("status").executes(ctx -> async(controller::getStatus)))
				.then(Commands.literal("now").executes(ctx -> async(controller::getStatus)))
				.then(hudNode)
				.then(Commands.literal("settings").executes(ctx -> openGui()))
				.then(Commands.literal("gui").executes(ctx -> openGui()))
				.then(Commands.literal("menu").executes(ctx -> openGui()))
				.then(Commands.literal("vol")
						.then(Commands.literal("up").executes(ctx -> async(controller::volumeUp)))
						.then(Commands.literal("down").executes(ctx -> async(controller::volumeDown)))
						.then(Commands.literal("mute").executes(ctx -> async(controller::toggleMute)))
						.then(Commands.argument("percent", IntegerArgumentType.integer(0, 100))
								.executes(ctx -> {
									int pct = IntegerArgumentType.getInteger(ctx, "percent");
									return async(() -> controller.setVolumePercent(pct));
								})))
				.then(Commands.literal("seek")
						.then(Commands.argument("position", StringArgumentType.word())
								.executes(ctx -> {
									String pos = StringArgumentType.getString(ctx, "position");
									return async(() -> controller.seek(pos));
								})))
				.then(Commands.literal("cmd")
						.then(Commands.argument("menuCommand", StringArgumentType.greedyString())
								.executes(ctx -> {
									String menuCmd = StringArgumentType.getString(ctx, "menuCommand");
									return async(() -> controller.customMenuCommand(menuCmd));
								})))
				.then(Commands.literal("path")
						.executes(ctx -> showPath(ctx.getSource(), controller.getConfig()))
						.then(Commands.argument("executablePath", StringArgumentType.greedyString())
								.executes(ctx -> {
									String raw = FoobarConfig.stripOuterQuotes(StringArgumentType.getString(ctx, "executablePath").trim());
									FoobarConfig cfg = controller.getConfig();
									cfg.executablePath = raw;
									cfg.save();
									FoobarMcClient.onConfigUpdated();
									return showPath(ctx.getSource(), cfg);
								})))
				.then(Commands.literal("mode")
						.executes(ctx -> {
							feedback(ctx.getSource(), prefix()
									.append(FoobarText.comp("foobarmc.msg.mode_current", controller.getConfig().mode)
											.withStyle(ChatFormatting.GRAY)));
							return Command.SINGLE_SUCCESS;
						})
						.then(Commands.literal("cli").executes(ctx -> setMode(ctx.getSource(), controller, "cli")))
						.then(Commands.literal("auto").executes(ctx -> setMode(ctx.getSource(), controller, "auto")))
						.then(Commands.literal("beefweb").executes(ctx -> setMode(ctx.getSource(), controller, "beefweb"))))
				.then(Commands.literal("beefweb")
						.then(Commands.literal("on").executes(ctx -> {
							setMode(ctx.getSource(), controller, "auto");
							return async(controller::testBeefweb);
						}))
						.then(Commands.literal("off").executes(ctx -> setMode(ctx.getSource(), controller, "cli")))
						.then(Commands.literal("test").executes(ctx -> async(controller::testBeefweb)))
						.then(Commands.literal("url")
								.then(Commands.argument("url", StringArgumentType.greedyString())
										.executes(ctx -> {
											FoobarConfig cfg = controller.getConfig();
											cfg.beefwebUrl = StringArgumentType.getString(ctx, "url");
											cfg.save();
											FoobarMcClient.onConfigUpdated();
											feedback(ctx.getSource(), prefix().append(
													FoobarText.comp("foobarmc.msg.url_set", cfg.beefwebUrl)
															.withStyle(ChatFormatting.GREEN)));
											return Command.SINGLE_SUCCESS;
										})))
						.then(Commands.literal("auth")
								.then(Commands.literal("clear").executes(ctx -> {
									FoobarConfig cfg = controller.getConfig();
									cfg.beefwebUsername = "";
									cfg.beefwebPassword = "";
									cfg.save();
									FoobarMcClient.onConfigUpdated();
									feedback(ctx.getSource(), prefix().append(
											FoobarText.comp("foobarmc.msg.auth_cleared")
													.withStyle(ChatFormatting.YELLOW)));
									return Command.SINGLE_SUCCESS;
								}))
								.then(Commands.argument("user", StringArgumentType.string())
										.then(Commands.argument("password", StringArgumentType.greedyString())
												.executes(ctx -> {
													FoobarConfig cfg = controller.getConfig();
													cfg.beefwebUsername = StringArgumentType.getString(ctx, "user");
													cfg.beefwebPassword = StringArgumentType.getString(ctx, "password");
													cfg.save();
													FoobarMcClient.onConfigUpdated();
													feedback(ctx.getSource(), prefix().append(
															FoobarText.comp("foobarmc.msg.auth_saved", cfg.beefwebUsername)
																	.withStyle(ChatFormatting.GREEN)));
													return Command.SINGLE_SUCCESS;
												})))))
				.then(Commands.literal("feedback")
						.then(Commands.literal("actionbar").executes(ctx -> setFeedback(ctx.getSource(), controller, "actionbar")))
						.then(Commands.literal("chat").executes(ctx -> setFeedback(ctx.getSource(), controller, "chat")))
						.then(Commands.literal("both").executes(ctx -> setFeedback(ctx.getSource(), controller, "both")))
						.then(Commands.literal("off").executes(ctx -> setFeedback(ctx.getSource(), controller, "off"))))
				.then(Commands.literal("reload").executes(ctx -> {
					FoobarMcClient.reloadConfig();
					feedback(ctx.getSource(), prefix().append(
							FoobarText.comp("foobarmc.msg.reloaded", FoobarConfig.getConfigPath().getFileName())
									.withStyle(ChatFormatting.GREEN)));
					return Command.SINGLE_SUCCESS;
				}))
				.then(Commands.literal("help").executes(ctx -> showHelp(ctx.getSource())));
	}

	private static LiteralArgumentBuilder<CommandSourceStack> buildChoiceNode(
			String name, String[] values, Consumer<String> setter, String labelKey) {
		LiteralArgumentBuilder<CommandSourceStack> node = Commands.literal(name);
		for (String v : values) {
			node.then(Commands.literal(v).executes(ctx -> {
				setter.accept(v);
				feedback(ctx.getSource(), prefix().append(
						Component.literal(FoobarText.tr(labelKey) + ": " + v).withStyle(ChatFormatting.GREEN)));
				return Command.SINGLE_SUCCESS;
			}));
		}
		return node;
	}

	private static void feedback(CommandSourceStack source, Component msg) {
		source.sendSuccess(() -> msg, false);
	}

	private static int openGui() {
		FoobarMcClient.openSettingsScreenDeferred();
		return Command.SINGLE_SUCCESS;
	}

	private static int async(Supplier<FoobarController.ActionResult> action) {
		FoobarMcClient.runAsync(action);
		return Command.SINGLE_SUCCESS;
	}

	private static int setHudEnabled(CommandSourceStack source, FoobarController controller, boolean enabled) {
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
		feedback(source, prefix().append(
				Component.literal(msg).withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.YELLOW)));
		return Command.SINGLE_SUCCESS;
	}

	private static int setHudCover(CommandSourceStack source, FoobarController controller, boolean enabled) {
		FoobarConfig cfg = controller.getConfig();
		cfg.hudShowCover = enabled;
		cfg.save();
		FoobarMcClient.onConfigUpdated();
		feedback(source, prefix().append(
				FoobarText.comp("foobarmc.msg.hud_cover",
						FoobarText.tr(enabled ? "foobarmc.common.on" : "foobarmc.common.off"))
						.withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.YELLOW)));
		return Command.SINGLE_SUCCESS;
	}

	private static int showHudDiagnostics(CommandSourceStack source, FoobarController controller) {
		FoobarConfig cfg = controller.getConfig();
		BeefwebEventStream stream = FoobarMcClient.getEventStream();
		String sseState = (stream != null && stream.isConnected()) ? "OK" : "OFF";
		BeefwebClient.PlayerStatus s = stream == null ? null : stream.getInterpolatedStatus();
		String track = (s == null || s.formattedTrack().isEmpty()) ? "-" : s.formattedTrack();
		String visible = FoobarHudRenderer.diagnoseVisibility(cfg);
		feedback(source, prefix().append(
				FoobarText.comp("foobarmc.msg.hud_diag",
						FoobarText.tr(cfg.hudEnabled ? "foobarmc.common.on" : "foobarmc.common.off"),
						cfg.hudMode, cfg.hudDesign, cfg.hudPosition,
						cfg.mode, sseState, track, visible)
						.withStyle(ChatFormatting.AQUA)));
		return Command.SINGLE_SUCCESS;
	}

	private static int setMode(CommandSourceStack source, FoobarController controller, String mode) {
		FoobarConfig cfg = controller.getConfig();
		cfg.mode = mode;
		cfg.save();
		FoobarMcClient.onConfigUpdated();
		feedback(source, prefix().append(
				FoobarText.comp("foobarmc.msg.mode_set", cfg.mode).withStyle(ChatFormatting.GREEN)));
		return Command.SINGLE_SUCCESS;
	}

	private static int setFeedback(CommandSourceStack source, FoobarController controller, String feedback) {
		FoobarConfig cfg = controller.getConfig();
		cfg.feedback = feedback;
		cfg.save();
		feedback(source, prefix().append(
				FoobarText.comp("foobarmc.msg.feedback_set", cfg.feedback).withStyle(ChatFormatting.GREEN)));
		return Command.SINGLE_SUCCESS;
	}

	private static int showPath(CommandSourceStack source, FoobarConfig cfg) {
		String resolved = cfg.resolveExecutable();
		boolean exists = false;
		try {
			exists = Files.isRegularFile(Path.of(resolved));
		} catch (Exception ignored) {
		}
		feedback(source, prefix()
				.append(Component.literal(resolved + " ").withStyle(ChatFormatting.WHITE))
				.append(FoobarText.comp(exists ? "foobarmc.msg.path_found" : "foobarmc.msg.path_missing")
						.withStyle(exists ? ChatFormatting.GREEN : ChatFormatting.RED)));
		return Command.SINGLE_SUCCESS;
	}

	private static int showHelp(CommandSourceStack source) {
		feedback(source, FoobarText.comp("foobarmc.help.header").withStyle(ChatFormatting.GOLD));
		sendHelpLine(source, "/fb", "foobarmc.help.toggle");
		sendHelpLine(source, "/fb start | play", "foobarmc.help.start");
		sendHelpLine(source, "/fb pause | toggle | stop", "foobarmc.help.playback");
		sendHelpLine(source, "/fb next | prev | rand", "foobarmc.help.skip");
		sendHelpLine(source, "/fb hud [on|off|status|move]", "foobarmc.help.hud");
		sendHelpLine(source, "/fb hud mode <minimal|compact|card|full>", "foobarmc.help.hud_mode");
		sendHelpLine(source, "/fb hud design <foobar|dark|glass|vanilla|clean>", "foobarmc.help.hud_design");
		sendHelpLine(source, "/fb hud pos <top-left|...|custom>", "foobarmc.help.hud_pos");
		sendHelpLine(source, "/fb settings | gui", "foobarmc.help.settings");
		sendHelpLine(source, "/fb show | hide", "foobarmc.help.window");
		sendHelpLine(source, "/fb launch | exit | kill", "foobarmc.help.proc");
		sendHelpLine(source, "/fb status | now", "foobarmc.help.status");
		sendHelpLine(source, "/fb vol up|down|mute|0-100", "foobarmc.help.vol");
		sendHelpLine(source, "/fb seek <s|m:s|+s|-s>", "foobarmc.help.seek");
		sendHelpLine(source, "/fb path [path]", "foobarmc.help.path");
		sendHelpLine(source, "/fb mode <auto|beefweb|cli>", "foobarmc.help.mode");
		sendHelpLine(source, "/fb beefweb <on|off|test|url|auth>", "foobarmc.help.beefweb");
		sendHelpLine(source, "/fb feedback <actionbar|chat|both|off>", "foobarmc.help.feedback");
		sendHelpLine(source, "/fb cmd <menu command>", "foobarmc.help.cmd");
		sendHelpLine(source, "/fb reload", "foobarmc.help.reload");
		return Command.SINGLE_SUCCESS;
	}

	private static void sendHelpLine(CommandSourceStack source, String cmd, String descKey) {
		feedback(source, Component.literal(cmd).withStyle(ChatFormatting.YELLOW)
				.append(Component.literal(" – " + FoobarText.tr(descKey)).withStyle(ChatFormatting.GRAY)));
	}

	private static MutableComponent prefix() {
		return Component.literal("[foobar] ").withStyle(ChatFormatting.GOLD);
	}
}
