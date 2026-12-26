package de.foobarmc;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/**
 * Optional Mod Menu integration. Only loaded by Fabric Loader when Mod Menu is installed.
 */
public final class FoobarModMenuIntegration implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return FoobarSettingsScreen::new;
	}
}
