package com.texturereplacer.client;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/**
 * Optional Mod Menu integration. This class is only loaded when Mod Menu asks
 * for the "modmenu" entrypoint, so Mod Menu stays optional.
 */
public final class ModMenuIntegration implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return TextureReplacerScreen::new;
	}
}