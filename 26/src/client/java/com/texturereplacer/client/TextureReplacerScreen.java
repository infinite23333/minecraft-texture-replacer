package com.texturereplacer.client;

import com.texturereplacer.core.BatchConfig;
import com.texturereplacer.core.PixelPreview;
import com.texturereplacer.core.PngSource;
import com.texturereplacer.core.TextureCategory;
import com.texturereplacer.core.TextureEntry;
import com.texturereplacer.core.TextureFilter;
import com.texturereplacer.core.TextureLibrary;
import com.texturereplacer.core.TextureStore;
import com.texturereplacer.core.TextureStore.TextureOverride;
import com.texturereplacer.core.UserError;
import java.awt.FileDialog;
import java.awt.Frame;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import net.minecraft.util.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;

/**
 * Custom dark neon workspace: single replacement, category batch replacement
 * (including non-blocks-only and keyword exclusions) and applied management.
 */
public final class TextureReplacerScreen extends Screen {
	private static final int TAB_SINGLE = 0;
	private static final int TAB_BATCH = 1;
	private static final int TAB_APPLIED = 2;
	private static final int ROW_H = 20;
	private static final int APPLIED_ROW_H = 28;

	private final Screen parent;
	private final TextureStore store = TextureReplacerClient.store();
	private final TextureLibrary library = TextureReplacerClient.library();
	private int tab = TAB_SINGLE;

	private final List<TextureEntry> allTextures = new ArrayList<>();
	private final Map<String, String> nameCache = new HashMap<>();
	private final Map<String, PixelPreview> previewCache = new HashMap<>();

	private TextureEntry selectedTarget;
	private String selectedTargetKey = "minecraft:block/stone";
	private PngSource pendingSource;

	private String searchQuery = "";
	private TextureCategory listCategory;

	private final BatchConfig batchConfig = new BatchConfig();
	private String excludeQuery = "";
	private List<TextureEntry> batchTargets = List.of();
	private int batchKeywordExcluded;

	private String appliedQuery = "";
	private List<Map.Entry<String, TextureOverride>> appliedEntries = List.of();

	private StatusKind statusKind = StatusKind.INFO;
	private String statusKey = "status.ready";
	private Object[] statusArgs = new Object[0];
	private boolean previewRefreshPending;

	private PillButton tabSingleButton;
	private PillButton tabBatchButton;
	private PillButton tabAppliedButton;

	private EditBox searchBox;
	private PillButton categoryCycleButton;
	private TargetListWidget targetList;
	private PillButton chooseSingleButton;
	private PillButton applySingleButton;
	private PillButton restoreSingleButton;
	private PillButton openSingleButton;

	private final Map<TextureCategory, PillButton> categoryChips = new EnumMap<>(TextureCategory.class);
	private PillButton batchPresetAll;
	private PillButton batchPresetBlocks;
	private PillButton batchPresetNonBlocks;
	private EditBox excludeBox;
	private PillButton excludeClearButton;
	private PillButton chooseBatchButton;
	private PillButton applyBatchButton;
	private PillButton restoreBatchButton;
	private PillButton openBatchButton;

	private EditBox appliedSearchBox;
	private AppliedListWidget appliedList;
	private PillButton restoreAllAppliedButton;

	private LibraryListWidget libraryList;
	private PillButton libraryRefreshButton;
	private PillButton libraryOpenButton;
	private PillButton libraryImportButton;
	private List<Path> libraryFiles = List.of();
	private Path librarySelectedPath;

	public TextureReplacerScreen(Screen parent) {
		super(Component.translatable("gui.texturereplacer.title"));
		this.parent = parent;
	}

	// ---------------------------------------------------------------- geometry

	private int bodyY() {
		return 36;
	}

	private int statusY() {
		return this.height - 14;
	}

	private int cardH() {
		return Math.max(104, statusY() - 6 - bodyY());
	}

	private int sidebarW() {
		return Math.max(104, Math.min(156, this.width / 4));
	}

	private int contentX() {
		return 8 + sidebarW() + 18;
	}

	private int contentW() {
		return Math.max(160, this.width - contentX() - 8);
	}

	private int libraryW() {
		return Math.max(76, Math.min(132, Math.round(this.width * 0.20f)));
	}

	private int libraryX() {
		return this.width - 8 - libraryW();
	}

	private int mainContentW() {
		return Math.max(120, contentW() - libraryW() - 10);
	}

	private int singleRightW() {
		return Math.max(104, Math.min(168, Math.round(mainContentW() * 0.42f)));
	}

	private int singleLeftW() {
		return mainContentW() - singleRightW() - 10;
	}

	private int batchRightW() {
		return Math.max(126, Math.min(280, Math.round(mainContentW() * 0.55f)));
	}

	private int batchLeftW() {
		return mainContentW() - batchRightW() - 10;
	}

	// ------------------------------------------------------------- screen init

	@Override
	protected void init() {
		this.previewCache.clear();
		this.categoryChips.clear();
		this.library.ensureExists();
		this.scanTextures();

		if (this.selectedTarget == null) {
			TextureEntry preferred = findEntry(this.selectedTargetKey);
			if (preferred == null) {
				preferred = findEntry("minecraft:block/stone");
			}
			if (preferred == null && !this.allTextures.isEmpty()) {
				preferred = this.allTextures.get(0);
			}
			this.selectedTarget = preferred;
			if (preferred != null) {
				this.selectedTargetKey = preferred.id();
			}
		}

		final int cx = contentX();
		final int cw = mainContentW();
		final int cy = bodyY();
		final int ch = cardH();

		// Sidebar tabs.
		final int tabX = 10;
		final int tabW = sidebarW() - 4;
		int tabY = cy + 22;
		this.tabSingleButton = this.addRenderableWidget(new PillButton(tabX, tabY, tabW, 24,
			Component.empty(), () -> this.setTab(TAB_SINGLE), 0, false));
		tabY += 28;
		this.tabBatchButton = this.addRenderableWidget(new PillButton(tabX, tabY, tabW, 24,
			Component.empty(), () -> this.setTab(TAB_BATCH), 0, false));
		tabY += 28;
		this.tabAppliedButton = this.addRenderableWidget(new PillButton(tabX, tabY, tabW, 24,
			Component.empty(), () -> this.setTab(TAB_APPLIED), 0, false));

		// Single tab.
		final int slx = cx;
		final int sly = cy;
		final int slw = singleLeftW();
		final int slh = ch;
		final int srx = slx + slw + 10;
		final int sry = cy;
		final int srw = singleRightW();
		final int srh = ch;

		final int cycleW = 94;
		final int searchW = Math.max(48, slw - 20 - cycleW - 6);
		this.searchBox = new EditBox(this.font, slx + 10, sly + 26, searchW, 18,
			Component.translatable("single.search"));
		this.searchBox.setHint(Component.translatable("single.search"));
		this.searchBox.setMaxLength(128);
		this.searchBox.setValue(this.searchQuery);
		this.searchBox.setResponder(value -> {
			this.searchQuery = value == null ? "" : value;
			this.refreshTargetList();
		});
		this.addRenderableWidget(this.searchBox);

		this.categoryCycleButton = this.addRenderableWidget(new PillButton(
			slx + slw - 10 - cycleW, sly + 26, cycleW, 18, Component.empty(),
			this::cycleCategory, 0, false));

		this.targetList = this.addRenderableWidget(new TargetListWidget(
			slx + 8, sly + 50, Math.max(30, slw - 16), Math.max(24, slh - 58),
			entry -> {
				this.selectedTarget = entry;
				this.selectedTargetKey = entry.id();
				this.updateAllWidgets();
			}));

		final int singleBottom = sry + srh - 8;
		final int actionY = singleBottom - 20;
		final int applyY = actionY - 26;
		final int chooseY = applyY - 26;
		final int singleFullW = Math.max(40, srw - 20);
		this.chooseSingleButton = this.addRenderableWidget(new PillButton(
			srx + 10, chooseY, singleFullW, 20, Component.empty(), this::choosePng, 0, false));
		this.applySingleButton = this.addRenderableWidget(new PillButton(
			srx + 10, applyY, singleFullW, 20, Component.empty(), this::applySingle, 0, true));
		final int halfW = (singleFullW - 6) / 2;
		this.restoreSingleButton = this.addRenderableWidget(new PillButton(
			srx + 10, actionY, halfW, 20, Component.empty(), this::restoreSelected, 0, false));
		this.openSingleButton = this.addRenderableWidget(new PillButton(
			srx + 10 + halfW + 6, actionY, singleFullW - halfW - 6, 20,
			Component.empty(), this::revealSourceInExplorer, 0, false));

		// Batch tab.
		final int blx = cx;
		final int bly = cy;
		final int blw = batchLeftW();
		final int blh = ch;
		final int brx = blx + blw + 10;
		final int bry = cy;
		final int brw = batchRightW();
		final int brh = ch;

		final int chipsY = bry + 24;
		// Quick presets: all categories, blocks only, or every non-block category.
		final int presetGap = 4;
		final int presetInner = Math.max(60, brw - 20);
		final int presetAllW = Math.max(26, Math.round(presetInner * 0.24f));
		final int presetBlocksW = Math.max(32, Math.round(presetInner * 0.34f));
		final int presetNonBlocksW = Math.max(34, presetInner - presetAllW - presetBlocksW - presetGap * 2);
		final int presetX = brx + 10;
		this.batchPresetAll = this.addRenderableWidget(new PillButton(
			presetX, chipsY, presetAllW, 18, Component.empty(), () -> {
				this.batchConfig.applyPreset(BatchConfig.Preset.ALL);
				this.refreshBatchData();
			}, 0, false));
		this.batchPresetBlocks = this.addRenderableWidget(new PillButton(
			presetX + presetAllW + presetGap, chipsY, presetBlocksW, 18, Component.empty(), () -> {
				this.batchConfig.applyPreset(BatchConfig.Preset.BLOCKS_ONLY);
				this.refreshBatchData();
			}, 0, false));
		this.batchPresetNonBlocks = this.addRenderableWidget(new PillButton(
			presetX + presetAllW + presetBlocksW + presetGap * 2, chipsY, presetNonBlocksW, 18,
			Component.empty(), () -> {
				this.batchConfig.applyPreset(BatchConfig.Preset.NON_BLOCKS_ONLY);
				this.refreshBatchData();
			}, 0, false));

		final int chipW = Math.max(44, (brw - 20 - 6) / 2);
		final int chipX0 = brx + 10;
		int chipIndex = 0;
		for (TextureCategory category : TextureCategory.values()) {
			final TextureCategory cat = category;
			int col = chipIndex % 2;
			int row = chipIndex / 2;
			PillButton chip = this.addRenderableWidget(new PillButton(
				chipX0 + col * (chipW + 6), chipsY + 22 + row * 21, chipW, 18,
				Component.empty(), () -> {
					this.batchConfig.toggle(cat);
					this.refreshBatchData();
				}, 0, false));
			this.categoryChips.put(cat, chip);
			chipIndex++;
		}

		final int excludeY = chipsY + 100;
		final int excludeW = Math.max(40, brw - 20 - 40 - 6);
		this.excludeBox = new EditBox(this.font, brx + 10, excludeY, excludeW, 18,
			Component.translatable("batch.exclude.label"));
		this.excludeBox.setHint(Component.translatable("batch.exclude.hint"));
		this.excludeBox.setMaxLength(160);
		this.excludeBox.setValue(this.excludeQuery);
		this.excludeBox.setResponder(value -> {
			this.excludeQuery = value == null ? "" : value;
			this.refreshBatchData();
		});
		this.addRenderableWidget(this.excludeBox);

		this.excludeClearButton = this.addRenderableWidget(new PillButton(
			brx + brw - 10 - 40, excludeY, 40, 18, Component.empty(), () -> {
				this.excludeBox.setValue("");
				this.excludeQuery = "";
				this.refreshBatchData();
			}, 0, false));

		final int batchApplyY = bry + brh - 8 - 20;
		this.applyBatchButton = this.addRenderableWidget(new PillButton(
			brx + 10, batchApplyY, Math.max(40, brw - 20), 20,
			Component.empty(), this::applyBatch, 0, true));

		final int batchChooseY = bly + blh - 8 - 20;
		final int batchActionY = batchChooseY - 26;
		final int batchFullW = Math.max(40, blw - 20);
		this.chooseBatchButton = this.addRenderableWidget(new PillButton(
			blx + 10, batchChooseY, batchFullW, 20, Component.empty(), this::choosePng, 0, false));
		final int batchHalfW = (batchFullW - 6) / 2;
		this.restoreBatchButton = this.addRenderableWidget(new PillButton(
			blx + 10, batchActionY, batchHalfW, 20, Component.empty(), this::restoreAll, 0, false));
		this.openBatchButton = this.addRenderableWidget(new PillButton(
			blx + 10 + batchHalfW + 6, batchActionY, batchFullW - batchHalfW - 6, 20,
			Component.empty(), this::revealSourceInExplorer, 0, false));

		// Applied tab.
		this.restoreAllAppliedButton = this.addRenderableWidget(new PillButton(
			cx + cw - 10 - 80, cy + 5, 80, 18, Component.empty(), this::restoreAll, 0, false));
		this.appliedSearchBox = new EditBox(this.font, cx + 10, cy + 27, Math.max(60, cw - 20), 18,
			Component.translatable("applied.search"));
		this.appliedSearchBox.setHint(Component.translatable("applied.search"));
		this.appliedSearchBox.setMaxLength(128);
		this.appliedSearchBox.setValue(this.appliedQuery);
		this.appliedSearchBox.setResponder(value -> {
			this.appliedQuery = value == null ? "" : value;
			this.refreshAppliedList();
		});
		this.addRenderableWidget(this.appliedSearchBox);

		this.appliedList = this.addRenderableWidget(new AppliedListWidget(
			cx + 8, cy + 50, Math.max(40, cw - 16), Math.max(24, ch - 58),
			this::openInSingle, this::restoreOne));

		// PNG library column docked on the right side.
		final int libX = libraryX();
		final int libW = libraryW();
		final int libBtnX = libX + 6;
		final int libBtnW = Math.max(34, libW - 12);
		final int importY = cy + ch - 8 - 18;
		final int openY = importY - 22;
		final int refreshY = openY - 22;
		this.libraryList = this.addRenderableWidget(new LibraryListWidget(
			libX + 6, cy + 24, libBtnW, Math.max(24, refreshY - 6 - (cy + 24)),
			this::selectLibraryFile));
		this.libraryRefreshButton = this.addRenderableWidget(new PillButton(
			libBtnX, refreshY, libBtnW, 18, Component.empty(), this::refreshLibrary, 0, false));
		this.libraryOpenButton = this.addRenderableWidget(new PillButton(
			libBtnX, openY, libBtnW, 18, Component.empty(), this::openLibraryFolder, 0, false));
		this.libraryImportButton = this.addRenderableWidget(new PillButton(
			libBtnX, importY, libBtnW, 18, Component.empty(), this::choosePng, 0, true));

		this.applyTabVisibility();
		this.refreshTargetList();
		this.refreshAppliedList();
		this.refreshBatchData();
		this.refreshLibraryList();
		this.updateAllWidgets();
	}

	private void scanTextures() {
		this.allTextures.clear();
		Map<Identifier, Resource> found = this.minecraft.getResourceManager()
			.listResources("textures", id -> id.getPath().endsWith(".png"));
		for (Identifier location : found.keySet()) {
			try {
				this.allTextures.add(TextureEntry.fromResource(location.getNamespace(), location.getPath()));
			} catch (IllegalArgumentException ignored) {
				// Skip IDs that cannot safely become a resource-pack path.
			}
		}
		this.allTextures.sort((a, b) -> a.id().compareTo(b.id()));
	}

	private TextureEntry findEntry(String id) {
		if (id == null) {
			return null;
		}
		for (TextureEntry entry : this.allTextures) {
			if (entry.id().equals(id)) {
				return entry;
			}
		}
		return null;
	}

	// ------------------------------------------------------------- navigation

	private void setTab(int newTab) {
		if (this.tab == newTab) {
			return;
		}
		this.tab = newTab;
		this.applyTabVisibility();
		this.updateAllWidgets();
		if (newTab == TAB_APPLIED) {
			this.refreshAppliedList();
		} else if (newTab == TAB_BATCH) {
			this.refreshBatchData();
		} else {
			this.refreshTargetList();
		}
	}

	private void applyTabVisibility() {
		final boolean single = this.tab == TAB_SINGLE;
		final boolean batch = this.tab == TAB_BATCH;
		final boolean applied = this.tab == TAB_APPLIED;

		this.show(this.searchBox, single);
		this.show(this.categoryCycleButton, single);
		this.show(this.targetList, single);
		this.show(this.chooseSingleButton, single);
		this.show(this.applySingleButton, single);
		this.show(this.restoreSingleButton, single);
		this.show(this.openSingleButton, single);

		this.show(this.batchPresetAll, batch);
		this.show(this.batchPresetBlocks, batch);
		this.show(this.batchPresetNonBlocks, batch);
		for (PillButton chip : this.categoryChips.values()) {
			this.show(chip, batch);
		}
		this.show(this.excludeBox, batch);
		this.show(this.excludeClearButton, batch);
		this.show(this.chooseBatchButton, batch);
		this.show(this.applyBatchButton, batch);
		this.show(this.restoreBatchButton, batch);
		this.show(this.openBatchButton, batch);

		this.show(this.appliedSearchBox, applied);
		this.show(this.appliedList, applied);
		this.show(this.restoreAllAppliedButton, applied);
	}

	private void show(AbstractWidget widget, boolean visible) {
		if (widget == null) {
			return;
		}
		widget.setVisible(visible);
		if (!visible) {
			widget.active = false;
		} else {
			widget.active = true;
		}
	}

	// ------------------------------------------------------------ data refresh

	private void refreshTargetList() {
		if (this.targetList == null) {
			return;
		}
		List<TextureEntry> filtered = TextureFilter.filter(this.allTextures, this.searchQuery, this.listCategory);
		this.targetList.setEntries(filtered, this.selectedTarget);
	}

	private void cycleCategory() {
		TextureCategory[] values = TextureCategory.values();
		if (this.listCategory == null) {
			this.listCategory = values[0];
		} else {
			int next = this.listCategory.ordinal() + 1;
			this.listCategory = next >= values.length ? null : values[next];
		}
		this.refreshTargetList();
		this.updateAllWidgets();
	}

	private void refreshBatchData() {
		this.batchTargets = this.batchConfig.filter(this.allTextures, this.excludeQuery);
		this.batchKeywordExcluded = this.batchConfig.keywordExcludedCount(this.allTextures, this.excludeQuery);
		this.updateAllWidgets();
	}

	private void refreshAppliedList() {
		if (this.appliedList == null) {
			return;
		}
		String query = this.appliedQuery == null ? "" : this.appliedQuery.trim().toLowerCase(Locale.ROOT);
		List<Map.Entry<String, TextureOverride>> filtered = new ArrayList<>();
		for (Map.Entry<String, TextureOverride> entry : this.store.sortedOverrides()) {
			String id = entry.getKey().toLowerCase(Locale.ROOT);
			String source = entry.getValue().sourceName == null ? "" : entry.getValue().sourceName.toLowerCase(Locale.ROOT);
			if (query.isEmpty() || id.contains(query) || source.contains(query)) {
				filtered.add(entry);
			}
		}
		this.appliedEntries = filtered;
		String empty = query.isEmpty() ? tr("applied.empty") : tr("applied.empty.search");
		this.appliedList.setEntries(filtered, empty);
	}

	private void refreshAfterStoreChange() {
		this.refreshAppliedList();
		this.refreshBatchData();
		this.updateAllWidgets();
	}

	private void updateAllWidgets() {
		if (this.tabSingleButton != null) {
			this.tabSingleButton.setSelected(this.tab == TAB_SINGLE);
			this.tabSingleButton.setMessage(Component.literal(tr("sidebar.tab.single")));
		}
		if (this.tabBatchButton != null) {
			this.tabBatchButton.setSelected(this.tab == TAB_BATCH);
			this.tabBatchButton.setMessage(Component.literal(tr("sidebar.tab.batch")));
		}
		if (this.tabAppliedButton != null) {
			this.tabAppliedButton.setSelected(this.tab == TAB_APPLIED);
			this.tabAppliedButton.setMessage(Component.literal(
				tr("sidebar.tab.applied", formatCount(this.store.overrideCount()))));
		}

		final boolean single = this.tab == TAB_SINGLE;
		final boolean batch = this.tab == TAB_BATCH;
		final boolean applied = this.tab == TAB_APPLIED;

		if (this.categoryCycleButton != null) {
			this.categoryCycleButton.setMessage(Component.literal(this.listCategory == null
				? tr("single.category.all")
				: tr("single.category.one", tr(this.listCategory.translationKey()))));
			this.categoryCycleButton.active = single;
		}
		if (this.chooseSingleButton != null) {
			this.chooseSingleButton.setMessage(Component.literal(this.pendingSource == null
				? tr("single.choose") : tr("single.change")));
			this.chooseSingleButton.active = single;
		}
		if (this.applySingleButton != null) {
			this.applySingleButton.active = single && this.selectedTarget != null && this.pendingSource != null;
			this.applySingleButton.setMessage(Component.literal(tr("single.apply")));
		}
		if (this.restoreSingleButton != null) {
			this.restoreSingleButton.active = single && this.selectedTarget != null
				&& this.store.isOverridden(this.selectedTarget.id());
			this.restoreSingleButton.setMessage(Component.literal(tr("single.restore")));
		}
		if (this.openSingleButton != null) {
			this.openSingleButton.active = single && this.pendingSource != null;
			this.openSingleButton.setMessage(Component.literal(tr("single.open")));
		}

		final BatchConfig.Preset currentPreset = this.batchConfig.preset();
		if (this.batchPresetAll != null) {
			this.batchPresetAll.setSelected(currentPreset == BatchConfig.Preset.ALL);
			this.batchPresetAll.setMessage(Component.literal(tr("batch.preset.all")));
			this.batchPresetAll.active = batch;
		}
		if (this.batchPresetBlocks != null) {
			this.batchPresetBlocks.setSelected(currentPreset == BatchConfig.Preset.BLOCKS_ONLY);
			this.batchPresetBlocks.setMessage(Component.literal(tr("batch.preset.blocks")));
			this.batchPresetBlocks.active = batch;
		}
		if (this.batchPresetNonBlocks != null) {
			this.batchPresetNonBlocks.setSelected(currentPreset == BatchConfig.Preset.NON_BLOCKS_ONLY);
			this.batchPresetNonBlocks.setMessage(Component.literal(tr("batch.preset.non_blocks")));
			this.batchPresetNonBlocks.active = batch;
		}

		if (!this.categoryChips.isEmpty()) {
			Map<TextureCategory, Integer> counts = this.batchConfig.countsByCategory(this.allTextures, this.excludeQuery);
			for (Map.Entry<TextureCategory, PillButton> entry : this.categoryChips.entrySet()) {
				PillButton chip = entry.getValue();
				TextureCategory category = entry.getKey();
				chip.setSelected(this.batchConfig.isIncluded(category));
				chip.setMessage(Component.literal(tr(category.translationKey()) + " "
					+ formatCount(counts.getOrDefault(category, 0))));
				chip.active = batch;
			}
		}
		if (this.chooseBatchButton != null) {
			this.chooseBatchButton.setMessage(Component.literal(this.pendingSource == null
				? tr("single.choose") : tr("single.change")));
			this.chooseBatchButton.active = batch;
		}
		if (this.excludeClearButton != null) {
			this.excludeClearButton.active = batch && this.excludeBox != null
				&& !this.excludeBox.getValue().isEmpty();
			this.excludeClearButton.setMessage(Component.literal(tr("batch.exclude.clear")));
		}
		if (this.applyBatchButton != null) {
			boolean canApply = batch && this.pendingSource != null && !this.batchTargets.isEmpty();
			this.applyBatchButton.active = canApply;
			this.applyBatchButton.setMessage(Component.literal(
				tr("batch.apply", formatCount(this.batchTargets.size()))));
		}
		if (this.restoreBatchButton != null) {
			this.restoreBatchButton.active = batch && this.store.overrideCount() > 0;
			this.restoreBatchButton.setMessage(Component.literal(tr("batch.restore")));
		}
		if (this.openBatchButton != null) {
			this.openBatchButton.active = batch && this.pendingSource != null;
			this.openBatchButton.setMessage(Component.literal(tr("batch.open")));
		}

		if (this.restoreAllAppliedButton != null) {
			this.restoreAllAppliedButton.active = applied && this.store.overrideCount() > 0;
			this.restoreAllAppliedButton.setMessage(Component.literal(tr("applied.restore_all")));
		}

		if (this.libraryRefreshButton != null) {
			this.libraryRefreshButton.setMessage(Component.literal(tr("library.refresh")));
		}
		if (this.libraryOpenButton != null) {
			this.libraryOpenButton.setMessage(Component.literal(tr("library.open")));
		}
		if (this.libraryImportButton != null) {
			this.libraryImportButton.setMessage(Component.literal(tr("library.import")));
		}
	}

	// --------------------------------------------------------------- actions

	private void refreshLibraryList() {
		this.libraryFiles = this.library.listPngs();
		if (this.libraryList != null) {
			this.libraryList.setEntries(this.libraryFiles, this.librarySelectedPath);
		}
	}

	private void refreshLibrary() {
		this.library.ensureExists();
		this.refreshLibraryList();
		this.setStatus(StatusKind.INFO, "status.library_refreshed", formatCount(this.libraryFiles.size()));
	}

	private void selectLibraryFile(Path file) {
		if (file == null) {
			return;
		}
		this.librarySelectedPath = file.toAbsolutePath().normalize();
		if (this.libraryList != null) {
			this.libraryList.setEntries(this.libraryFiles, this.librarySelectedPath);
		}
		this.loadLibraryPng(this.librarySelectedPath, 0);
	}

	private void loadLibraryPng(Path file, int importedCount) {
		CompletableFuture.supplyAsync(() -> PngSource.load(file), Util.backgroundExecutor())
			.whenComplete((source, error) -> this.minecraft.execute(() -> {
				if (this.minecraft.gui.screen() != this) {
					return;
				}
				if (error != null) {
					this.setStatus(StatusKind.ERROR, "error.load_failed", rootMessage(error));
					return;
				}
				if (this.librarySelectedPath != null && !this.librarySelectedPath.equals(source.path())) {
					return;
				}
				this.pendingSource = source;
				this.librarySelectedPath = source.path();
				if (this.libraryList != null) {
					this.libraryList.setEntries(this.libraryFiles, this.librarySelectedPath);
				}
				if (importedCount > 0) {
					this.setStatus(StatusKind.OK, "status.imported", formatCount(importedCount),
						source.fileName(), source.width() + "×" + source.height());
				} else {
					this.setStatus(StatusKind.OK, "status.source_loaded", source.fileName(),
						source.width() + "×" + source.height());
				}
				this.updateAllWidgets();
			}));
	}

	private List<Path> pickPngFiles() {
		try {
			FileDialog dialog = new FileDialog((Frame) null, tr("dialog.choose_png"), FileDialog.LOAD);
			dialog.setFilenameFilter((dir, name) -> name != null && name.toLowerCase(Locale.ROOT).endsWith(".png"));
			dialog.setFile("*.png");
			dialog.setMultipleMode(true);
			dialog.setVisible(true);
			File[] files = dialog.getFiles();
			dialog.dispose();
			List<Path> out = new ArrayList<>();
			if (files != null) {
				for (File file : files) {
					if (file != null) {
						out.add(file.toPath().toAbsolutePath().normalize());
					}
				}
			}
			return out;
		} catch (Throwable t) {
			this.setStatus(StatusKind.ERROR, "error.open_folder", rootMessage(t));
			return List.of();
		}
	}

	private void choosePng() {
		if (this.minecraft.gui.screen() != this) {
			return;
		}
		List<Path> picked = this.pickPngFiles();
		if (picked.isEmpty()) {
			return;
		}
		CompletableFuture.supplyAsync(() -> this.library.importFiles(picked), Util.backgroundExecutor())
			.whenComplete((result, error) -> this.minecraft.execute(() -> {
				if (this.minecraft.gui.screen() != this) {
					return;
				}
				if (error != null) {
					this.setStatus(StatusKind.ERROR, "error.import_failed", rootMessage(error));
					return;
				}
				this.refreshLibraryList();
				if (result.imported.isEmpty()) {
					String detail = result.firstError == null ? tr("library.empty") : result.firstError;
					this.setStatus(StatusKind.ERROR, "error.import_failed", detail);
					return;
				}
				Path first = result.imported.get(0);
				this.librarySelectedPath = first;
				if (this.libraryList != null) {
					this.libraryList.setEntries(this.libraryFiles, first);
				}
				this.loadLibraryPng(first, result.imported.size());
			}));
	}

	private void openLibraryFolder() {
		Path target = this.library.directory();
		this.library.ensureExists();
		try {
			String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
			ProcessBuilder pb;
			if (os.contains("win")) {
				pb = new ProcessBuilder("explorer.exe", target.toString());
			} else if (os.contains("mac")) {
				pb = new ProcessBuilder("open", target.toString());
			} else {
				pb = new ProcessBuilder("xdg-open", target.toString());
			}
			pb.start();
			this.setStatus(StatusKind.INFO, "status.library_opened", target.toString());
		} catch (Throwable t) {
			this.setStatus(StatusKind.ERROR, "error.open_folder", rootMessage(t));
		}
	}

	private void applySingle() {
		if (this.selectedTarget == null) {
			this.setStatus(StatusKind.ERROR, "error.no_target");
			return;
		}
		if (this.pendingSource == null) {
			this.setStatus(StatusKind.ERROR, "error.no_source");
			return;
		}
		try {
			this.store.applySingle(this.selectedTarget, this.pendingSource);
			this.setStatus(StatusKind.OK, "status.single_applied",
				displayName(this.selectedTarget), this.pendingSource.fileName());
		} catch (UserError e) {
			this.setStatus(StatusKind.ERROR, e.translationKey(), e.args());
			return;
		} catch (Throwable t) {
			this.setStatus(StatusKind.ERROR, "error.write_failed", rootMessage(t));
			return;
		}
		this.refreshAfterStoreChange();
		this.reloadManagedPack(true);
	}

	private void applyBatch() {
		if (this.pendingSource == null) {
			this.setStatus(StatusKind.ERROR, "error.no_source");
			return;
		}
		if (this.batchTargets.isEmpty()) {
			this.setStatus(StatusKind.ERROR, "error.no_targets");
			return;
		}
		final int count = this.batchTargets.size();
		try {
			this.store.applyBatch(new ArrayList<>(this.batchTargets), this.pendingSource);
			this.setStatus(StatusKind.OK, "status.batch_applied", formatCount(count), this.pendingSource.fileName());
		} catch (UserError e) {
			this.setStatus(StatusKind.ERROR, e.translationKey(), e.args());
			return;
		} catch (Throwable t) {
			this.setStatus(StatusKind.ERROR, "error.write_failed", rootMessage(t));
			return;
		}
		this.refreshAfterStoreChange();
		this.reloadManagedPack(true);
	}

	private void restoreSelected() {
		if (this.selectedTarget == null || !this.store.isOverridden(this.selectedTarget.id())) {
			return;
		}
		String name = displayName(this.selectedTarget);
		this.store.remove(this.selectedTarget.id());
		this.setStatus(StatusKind.OK, "status.restored", name);
		this.refreshAfterStoreChange();
		this.reloadManagedPack(this.store.overrideCount() > 0);
	}

	private void restoreOne(String id) {
		if (!this.store.isOverridden(id)) {
			return;
		}
		this.store.remove(id);
		this.setStatus(StatusKind.OK, "status.restored", displayNameFromId(id));
		this.refreshAfterStoreChange();
		this.reloadManagedPack(this.store.overrideCount() > 0);
	}

	private void restoreAll() {
		int count = this.store.overrideCount();
		if (count == 0) {
			this.setStatus(StatusKind.INFO, "status.nothing_to_restore");
			return;
		}
		this.store.clearAll();
		this.setStatus(StatusKind.OK, "status.restored_all", formatCount(count));
		this.refreshAfterStoreChange();
		this.reloadManagedPack(false);
	}

	private void openInSingle(String id) {
		TextureEntry entry = TextureEntry.tryParseId(id);
		if (entry == null) {
			return;
		}
		this.selectedTarget = entry;
		this.selectedTargetKey = entry.id();
		this.searchQuery = "";
		if (this.searchBox != null) {
			this.searchBox.setValue("");
		}
		this.listCategory = null;
		this.tab = TAB_SINGLE;
		this.applyTabVisibility();
		this.refreshTargetList();
		this.updateAllWidgets();
		this.setStatus(StatusKind.INFO, "status.opened_single", displayName(entry));
	}

	private void revealSourceInExplorer() {
		if (this.pendingSource == null) {
			this.setStatus(StatusKind.ERROR, "error.no_source");
			return;
		}
		Path target = this.pendingSource.path();
		try {
			String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
			ProcessBuilder pb;
			if (os.contains("win")) {
				pb = new ProcessBuilder("explorer.exe", "/select," + target.toAbsolutePath());
			} else if (os.contains("mac")) {
				pb = new ProcessBuilder("open", "-R", target.toAbsolutePath().toString());
			} else {
				pb = new ProcessBuilder("xdg-open", target.getParent().toAbsolutePath().toString());
			}
			pb.start();
			this.setStatus(StatusKind.INFO, "status.source_loaded", this.pendingSource.fileName(),
				this.pendingSource.width() + "×" + this.pendingSource.height());
		} catch (Throwable t) {
			this.setStatus(StatusKind.ERROR, "error.open_folder", rootMessage(t));
		}
	}

	private void reloadManagedPack(boolean enablePack) {
		try {
			this.previewRefreshPending = true;
			CompletableFuture<Void> future = TextureReplacerClient.syncManagedPack(this.minecraft, enablePack);
			future.whenComplete((ignored, error) -> this.minecraft.execute(() -> {
				if (!(this.minecraft.gui.overlay() instanceof LoadingOverlay)) {
					this.previewCache.clear();
					this.previewRefreshPending = false;
				}
				if (error != null) {
					this.setStatus(StatusKind.ERROR, "error.reload_failed", rootMessage(error));
				}
				if (this.minecraft.gui.screen() == this) {
					this.updateAllWidgets();
				}
			}));
		} catch (Throwable t) {
			this.previewRefreshPending = false;
			this.setStatus(StatusKind.ERROR, "error.reload_failed", rootMessage(t));
		}
	}

	@Override
	public void tick() {
		super.tick();
		if (this.previewRefreshPending && !(this.minecraft.gui.overlay() instanceof LoadingOverlay)) {
			this.previewRefreshPending = false;
			this.previewCache.clear();
		}
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(this.parent);
	}

	// --------------------------------------------------------------- rendering

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		// Draw the opaque workspace first; Screen's default extractRenderState then
		// extracts all widgets on top of it in the next stratum.
		this.drawBackdrop(graphics);
		this.drawStaticLayer(graphics);
	}

	private void drawBackdrop(GuiGraphicsExtractor g) {
		g.fillGradient(0, 0, this.width, this.height, UiTheme.BG_TOP, UiTheme.BG);
		g.fill(0, 0, this.width, 2, UiTheme.ACCENT);
		g.fill(0, this.height - 2, this.width, this.height, UiTheme.ACCENT_DARK);
		// Subtle technical grid in the header.
		int step = 24;
		for (int x = (this.width % step) - step; x < this.width; x += step) {
			g.fill(x, 2, x + 1, 30, 0x142B4763);
		}
		for (int y = 6; y < 30; y += 8) {
			g.fill(0, y, this.width, y + 1, 0x0D2B4763);
		}
	}

	private void drawStaticLayer(GuiGraphicsExtractor g) {
		String title = this.title.getString();
		stext(g, title, 20, 10, UiTheme.TEXT);
		String subtitle = tr("gui.texturereplacer.subtitle");
		int subtitleX = 20 + this.font.width(title) + 10;
		int subtitleW = Math.max(20, this.width - subtitleX - 16);
		sctextLeft(g, this.truncate(subtitle, (int) (subtitleW / 0.75f)), subtitleX, 13, 0.75f, UiTheme.MUTED);

		this.drawSidebar(g);
		switch (this.tab) {
			case TAB_SINGLE -> this.drawSingle(g);
			case TAB_BATCH -> this.drawBatch(g);
			case TAB_APPLIED -> this.drawApplied(g);
			default -> {
			}
		}

		String status = this.truncate(tr(this.statusKey, this.statusArgs), mainContentW());
		stext(g, status, contentX(), statusY(), switch (this.statusKind) {
			case OK -> UiTheme.OK;
			case ERROR -> UiTheme.DANGER;
			case INFO -> UiTheme.MUTED;
		});

		this.drawLibrary(g);
	}

	private void drawLibrary(GuiGraphicsExtractor g) {
		int lx = libraryX();
		int ly = bodyY();
		int lw = libraryW();
		int lh = cardH();
		this.card(g, lx, ly, lw, lh);
		stext(g, tr("library.title"), lx + 8, ly + 8, UiTheme.TEXT);
		if (lw >= 90) {
			String count = tr("library.count", formatCount(this.libraryFiles.size()));
			sctextRight(g, count, lx + lw - 8, ly + 10, 0.5f, UiTheme.MUTED);
		}
		if (this.libraryFiles.isEmpty()) {
			int listTop = ly + 24;
			int listBottom = ly + lh - 8 - 18 - 44 - 6;
			int centerY = Math.max(listTop + 8, (listTop + listBottom) / 2 - 8);
			String empty = this.truncate(tr("library.empty"), Math.max(20, lw - 12));
			sctextCentered(g, empty, lx + lw / 2, centerY, 0.75f, UiTheme.MUTED);
			String hint = this.truncate(tr("library.empty.hint"), (int) Math.max(12, (lw - 12) / 0.5f));
			sctextCentered(g, hint, lx + lw / 2, centerY + 12, 0.5f, UiTheme.DIM);
		}
	}

	private void drawSidebar(GuiGraphicsExtractor g) {
		int x = 4;
		int y = 30;
		int w = sidebarW() + 8;
		int bottom = statusY() - 4;
		g.fill(x, y, x + w, bottom, UiTheme.PANEL);
		border(g, x, y, w, bottom - y, UiTheme.BORDER);
		stext(g, tr("sidebar.title"), 12, bodyY() + 4, UiTheme.ACCENT);

		int hintBase = bottom - 34;
		String keyName = TextureReplacerClient.openKey() != null
			? TextureReplacerClient.openKey().getTranslatedKeyMessage().getString() : "K";
		sctextLeft(g, this.truncate(tr("sidebar.hint.key", keyName), (int) ((sidebarW() - 6) / 0.5f)),
			10, hintBase, 0.5f, UiTheme.MUTED);
		sctextLeft(g, this.truncate(tr("sidebar.hint.reload"), (int) ((sidebarW() - 6) / 0.5f)),
			10, hintBase + 9, 0.5f, UiTheme.DIM);
		sctextLeft(g, this.truncate(tr("sidebar.hint.persist"), (int) ((sidebarW() - 6) / 0.5f)),
			10, hintBase + 18, 0.5f, UiTheme.DIM);
	}

	private void drawSingle(GuiGraphicsExtractor g) {
		int lx = contentX();
		int ly = bodyY();
		int lw = singleLeftW();
		int lh = cardH();
		int rx = lx + lw + 10;
		int rw = singleRightW();

		this.card(g, lx, ly, lw, lh);
		this.card(g, rx, ly, rw, lh);

		stext(g, tr("single.left.title"), lx + 10, ly + 8, UiTheme.TEXT);
		String count = tr("single.left.count", formatCount(this.targetList.entryCount()),
			formatCount(this.allTextures.size()));
		sctextRight(g, count, lx + lw - 10, ly + 11, 0.5f, UiTheme.MUTED);

		stext(g, tr("single.right.title"), rx + 10, ly + 8, UiTheme.TEXT);

		int pv = clamp((lh - 118) / 2, 28, 96);
		pv = Math.min(pv, Math.max(24, (rw - 18) / 2));
		int pvX = rx + (rw - pv) / 2;
		int pvY = ly + 28;
		TextureEntry target = this.selectedTarget;
		PixelPreview preview = target == null ? PixelPreview.invalid() : this.previewForCurrent(target);
		drawPreview(g, pvX, pvY, pv, preview, target != null);

		int line1Y = pvY + pv + 6;
		String line1 = target == null
			? tr("single.line.empty")
			: tr("single.line.target", displayName(target), tr(target.category().translationKey()));
		centered(g, this.truncate(line1, rw - 16), rx + rw / 2, line1Y, target == null ? UiTheme.MUTED : UiTheme.TEXT);

		int nextY = line1Y + 11;
		if (target != null) {
			TextureOverride current = this.store.override(target.id());
			String line2 = current != null
				? tr("single.line.current_over", current.sourceName == null ? "?" : current.sourceName)
				: tr("single.line.current_vanilla");
			centered(g, this.truncate(line2, rw - 16), rx + rw / 2, nextY,
				current != null ? UiTheme.OK : UiTheme.MUTED);
			nextY += 13;
		}

		String fileLine = this.pendingSource == null
			? tr("single.source_none")
			: tr("single.source_info", this.pendingSource.fileName(),
				String.valueOf(this.pendingSource.width()), String.valueOf(this.pendingSource.height()));
		if (this.chooseSingleButton != null && nextY + 8 <= this.chooseSingleButton.getY() - 4) {
			centered(g, this.truncate(fileLine, rw - 16), rx + rw / 2, nextY,
				this.pendingSource == null ? UiTheme.DIM : UiTheme.TEXT_SOFT);
		}
	}

	private void drawBatch(GuiGraphicsExtractor g) {
		int lx = contentX();
		int ly = bodyY();
		int lw = batchLeftW();
		int lh = cardH();
		int rx = lx + lw + 10;
		int rw = batchRightW();

		this.card(g, lx, ly, lw, lh);
		this.card(g, rx, ly, rw, lh);

		stext(g, tr("batch.left.title"), lx + 10, ly + 8, UiTheme.TEXT);
		stext(g, tr("batch.right.title"), rx + 10, ly + 8, UiTheme.TEXT);

		// Left: source preview.
		int actionY = ly + lh - 8 - 20 - 26;
		int py = ly + 32;
		int pv = clamp(Math.min(actionY - py - 30, lw - 16), 24, 96);
		int px = lx + (lw - pv) / 2;
		PixelPreview preview = this.pendingSource == null
			? PixelPreview.invalid() : this.pendingSource.preview();
		drawPreview(g, px, py, pv, preview, this.pendingSource != null);

		int textY = py + pv + 6;
		if (this.pendingSource == null) {
			if (textY + 6 <= actionY - 6) {
				sctextCentered(g, this.truncate(tr("batch.source_empty"), (int) ((lw - 12) / 0.5f)),
					lx + lw / 2, textY, 0.5f, UiTheme.MUTED);
			}
		} else {
			if (textY + 8 <= actionY - 6) {
				sctextCentered(g, this.truncate(tr("batch.source_label"), (int) ((lw - 12) / 0.5f)),
					lx + lw / 2, textY, 0.5f, UiTheme.TEXT_SOFT);
			}
			int fileY = textY + 11;
			if (fileY + 6 <= actionY - 4) {
				String fileLine = tr("single.source_info", this.pendingSource.fileName(),
					String.valueOf(this.pendingSource.width()), String.valueOf(this.pendingSource.height()));
				sctextCentered(g, this.truncate(fileLine, (int) ((lw - 12) / 0.5f)),
					lx + lw / 2, fileY, 0.5f, UiTheme.MUTED);
			}
		}

		// Right: exclude label and summary.
		int chipsY = ly + 24;
		int excludeLabelY = chipsY + 88;
		stext(g, tr("batch.exclude.label"), rx + 10, excludeLabelY, UiTheme.TEXT_SOFT);

		int applyY = ly + lh - 8 - 20;
		int summaryY = Math.max(ly + 146, applyY - 22);
		if (summaryY + 8 <= applyY) {
			String countLine = tr("batch.count", formatCount(this.batchTargets.size()),
				formatCount(this.allTextures.size()));
			stext(g, this.truncate(countLine, rw - 20), rx + 10, summaryY, UiTheme.ACCENT);
			if (summaryY + 18 <= applyY) {
				String excluded = this.batchKeywordExcluded > 0
					? tr("batch.count.excluded", formatCount(this.batchKeywordExcluded))
					: tr("batch.count.excluded_none");
				String line = tr("batch.selected.summary", this.selectedCategoryNames()) + excluded;
				sctextLeft(g, this.truncate(line, (int) ((rw - 20) / 0.5f)),
					rx + 10, summaryY + 11, 0.5f, UiTheme.MUTED);
			}
		}
	}

	private void drawApplied(GuiGraphicsExtractor g) {
		int cx = contentX();
		int cy = bodyY();
		int cw = mainContentW();
		int ch = cardH();
		this.card(g, cx, cy, cw, ch);

		stext(g, tr("applied.title"), cx + 10, cy + 10, UiTheme.TEXT);
		String count = tr("applied.count", formatCount(this.appliedEntries.size()),
			formatCount(this.store.overrideCount()));
		if (this.restoreAllAppliedButton != null) {
			sctextRight(g, count, this.restoreAllAppliedButton.getX() - 8, cy + 11, 0.5f, UiTheme.MUTED);
		}
	}

	private String selectedCategoryNames() {
		List<String> names = new ArrayList<>();
		for (TextureCategory category : TextureCategory.values()) {
			if (this.batchConfig.isIncluded(category)) {
				names.add(tr(category.translationKey()));
			}
		}
		return String.join("、", names);
	}

	private PixelPreview previewForCurrent(TextureEntry target) {
		String id = target.id();
		if (this.previewCache.containsKey(id)) {
			return this.previewCache.get(id);
		}
		PixelPreview preview = PixelPreview.invalid();
		Identifier location = Identifier.fromNamespaceAndPath(target.namespace(),
			"textures/" + target.path() + ".png");
		Optional<Resource> resource = this.minecraft.getResourceManager().getResource(location);
		if (resource.isPresent()) {
			try (InputStream in = resource.get().open()) {
				preview = PixelPreview.sample(ImageIO.read(in));
			} catch (IOException | RuntimeException ignored) {
				preview = PixelPreview.invalid();
			}
		}
		this.previewCache.put(id, preview);
		return preview;
	}

	private void card(GuiGraphicsExtractor g, int x, int y, int w, int h) {
		g.fill(x, y, x + w, y + h, UiTheme.PANEL);
		border(g, x, y, w, h, UiTheme.BORDER);
		g.fill(x + 1, y + 1, x + w - 1, y + 2, UiTheme.BORDER_SOFT);
	}

	private void drawPreview(GuiGraphicsExtractor g, int x, int y, int size, PixelPreview preview, boolean valid) {
		g.fill(x - 1, y - 1, x + size + 1, y + size + 1, UiTheme.BORDER);
		int cells = 8;
		for (int cy = 0; cy < cells; cy++) {
			for (int cx = 0; cx < cells; cx++) {
				int x0 = x + cx * size / cells;
				int y0 = y + cy * size / cells;
				int x1 = x + (cx + 1) * size / cells;
				int y1 = y + (cy + 1) * size / cells;
				if (x1 <= x0) {
					x1 = x0 + 1;
				}
				if (y1 <= y0) {
					y1 = y0 + 1;
				}
				g.fill(x0, y0, x1, y1, ((cx + cy) & 1) == 0 ? UiTheme.PREVIEW_A : UiTheme.PREVIEW_B);
			}
		}
		if (valid && preview != null && preview.valid()) {
			int drawW = size;
			int drawH = size;
			if (preview.width() >= preview.height()) {
				drawH = Math.max(1, Math.round((float) size * preview.height() / preview.width()));
			} else {
				drawW = Math.max(1, Math.round((float) size * preview.width() / preview.height()));
			}
			int ox = x + (size - drawW) / 2;
			int oy = y + (size - drawH) / 2;
			for (int py = 0; py < preview.height(); py++) {
				int y0 = oy + py * drawH / preview.height();
				int y1 = oy + (py + 1) * drawH / preview.height();
				if (y1 <= y0) {
					y1 = y0 + 1;
				}
				for (int px = 0; px < preview.width(); px++) {
					int argb = preview.pixel(px, py);
					if ((argb >>> 24) == 0) {
						continue;
					}
					int x0 = ox + px * drawW / preview.width();
					int x1 = ox + (px + 1) * drawW / preview.width();
					if (x1 <= x0) {
						x1 = x0 + 1;
					}
					g.fill(x0, y0, x1, y1, argb);
				}
			}
		}
		border(g, x - 1, y - 1, size + 2, size + 2, valid ? UiTheme.ACCENT_SOFT : UiTheme.BORDER_SOFT);
	}

	// ------------------------------------------------------------- text helpers

	private void stext(GuiGraphicsExtractor g, String text, int x, int y, int color) {
		g.text(this.font, text, x, y, color, false);
	}

	private void centered(GuiGraphicsExtractor g, String text, int cx, int y, int color) {
		this.stext(g, text, cx - this.font.width(text) / 2, y, color);
	}

	private void sctextLeft(GuiGraphicsExtractor g, String text, int x, int y, float scale, int color) {
		org.joml.Matrix3x2fStack pose = g.pose();
		pose.pushMatrix();
		pose.translate(x, y);
		pose.scale(scale, scale);
		g.text(this.font, text, 0, 0, color, false);
		pose.popMatrix();
	}

	private void sctextCentered(GuiGraphicsExtractor g, String text, int cx, int y, float scale, int color) {
		int w = this.font.width(text);
		this.sctextLeft(g, text, Math.round(cx - w * scale / 2.0f), y, scale, color);
	}

	private void sctextRight(GuiGraphicsExtractor g, String text, int rightX, int y, float scale, int color) {
		int w = this.font.width(text);
		this.sctextLeft(g, text, Math.round(rightX - w * scale), y, scale, color);
	}

	private String truncate(String text, int maxWidth) {
		if (maxWidth <= 0) {
			return "";
		}
		return this.font.plainSubstrByWidth(text == null ? "" : text, maxWidth);
	}

	private static void border(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
		if (w <= 0 || h <= 0) {
			return;
		}
		g.fill(x, y, x + w, y + 1, color);
		g.fill(x, y + h - 1, x + w, y + h, color);
		g.fill(x, y + 1, x + 1, y + h - 1, color);
		g.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
	}

	// ---------------------------------------------------------- text / formatting

	private String displayName(TextureEntry entry) {
		return this.nameCache.computeIfAbsent(entry.id(), id -> {
			String key = "texture." + entry.namespace() + "." + entry.path().replace('/', '.');
			String translated;
			try {
				translated = Component.translatable(key).getString();
			} catch (RuntimeException e) {
				translated = key;
			}
			if (translated != null && !translated.equals(key) && !translated.isBlank()) {
				return translated;
			}
			return entry.namespace().equals("minecraft") ? entry.path() : entry.namespace() + ":" + entry.path();
		});
	}

	private String displayNameFromId(String id) {
		TextureEntry entry = TextureEntry.tryParseId(id);
		return entry != null ? this.displayName(entry) : id;
	}

	private static String tr(String key, Object... args) {
		return Component.translatable(key, args).getString();
	}

	private static String formatCount(int value) {
		return NumberFormat.getIntegerInstance(Locale.US).format(value);
	}

	private static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}

	private void setStatus(StatusKind kind, String key, Object... args) {
		this.statusKind = kind;
		this.statusKey = key;
		this.statusArgs = args == null ? new Object[0] : args;
	}

	private static String rootMessage(Throwable throwable) {
		Throwable cause = throwable;
		while ((cause instanceof CompletionException || cause instanceof ExecutionException)
			&& cause.getCause() != null) {
			cause = cause.getCause();
		}
		if (cause instanceof UserError userError) {
			return tr(userError.translationKey(), userError.args());
		}
		String message = cause.getMessage();
		return message == null || message.isBlank() ? cause.getClass().getSimpleName() : message;
	}

	// ------------------------------------------------------------------ theme

	private enum StatusKind {
		INFO,
		OK,
		ERROR
	}

	private static final class UiTheme {
		static final int BG = 0xFF08111C;
		static final int BG_TOP = 0xFF0D1B2B;
		static final int PANEL = 0xFF101D2D;
		static final int PANEL_INNER = 0xFF0B1624;
		static final int PANEL_HOVER = 0xFF1B3147;
		static final int BORDER = 0xFF223C55;
		static final int BORDER_SOFT = 0xFF1A2C3F;
		static final int ACCENT = 0xFF47D7FF;
		static final int ACCENT_SOFT = 0xFF2A8FB5;
		static final int ACCENT_DARK = 0xFF104A63;
		static final int TEXT = 0xFFF2F8FF;
		static final int TEXT_SOFT = 0xFFC9DCEC;
		static final int MUTED = 0xFF8FA8BE;
		static final int DIM = 0xFF5D748A;
		static final int OK = 0xFF7BF0A5;
		static final int DANGER = 0xFFFF7A86;
		static final int PREVIEW_A = 0xFF162536;
		static final int PREVIEW_B = 0xFF0E1926;

		static int categoryColor(TextureCategory category) {
			return switch (category) {
				case BLOCKS -> 0xFF6FE3C4;
				case ITEMS -> 0xFFFFC66D;
				case ENTITIES -> 0xFFFF8F8F;
				case GUI -> 0xFF7BD1FF;
				case EFFECTS -> 0xFFC09CFF;
				case OTHER -> 0xFF9DB2C7;
			};
		}

		private UiTheme() {
		}
	}

	// --------------------------------------------------------------- widgets

	private static final class PillButton extends AbstractWidget {
		private final Runnable onPress;
		private final int dotColor;
		private final boolean primary;
		private boolean selected;

		private PillButton(int x, int y, int width, int height, Component message, Runnable onPress,
			int dotColor, boolean primary) {
			super(x, y, width, height, message);
			this.onPress = onPress;
			this.dotColor = dotColor;
			this.primary = primary;
		}

		private void setSelected(boolean selected) {
			this.selected = selected;
		}

		@Override
		protected void extractWidgetRenderState(GuiGraphicsExtractor g) {
			int background;
			int borderColor;
			int textColor;
			if (!this.active) {
				background = 0xFF0C1724;
				borderColor = UiTheme.BORDER_SOFT;
				textColor = UiTheme.DIM;
			} else if (this.selected) {
				background = UiTheme.ACCENT_DARK;
				borderColor = UiTheme.ACCENT;
				textColor = UiTheme.TEXT;
			} else if (this.primary) {
				background = this.isHovered() ? UiTheme.ACCENT : UiTheme.ACCENT_SOFT;
				borderColor = this.isHovered() ? UiTheme.TEXT : UiTheme.ACCENT;
				textColor = UiTheme.BG;
			} else {
				background = this.isHovered() ? UiTheme.PANEL_HOVER : UiTheme.PANEL_INNER;
				borderColor = this.isHovered() ? UiTheme.ACCENT_SOFT : UiTheme.BORDER;
				textColor = UiTheme.TEXT;
			}
			g.fill(this.getX(), this.getY(), this.getRight(), this.getBottom(), background);
			if (this.selected) {
				g.fill(this.getX(), this.getY(), this.getX() + 3, this.getBottom(), UiTheme.ACCENT);
			}
			if (this.dotColor != 0) {
				g.fill(this.getX() + 6, this.getY() + this.getHeight() / 2 - 2,
					this.getX() + 10, this.getY() + this.getHeight() / 2 + 2,
					this.active ? this.dotColor : UiTheme.DIM);
			}
			border(g, this.getX(), this.getY(), this.getWidth(), this.getHeight(), borderColor);

			Font font = Minecraft.getInstance().font;
			int innerW = Math.max(6, this.getWidth() - (this.dotColor != 0 ? 21 : 12));
			String label = font.plainSubstrByWidth(this.getMessage().getString(), innerW);
			int centerX = this.getX() + this.getWidth() / 2 + (this.dotColor != 0 ? 2 : 0);
			g.text(font, label, centerX - font.width(label) / 2,
				this.getY() + (this.getHeight() - 8) / 2, textColor, false);
		}

		@Override
		public void onClick(MouseButtonEvent event, boolean doubleClick) {
			this.onPress.run();
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			output.add(NarratedElementType.TITLE, this.getMessage());
		}
	}

	private final class TargetListWidget extends AbstractWidget {
		private final Consumer<TextureEntry> onSelect;
		private List<TextureEntry> entries = List.of();
		private String selectedId;
		private int scroll;

		private TargetListWidget(int x, int y, int width, int height, Consumer<TextureEntry> onSelect) {
			super(x, y, width, height, Component.empty());
			this.onSelect = onSelect;
		}

		private void setEntries(List<TextureEntry> entries, TextureEntry selected) {
			this.entries = List.copyOf(entries);
			this.selectedId = selected == null ? null : selected.id();
			if (this.selectedId != null) {
				for (int i = 0; i < this.entries.size(); i++) {
					if (this.entries.get(i).id().equals(this.selectedId)) {
						this.scrollToVisible(i);
						break;
					}
				}
			}
			this.clampScroll();
		}

		private int entryCount() {
			return this.entries.size();
		}

		private int visibleRows() {
			return Math.max(1, this.getHeight() / ROW_H);
		}

		private int maxScroll() {
			return Math.max(0, this.entries.size() - this.visibleRows());
		}

		private void clampScroll() {
			this.scroll = clamp(this.scroll, 0, this.maxScroll());
		}

		private void scrollToVisible(int index) {
			int rows = this.visibleRows();
			if (index < this.scroll) {
				this.scroll = index;
			} else if (index >= this.scroll + rows) {
				this.scroll = index - rows + 1;
			}
			this.clampScroll();
		}

		@Override
		protected void extractWidgetRenderState(GuiGraphicsExtractor g) {
			int mouseX = g.mouseX();
			int mouseY = g.mouseY();
			g.fill(this.getX(), this.getY(), this.getRight(), this.getBottom(), UiTheme.PANEL_INNER);
			border(g, this.getX(), this.getY(), this.getWidth(), this.getHeight(), UiTheme.BORDER_SOFT);

			g.enableScissor(this.getX() + 1, this.getY() + 1, this.getRight() - 1, this.getBottom() - 1);
			for (int i = this.scroll; i < this.entries.size(); i++) {
				int rowY = this.getY() + (i - this.scroll) * ROW_H;
				if (rowY >= this.getBottom()) {
					break;
				}
				TextureEntry entry = this.entries.get(i);
				boolean selected = entry.id().equals(this.selectedId);
				boolean hovered = mouseX >= this.getX() && mouseX < this.getRight()
					&& mouseY >= rowY && mouseY < rowY + ROW_H;
				if (selected) {
					g.fill(this.getX() + 1, rowY, this.getRight() - 1, rowY + ROW_H, UiTheme.ACCENT_DARK);
					g.fill(this.getX() + 1, rowY, this.getX() + 3, rowY + ROW_H, UiTheme.ACCENT);
				} else if (hovered) {
					g.fill(this.getX() + 1, rowY, this.getRight() - 1, rowY + ROW_H, UiTheme.PANEL_HOVER);
				}
				g.fill(this.getX() + 8, rowY + ROW_H / 2 - 2,
					this.getX() + 12, rowY + ROW_H / 2 + 2, UiTheme.categoryColor(entry.category()));

				boolean isOverridden = TextureReplacerScreen.this.store.isOverridden(entry.id());
				String badge;
				int badgeColor;
				if (isOverridden) {
					badge = "OK";
					badgeColor = UiTheme.OK;
				} else {
					badge = tr(entry.category().translationKey());
					badgeColor = UiTheme.MUTED;
				}
				int badgeW = Math.round(Minecraft.getInstance().font.width(badge) * 0.5f);
				int nameMax = Math.max(20, this.getWidth() - 22 - badgeW - 12);
				String name = TextureReplacerScreen.this.truncate(
					TextureReplacerScreen.this.displayName(entry), nameMax);
				int textColor = selected ? UiTheme.TEXT : (hovered ? UiTheme.TEXT : UiTheme.TEXT_SOFT);
				g.text(Minecraft.getInstance().font, name, this.getX() + 17, rowY + 6, textColor, false);
				TextureReplacerScreen.this.sctextRight(g, badge, this.getRight() - 6, rowY + 7, 0.5f, badgeColor);
			}
			g.disableScissor();

			int max = this.maxScroll();
			if (max > 0) {
				int trackX = this.getRight() - 4;
				int trackTop = this.getY() + 2;
				int trackBottom = this.getBottom() - 2;
				int trackH = Math.max(8, trackBottom - trackTop);
				g.fill(trackX, trackTop, trackX + 2, trackBottom, UiTheme.BORDER_SOFT);
				int thumbH = Math.max(12, trackH * this.visibleRows() / this.entries.size());
				int thumbY = trackTop + (trackH - thumbH) * this.scroll / max;
				g.fill(trackX, thumbY, trackX + 2, thumbY + thumbH, UiTheme.ACCENT_SOFT);
			}
		}

		@Override
		public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
			if (!this.active || !this.visible || !event.isLeftMouse()) {
				return false;
			}
			double mouseX = event.x();
			double mouseY = event.y();
			if (mouseX < this.getX() || mouseX >= this.getRight() || mouseY < this.getY() || mouseY >= this.getBottom()) {
				return false;
			}
			int index = this.scroll + (int) ((mouseY - this.getY()) / ROW_H);
			if (index < 0 || index >= this.entries.size()) {
				return false;
			}
			TextureEntry entry = this.entries.get(index);
			this.selectedId = entry.id();
			this.onSelect.accept(entry);
			return true;
		}

		@Override
		public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
			if (!this.active || !this.visible || verticalAmount == 0.0) {
				return false;
			}
			if (mouseX < this.getX() || mouseX >= this.getRight() || mouseY < this.getY() || mouseY >= this.getBottom()) {
				return false;
			}
			if (this.maxScroll() <= 0) {
				return false;
			}
			this.scroll -= (int) Math.signum(verticalAmount) * 2;
			this.clampScroll();
			return true;
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			output.add(NarratedElementType.TITLE, Component.translatable("single.left.title"));
		}
	}

	private final class LibraryListWidget extends AbstractWidget {
		private final Consumer<Path> onSelect;
		private List<Path> entries = List.of();
		private Path selectedPath;
		private int scroll;

		private LibraryListWidget(int x, int y, int width, int height, Consumer<Path> onSelect) {
			super(x, y, width, height, Component.literal(tr("library.title")));
			this.onSelect = onSelect;
		}

		private void setEntries(List<Path> entries, Path selected) {
			this.entries = List.copyOf(entries);
			this.selectedPath = selected == null ? null : selected.toAbsolutePath().normalize();
			this.clampScroll();
		}

		private int visibleRows() {
			return Math.max(1, (this.getHeight() - 2) / ROW_H);
		}

		private int maxScroll() {
			return Math.max(0, this.entries.size() - this.visibleRows());
		}

		private void clampScroll() {
			this.scroll = Math.max(0, Math.min(this.scroll, this.maxScroll()));
		}

		@Override
		protected void extractWidgetRenderState(GuiGraphicsExtractor g) {
			g.fill(this.getX(), this.getY(), this.getRight(), this.getBottom(),
				this.isHovered() && this.active ? UiTheme.PANEL_HOVER : UiTheme.PANEL_INNER);
			border(g, this.getX(), this.getY(), this.getWidth(), this.getHeight(), UiTheme.BORDER_SOFT);
			int visible = this.visibleRows();
			Font font = Minecraft.getInstance().font;
			for (int i = 0; i < visible; i++) {
				int index = this.scroll + i;
				if (index >= this.entries.size()) {
					break;
				}
				Path entry = this.entries.get(index);
				int rowY = this.getY() + 1 + i * ROW_H;
				boolean selected = this.selectedPath != null && this.selectedPath.equals(entry);
				if (selected) {
					g.fill(this.getX() + 1, rowY, this.getRight() - 1, rowY + ROW_H - 1, UiTheme.ACCENT_DARK);
					g.fill(this.getX() + 1, rowY, this.getX() + 3, rowY + ROW_H - 1, UiTheme.ACCENT);
				}
				String name = entry.getFileName() == null ? entry.toString() : entry.getFileName().toString();
				String shown = font.plainSubstrByWidth(name, Math.max(8, this.getWidth() - 16));
				g.text(font, shown, this.getX() + 8, rowY + 6, selected ? UiTheme.TEXT : UiTheme.TEXT_SOFT, false);
			}
			if (this.entries.size() > visible) {
				int trackX = this.getRight() - 4;
				int trackTop = this.getY() + 2;
				int trackBottom = this.getBottom() - 2;
				int trackH = Math.max(1, trackBottom - trackTop);
				g.fill(trackX, trackTop, trackX + 2, trackBottom, UiTheme.BORDER_SOFT);
				int thumbH = Math.max(8, trackH * visible / this.entries.size());
				int thumbY = trackTop + (trackH - thumbH) * this.scroll / Math.max(1, this.maxScroll());
				g.fill(trackX, thumbY, trackX + 2, thumbY + thumbH, UiTheme.ACCENT_SOFT);
			}
		}

		@Override
		public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
			if (!this.active || !this.visible || !event.isLeftMouse()) {
				return false;
			}
			double mouseX = event.x();
			double mouseY = event.y();
			if (mouseX < this.getX() || mouseX >= this.getRight() || mouseY < this.getY() || mouseY >= this.getBottom()) {
				return false;
			}
			int index = this.scroll + (int) ((mouseY - (this.getY() + 1)) / ROW_H);
			if (index >= 0 && index < this.entries.size()) {
				Path entry = this.entries.get(index);
				this.selectedPath = entry;
				this.onSelect.accept(entry);
				return true;
			}
			return true;
		}

		@Override
		public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
			if (!this.active || !this.visible || verticalAmount == 0.0) {
				return false;
			}
			if (mouseX < this.getX() || mouseX >= this.getRight() || mouseY < this.getY() || mouseY >= this.getBottom()) {
				return false;
			}
			int next = this.scroll - (int) Math.signum(verticalAmount);
			int clamped = Math.max(0, Math.min(next, this.maxScroll()));
			if (clamped != this.scroll) {
				this.scroll = clamped;
				return true;
			}
			return false;
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			output.add(NarratedElementType.TITLE, this.getMessage());
		}
	}

	private final class AppliedListWidget extends AbstractWidget {
		private final Consumer<String> onOpenSingle;
		private final Consumer<String> onRestore;
		private List<Map.Entry<String, TextureOverride>> entries = List.of();
		private String emptyMessage = "";
		private int scroll;

		private AppliedListWidget(int x, int y, int width, int height,
			Consumer<String> onOpenSingle, Consumer<String> onRestore) {
			super(x, y, width, height, Component.empty());
			this.onOpenSingle = onOpenSingle;
			this.onRestore = onRestore;
		}

		private void setEntries(List<Map.Entry<String, TextureOverride>> entries, String emptyMessage) {
			this.entries = List.copyOf(entries);
			this.emptyMessage = emptyMessage == null ? "" : emptyMessage;
			this.clampScroll();
		}

		private int visibleRows() {
			return Math.max(1, this.getHeight() / APPLIED_ROW_H);
		}

		private int maxScroll() {
			return Math.max(0, this.entries.size() - this.visibleRows());
		}

		private void clampScroll() {
			this.scroll = clamp(this.scroll, 0, this.maxScroll());
		}

		private int restoreButtonX() {
			return this.getRight() - 8 - 40;
		}

		private int singleButtonX() {
			return this.restoreButtonX() - 4 - 40;
		}

		@Override
		protected void extractWidgetRenderState(GuiGraphicsExtractor g) {
			int mouseX = g.mouseX();
			int mouseY = g.mouseY();
			g.fill(this.getX(), this.getY(), this.getRight(), this.getBottom(), UiTheme.PANEL_INNER);
			border(g, this.getX(), this.getY(), this.getWidth(), this.getHeight(), UiTheme.BORDER_SOFT);

			Font font = Minecraft.getInstance().font;
			if (this.entries.isEmpty()) {
				centered(g, TextureReplacerScreen.this.truncate(this.emptyMessage, this.getWidth() - 20),
					this.getX() + this.getWidth() / 2, this.getY() + this.getHeight() / 2 - 4, UiTheme.MUTED);
				return;
			}

			g.enableScissor(this.getX() + 1, this.getY() + 1, this.getRight() - 1, this.getBottom() - 1);
			for (int i = this.scroll; i < this.entries.size(); i++) {
				int rowY = this.getY() + (i - this.scroll) * APPLIED_ROW_H;
				if (rowY >= this.getBottom()) {
					break;
				}
				Map.Entry<String, TextureOverride> mapEntry = this.entries.get(i);
				String id = mapEntry.getKey();
				TextureOverride override = mapEntry.getValue();
				boolean rowHovered = mouseX >= this.getX() && mouseX < this.getRight()
					&& mouseY >= rowY && mouseY < rowY + APPLIED_ROW_H;
				if (rowHovered) {
					g.fill(this.getX() + 1, rowY, this.getRight() - 1, rowY + APPLIED_ROW_H, 0xFF132235);
				}
				g.fill(this.getX() + 1, rowY + APPLIED_ROW_H - 1, this.getRight() - 1, rowY + APPLIED_ROW_H,
					UiTheme.BORDER_SOFT);

				TextureEntry entry = TextureEntry.tryParseId(id);
				String name = entry != null ? TextureReplacerScreen.this.displayName(entry) : id;
				int buttonY = rowY + 5;
				int textMax = Math.max(40, this.singleButtonX() - (this.getX() + 10) - 8);
				g.text(font, TextureReplacerScreen.this.truncate(name, textMax),
					this.getX() + 10, rowY + 4, UiTheme.TEXT, false);

				String mode = switch (override.mode == null ? "" : override.mode) {
					case "single" -> tr("applied.mode.single");
					case "batch" -> tr("applied.mode.batch");
					default -> tr("applied.mode.external");
				};
				String meta = tr("applied.row.meta", mode,
					override.sourceName == null ? "?" : override.sourceName,
					String.valueOf(override.width), String.valueOf(override.height));
				String metaTrimmed = TextureReplacerScreen.this.truncate(meta, (int) (textMax / 0.5f));
				TextureReplacerScreen.this.sctextLeft(g, metaTrimmed, this.getX() + 10, rowY + 15, 0.5f,
					UiTheme.MUTED);

				boolean singleHover = rowHovered && mouseX >= this.singleButtonX()
					&& mouseX < this.singleButtonX() + 40 && mouseY >= buttonY && mouseY < buttonY + 18;
				boolean restoreHover = rowHovered && mouseX >= this.restoreButtonX()
					&& mouseX < this.restoreButtonX() + 40 && mouseY >= buttonY && mouseY < buttonY + 18;
				this.drawRowButton(g, font, this.singleButtonX(), buttonY, 40, 18, tr("applied.open_single"), singleHover);
				this.drawRowButton(g, font, this.restoreButtonX(), buttonY, 40, 18, tr("applied.restore"), restoreHover);
			}
			g.disableScissor();

			int max = this.maxScroll();
			if (max > 0) {
				int trackX = this.getRight() - 4;
				int trackTop = this.getY() + 2;
				int trackBottom = this.getBottom() - 2;
				int trackH = Math.max(8, trackBottom - trackTop);
				g.fill(trackX, trackTop, trackX + 2, trackBottom, UiTheme.BORDER_SOFT);
				int thumbH = Math.max(12, trackH * this.visibleRows() / this.entries.size());
				int thumbY = trackTop + (trackH - thumbH) * this.scroll / max;
				g.fill(trackX, thumbY, trackX + 2, thumbY + thumbH, UiTheme.ACCENT_SOFT);
			}
		}

		private void drawRowButton(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h,
			String label, boolean hovered) {
			g.fill(x, y, x + w, y + h, hovered ? UiTheme.ACCENT_DARK : UiTheme.PANEL_HOVER);
			border(g, x, y, w, h, hovered ? UiTheme.ACCENT : UiTheme.BORDER);
			g.text(font, label, x + (w - font.width(label)) / 2, y + (h - 8) / 2,
				hovered ? UiTheme.TEXT : UiTheme.TEXT_SOFT, false);
		}

		private int rowIndexAt(double mouseY) {
			return this.scroll + (int) ((mouseY - this.getY()) / APPLIED_ROW_H);
		}

		@Override
		public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
			if (!this.active || !this.visible || !event.isLeftMouse()) {
				return false;
			}
			double mouseX = event.x();
			double mouseY = event.y();
			if (mouseX < this.getX() || mouseX >= this.getRight() || mouseY < this.getY() || mouseY >= this.getBottom()) {
				return false;
			}
			int index = this.rowIndexAt(mouseY);
			if (index < 0 || index >= this.entries.size()) {
				return false;
			}
			int rowY = this.getY() + (index - this.scroll) * APPLIED_ROW_H;
			int buttonY = rowY + 5;
			if (mouseY < buttonY || mouseY >= buttonY + 18) {
				return false;
			}
			String id = this.entries.get(index).getKey();
			if (mouseX >= this.restoreButtonX() && mouseX < this.restoreButtonX() + 40) {
				this.onRestore.accept(id);
				return true;
			}
			if (mouseX >= this.singleButtonX() && mouseX < this.singleButtonX() + 40) {
				this.onOpenSingle.accept(id);
				return true;
			}
			return false;
		}

		@Override
		public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
			if (!this.active || !this.visible || verticalAmount == 0.0) {
				return false;
			}
			if (mouseX < this.getX() || mouseX >= this.getRight() || mouseY < this.getY() || mouseY >= this.getBottom()) {
				return false;
			}
			if (this.maxScroll() <= 0) {
				return false;
			}
			this.scroll -= (int) Math.signum(verticalAmount) * 2;
			this.clampScroll();
			return true;
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			output.add(NarratedElementType.TITLE, Component.translatable("applied.title"));
		}
	}
}