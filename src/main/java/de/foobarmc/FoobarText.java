package de.foobarmc;

import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * Tiny localization helper backed by Minecraft's own I18n/lang files.
 * Automatically follows the player's selected game language (de_de/de_at/de_ch -> German,
 * en_* and all other languages -> English fallback).
 */
public final class FoobarText {
	private FoobarText() {
	}

	public static String tr(String key, Object... args) {
		try {
			String value = I18n.get(key, args);
			if (value != null && !value.equals(key)) {
				return value;
			}
		} catch (Throwable ignored) {
			// Safe fallback for headless tests outside Minecraft
		}
		return fallback(key, args);
	}

	public static MutableComponent comp(String key, Object... args) {
		return Component.literal(tr(key, args));
	}

	private static String fallback(String key, Object... args) {
		String base = switch (key) {
			case "foobarmc.state.playing" -> "Playing";
			case "foobarmc.state.paused" -> "Paused";
			case "foobarmc.state.stopped" -> "Stopped";
			case "foobarmc.state.unknown" -> "Unknown";
			case "foobarmc.hud.unknown_track" -> "Unknown track";
			case "foobarmc.hud.mute" -> "Mute";
			default -> key;
		};
		if (args != null && args.length > 0) {
			try {
				return String.format(base, args);
			} catch (Exception ignored) {
			}
		}
		return base;
	}
}
