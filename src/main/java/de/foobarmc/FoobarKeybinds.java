package de.foobarmc;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

public final class FoobarKeybinds {
	private static final KeyMapping.Category CATEGORY =
			KeyMapping.Category.register(Identifier.fromNamespaceAndPath(FoobarMcClient.MOD_ID, "main"));

	private static final Map<KeyMapping, Runnable> BINDINGS = new LinkedHashMap<>();

	private FoobarKeybinds() {
	}

	public static void register(FoobarController controller) {
		bindAsync("key.foobarmc.toggle", controller::playPause);
		bindAsync("key.foobarmc.start", controller::startOrResumePlayback);
		bindAsync("key.foobarmc.next", controller::next);
		bindAsync("key.foobarmc.prev", controller::previous);
		bindAsync("key.foobarmc.stop", controller::stopPlayback);
		bindAsync("key.foobarmc.process_toggle", controller::toggleProcess);
		bindAsync("key.foobarmc.status", controller::getStatus);
		bindAsync("key.foobarmc.mute", controller::toggleMute);
		bindAsync("key.foobarmc.vol_up", controller::volumeUp);
		bindAsync("key.foobarmc.vol_down", controller::volumeDown);
		bindClient("key.foobarmc.hud_toggle", FoobarMcClient::toggleHud);
		bindClient("key.foobarmc.settings", FoobarMcClient::openSettingsScreen);

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			for (Map.Entry<KeyMapping, Runnable> entry : BINDINGS.entrySet()) {
				while (entry.getKey().consumeClick()) {
					entry.getValue().run();
				}
			}
		});
	}

	private static void bindAsync(String translationKey, Supplier<FoobarController.ActionResult> action) {
		bindClient(translationKey, () -> FoobarMcClient.runAsync(action));
	}

	private static void bindClient(String translationKey, Runnable action) {
		KeyMapping mapping = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				translationKey,
				InputConstants.Type.KEYBOARD,
				InputConstants.UNKNOWN.getValue(),
				CATEGORY
		));
		BINDINGS.put(mapping, action);
	}
}
