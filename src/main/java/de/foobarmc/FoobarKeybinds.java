package de.foobarmc;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

public final class FoobarKeybinds {
	private static final String CATEGORY = "key.categories.foobarmc";
	private static final Map<KeyMapping, Runnable> BINDINGS = new LinkedHashMap<>();
	private static FoobarController controller;

	private FoobarKeybinds() {
	}

	public static void setController(FoobarController ctrl) {
		controller = ctrl;
	}

	public static void registerMappings(RegisterKeyMappingsEvent event) {
		if (controller == null) return;
		BINDINGS.clear();
		bindAsync(event, "key.foobarmc.toggle", controller::playPause);
		bindAsync(event, "key.foobarmc.start", controller::startOrResumePlayback);
		bindAsync(event, "key.foobarmc.next", controller::next);
		bindAsync(event, "key.foobarmc.prev", controller::previous);
		bindAsync(event, "key.foobarmc.stop", controller::stopPlayback);
		bindAsync(event, "key.foobarmc.process_toggle", controller::toggleProcess);
		bindAsync(event, "key.foobarmc.status", controller::getStatus);
		bindAsync(event, "key.foobarmc.mute", controller::toggleMute);
		bindAsync(event, "key.foobarmc.vol_up", controller::volumeUp);
		bindAsync(event, "key.foobarmc.vol_down", controller::volumeDown);
		bindClient(event, "key.foobarmc.hud_toggle", FoobarMcClient::toggleHud);
		bindClient(event, "key.foobarmc.settings", FoobarMcClient::openSettingsScreen);
	}

	public static void onClientTick(ClientTickEvent.Post event) {
		for (Map.Entry<KeyMapping, Runnable> entry : BINDINGS.entrySet()) {
			while (entry.getKey().consumeClick()) {
				entry.getValue().run();
			}
		}
	}

	private static void bindAsync(RegisterKeyMappingsEvent event, String translationKey,
								  Supplier<FoobarController.ActionResult> action) {
		bindClient(event, translationKey, () -> FoobarMcClient.runAsync(action));
	}

	private static void bindClient(RegisterKeyMappingsEvent event, String translationKey, Runnable action) {
		KeyMapping mapping = new KeyMapping(
				translationKey,
				InputConstants.Type.KEYSYM,
				InputConstants.UNKNOWN.getValue(),
				CATEGORY
		);
		event.register(mapping);
		BINDINGS.put(mapping, action);
	}
}
