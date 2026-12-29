package com.texturereplacer.core;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * One replaceable texture inside a resource pack, addressed as
 * {@code namespace:texture/path} (no {@code textures/} prefix, no {@code .png}).
 */
public record TextureEntry(String namespace, String path, TextureCategory category) {
	private static final Pattern NAMESPACE = Pattern.compile("[a-z0-9_.-]+");
	private static final Pattern SEGMENT = Pattern.compile("[a-z0-9_.-]+");

	public TextureEntry {
		if (namespace == null || !NAMESPACE.matcher(namespace).matches()) {
			throw new IllegalArgumentException("Invalid namespace: " + namespace);
		}
		if (path == null || path.isBlank() || path.startsWith("/") || path.endsWith("/")
			|| path.contains("\\") || path.contains("//")) {
			throw new IllegalArgumentException("Invalid texture path: " + path);
		}
		for (String segment : path.split("/")) {
			if (segment.isEmpty() || segment.equals(".") || segment.equals("..")
				|| !SEGMENT.matcher(segment).matches()) {
				throw new IllegalArgumentException("Invalid texture path: " + path);
			}
		}
		if (category == null) {
			category = classify(path);
		}
	}

	/** Converts a ResourceManager path such as {@code textures/block/stone.png}. */
	public static TextureEntry fromResource(String namespace, String resourcePath) {
		if (resourcePath == null) {
			throw new IllegalArgumentException("resourcePath is null");
		}
		String path = resourcePath;
		if (path.startsWith("textures/")) {
			path = path.substring("textures/".length());
		}
		if (!path.endsWith(".png")) {
			throw new IllegalArgumentException("Not a PNG texture: " + resourcePath);
		}
		path = path.substring(0, path.length() - ".png".length());
		return new TextureEntry(namespace, path, null);
	}

	public static TextureEntry tryParseId(String id) {
		if (id == null) {
			return null;
		}
		int colon = id.indexOf(':');
		if (colon <= 0 || colon != id.lastIndexOf(':') || colon == id.length() - 1) {
			return null;
		}
		try {
			return new TextureEntry(id.substring(0, colon), id.substring(colon + 1), null);
		} catch (IllegalArgumentException e) {
			return null;
		}
	}

	public String id() {
		return namespace + ":" + path;
	}

	/** Path relative to the resource pack root. */
	public String packPath() {
		return "assets/" + namespace + "/textures/" + path + ".png";
	}

	public static TextureCategory classify(String path) {
		String lower = path.toLowerCase(Locale.ROOT);
		String first = lower.contains("/") ? lower.substring(0, lower.indexOf('/')) : lower;
		return switch (first) {
			case "block", "blocks" -> TextureCategory.BLOCKS;
			case "item", "items" -> TextureCategory.ITEMS;
			case "entity", "entities", "model", "models" -> TextureCategory.ENTITIES;
			case "gui" -> TextureCategory.GUI;
			case "environment", "effect", "effects", "particle", "particles" -> TextureCategory.EFFECTS;
			default -> TextureCategory.OTHER;
		};
	}

	@Override
	public String toString() {
		return id();
	}

	public static boolean sameId(TextureEntry a, TextureEntry b) {
		return a != null && b != null && Objects.equals(a.id(), b.id());
	}
}