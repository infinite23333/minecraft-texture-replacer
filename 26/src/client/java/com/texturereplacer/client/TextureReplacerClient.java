package com.texturereplacer.client;

import com.google.gson.Gson;
import com.texturereplacer.core.ModInfo;
import com.texturereplacer.core.TextureLibrary;
import com.texturereplacer.core.TextureStore;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.SharedConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.packs.PackSelectionScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.metadata.pack.PackFormat;
import net.minecraft.server.packs.repository.PackRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class TextureReplacerClient implements ClientModInitializer {
	public static final Logger LOGGER = LoggerFactory.getLogger(ModInfo.MOD_ID);
	private static final Gson GSON = new Gson();
	private static final KeyMapping.Category KEY_CATEGORY =
		KeyMapping.Category.register(Identifier.fromNamespaceAndPath(ModInfo.MOD_ID, "main"));
	private static TextureReplacerClient instance;

	private TextureStore store;
	private TextureLibrary library;
	private KeyMapping openKey;

	@Override
	public void onInitializeClient() {
		instance = this;
		Path gameDir = FabricLoader.getInstance().getGameDir().toAbsolutePath().normalize();
		this.library = new TextureLibrary(gameDir);
		this.library.ensureExists();
		this.store = new TextureStore(gameDir, TextureReplacerClient::buildPackMeta);
		this.store.load();
		LOGGER.info("Texture replacer loaded {} existing override(s) from {}",
			this.store.overrideCount(), this.store.packDir());

		this.openKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
			"key.texturereplacer.open",
			com.mojang.blaze3d.platform.InputConstants.KEY_K,
			KEY_CATEGORY
		));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (this.openKey.consumeClick()) {
				if (client.gui.screen() == null) {
					open(client, null);
				}
			}
		});

		// Add a visible entry point directly on the vanilla Resource Packs screen.
		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (screen instanceof PackSelectionScreen) {
				Button open = Button.builder(Component.translatable("gui.texturereplacer.open"),
					button -> open(client, screen)).bounds(Math.max(4, scaledWidth - 108), 6, 102, 20).build();
				Screens.getWidgets(screen).add(open);
			}
		});
	}

	public static TextureReplacerClient get() {
		return instance;
	}

	public static TextureStore store() {
		return instance.store;
	}

	public static TextureLibrary library() {
		return instance.library;
	}

	public static KeyMapping openKey() {
		return instance.openKey;
	}

	public static void open(Minecraft client, Screen parent) {
		client.gui.setScreen(new TextureReplacerScreen(parent));
	}

	/** Pack metadata for 26.x: versioned min_format/max_format arrays. */
	private static String buildPackMeta(String description) {
		PackFormat format = SharedConstants.getCurrentVersion().packVersion(PackType.CLIENT_RESOURCES);
		String version = "[" + format.major() + ", " + format.minor() + "]";
		return "{\n  \"pack\": {\n    \"description\": " + GSON.toJson(description)
			+ ",\n    \"min_format\": " + version + ",\n    \"max_format\": " + version + "\n  }\n}\n";
	}

	/**
	 * Re-discovers folder packs, moves the managed pack to the end (highest
	 * priority), persists the selection to options.txt and reloads all client
	 * resources. The pack folder itself is the only thing that changes textures.
	 */
	public static CompletableFuture<Void> syncManagedPack(Minecraft client, boolean enable) {
		PackRepository repository = client.getResourcePackRepository();
		repository.reload();
		if (enable) {
			// Later entries win in Minecraft's pack stack, so move the managed
			// pack to the end to give our overrides top priority.
			repository.removePack(ModInfo.PACK_ID);
			boolean added = repository.addPack(ModInfo.PACK_ID);
			LOGGER.info("Managed pack {} moved to top priority (added={})", ModInfo.PACK_ID, added);
		} else {
			boolean removed = repository.removePack(ModInfo.PACK_ID);
			LOGGER.info("Managed pack {} disabled (removed={})", ModInfo.PACK_ID, removed);
		}
		List<String> before = new ArrayList<>(client.options.resourcePacks);
		client.options.updateResourcePacks(repository);
		if (!before.equals(client.options.resourcePacks)) {
			// updateResourcePacks() already started the reload. Asking for another
			// future here would queue a redundant second reload.
			return CompletableFuture.completedFuture(null);
		}
		return client.reloadResourcePacks();
	}
}