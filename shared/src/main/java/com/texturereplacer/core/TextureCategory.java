package com.texturereplacer.core;

public enum TextureCategory {
	BLOCKS("category.blocks"),
	ITEMS("category.items"),
	ENTITIES("category.entities"),
	GUI("category.gui"),
	EFFECTS("category.effects"),
	OTHER("category.other");

	private final String translationKey;

	TextureCategory(String translationKey) {
		this.translationKey = translationKey;
	}

	public String translationKey() {
		return translationKey;
	}
}