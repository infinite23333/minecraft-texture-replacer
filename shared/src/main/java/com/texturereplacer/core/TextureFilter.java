package com.texturereplacer.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class TextureFilter {
	private TextureFilter() {
	}

	public static List<TextureEntry> filter(List<TextureEntry> entries, String query) {
		return filter(entries, query, null);
	}

	public static List<TextureEntry> filter(List<TextureEntry> entries, String query, TextureCategory category) {
		String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
		List<TextureEntry> out = new ArrayList<>();
		for (TextureEntry entry : entries) {
			if (category != null && entry.category() != category) {
				continue;
			}
			if (needle.isEmpty() || entry.id().toLowerCase(Locale.ROOT).contains(needle)) {
				out.add(entry);
			}
		}
		return out;
	}
}