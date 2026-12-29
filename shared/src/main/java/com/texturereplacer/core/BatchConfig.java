package com.texturereplacer.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Batch replacement rules: category toggles plus an optional comma-separated
 * keyword exclusion list. "Non-blocks only" means every category except BLOCKS.
 */
public final class BatchConfig {
	public enum Preset {
		ALL,
		BLOCKS_ONLY,
		NON_BLOCKS_ONLY,
		CUSTOM
	}

	private final EnumSet<TextureCategory> included = EnumSet.allOf(TextureCategory.class);

	public Preset preset() {
		if (included.size() == TextureCategory.values().length) {
			return Preset.ALL;
		}
		if (included.size() == 1 && included.contains(TextureCategory.BLOCKS)) {
			return Preset.BLOCKS_ONLY;
		}
		if (!included.contains(TextureCategory.BLOCKS)) {
			EnumSet<TextureCategory> nonBlocks = EnumSet.allOf(TextureCategory.class);
			nonBlocks.remove(TextureCategory.BLOCKS);
			if (included.equals(nonBlocks)) {
				return Preset.NON_BLOCKS_ONLY;
			}
		}
		return Preset.CUSTOM;
	}

	public void applyPreset(Preset preset) {
		switch (preset) {
			case ALL -> {
				included.clear();
				included.addAll(EnumSet.allOf(TextureCategory.class));
			}
			case BLOCKS_ONLY -> {
				included.clear();
				included.add(TextureCategory.BLOCKS);
			}
			case NON_BLOCKS_ONLY -> {
				included.clear();
				included.addAll(EnumSet.allOf(TextureCategory.class));
				included.remove(TextureCategory.BLOCKS);
			}
			case CUSTOM -> {
				// Keep the current custom selection.
			}
		}
	}

	public void toggle(TextureCategory category) {
		if (!included.remove(category)) {
			included.add(category);
		}
	}

	public boolean isIncluded(TextureCategory category) {
		return included.contains(category);
	}

	public Set<TextureCategory> included() {
		return Collections.unmodifiableSet(included);
	}

	public static List<String> parseExcludeTokens(String raw) {
		if (raw == null || raw.isBlank()) {
			return List.of();
		}
		Set<String> tokens = new LinkedHashSet<>();
		for (String part : raw.split("[,，;；\\s]+")) {
			String token = part.trim().toLowerCase(Locale.ROOT);
			if (!token.isEmpty()) {
				tokens.add(token);
			}
		}
		return List.copyOf(tokens);
	}

	public List<TextureEntry> filter(List<TextureEntry> entries, String excludeRaw) {
		Set<String> tokens = new HashSet<>(parseExcludeTokens(excludeRaw));
		List<TextureEntry> out = new ArrayList<>();
		for (TextureEntry entry : entries) {
			if (isIncluded(entry.category()) && !keywordExcluded(entry, tokens)) {
				out.add(entry);
			}
		}
		return out;
	}

	public int keywordExcludedCount(List<TextureEntry> entries, String excludeRaw) {
		Set<String> tokens = new HashSet<>(parseExcludeTokens(excludeRaw));
		if (tokens.isEmpty()) {
			return 0;
		}
		int count = 0;
		for (TextureEntry entry : entries) {
			if (isIncluded(entry.category()) && keywordExcluded(entry, tokens)) {
				count++;
			}
		}
		return count;
	}

	public Map<TextureCategory, Integer> countsByCategory(List<TextureEntry> entries, String excludeRaw) {
		Set<String> tokens = new HashSet<>(parseExcludeTokens(excludeRaw));
		Map<TextureCategory, Integer> counts = new EnumMap<>(TextureCategory.class);
		for (TextureCategory category : TextureCategory.values()) {
			counts.put(category, 0);
		}
		for (TextureEntry entry : entries) {
			if (!keywordExcluded(entry, tokens)) {
				counts.merge(entry.category(), 1, Integer::sum);
			}
		}
		return counts;
	}

	private static boolean keywordExcluded(TextureEntry entry, Set<String> tokens) {
		if (tokens.isEmpty()) {
			return false;
		}
		String lower = entry.id().toLowerCase(Locale.ROOT);
		for (String token : tokens) {
			if (lower.contains(token)) {
				return true;
			}
		}
		return false;
	}
}