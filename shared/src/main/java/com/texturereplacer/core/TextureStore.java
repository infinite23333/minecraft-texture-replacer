package com.texturereplacer.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.imageio.ImageIO;

/**
 * Owns the standalone resource pack {@code resourcepacks/TextureReplacer} and
 * its persistent bookkeeping in {@code config/texturereplacer/state.json}.
 *
 * <p>The pack folder is the source of truth: on load, only PNG files that
 * really exist under {@code assets/<namespace>/textures/} are treated as
 * active overrides.</p>
 */
public final class TextureStore {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

	private final Path gameDir;
	private final Path packDir;
	private final Path assetsDir;
	private final Path blobsDir;
	private final Path configDir;
	private final Path stateFile;
	private final Function<String, String> packMetaBuilder;
	private final Map<String, TextureOverride> overrides = new LinkedHashMap<>();

	public TextureStore(Path gameDir, Function<String, String> packMetaBuilder) {
		this.gameDir = gameDir.toAbsolutePath().normalize();
		this.packMetaBuilder = packMetaBuilder;
		this.packDir = gameDir.resolve("resourcepacks").resolve(ModInfo.PACK_NAME);
		this.assetsDir = this.packDir.resolve("assets");
		this.blobsDir = this.packDir.resolve(".tr_blobs");
		this.configDir = gameDir.resolve("config").resolve(ModInfo.MOD_ID);
		this.stateFile = this.configDir.resolve("state.json");
	}

	public synchronized void load() {
		this.overrides.clear();

		Map<String, TextureOverride> saved = readState();
		if (Files.isDirectory(this.assetsDir)) {
			try (Stream<Path> walk = Files.walk(this.assetsDir)) {
				walk.filter(Files::isRegularFile).forEach(file -> {
					TextureEntry entry = entryFromPackFile(file);
					if (entry == null) {
						return;
					}
					TextureOverride old = saved.get(entry.id());
					TextureOverride override = new TextureOverride();
					override.fileName = file.getFileName().toString();
					override.sourceName = old != null && old.sourceName != null && !old.sourceName.isBlank()
						? old.sourceName : override.fileName;
					override.sha256 = old != null && old.sha256 != null ? old.sha256 : "";
					override.width = old != null && old.width > 0 ? old.width : 0;
					override.height = old != null && old.height > 0 ? old.height : 0;
					if (override.width <= 0 || override.height <= 0) {
						int[] size = probePngSize(file);
						override.width = size[0];
						override.height = size[1];
					}
					override.mode = old != null && old.mode != null && !old.mode.isBlank() ? old.mode : "external";
					override.appliedAt = old != null && old.appliedAt > 0 ? old.appliedAt : fileLastModified(file);
					this.overrides.put(entry.id(), override);
				});
			} catch (IOException | RuntimeException ignored) {
				// Keep whatever was discovered before the error.
			}
		}

		if (!this.overrides.isEmpty()) {
			try {
				writePackMeta(this.overrides.size());
				copyPackIconIfMissing();
			} catch (IOException ignored) {
				// The UI will report write failures on the next apply.
			}
		}
		cleanupBlobs();
		persistState();
	}

	public synchronized int overrideCount() {
		return this.overrides.size();
	}

	public synchronized boolean isOverridden(String id) {
		return this.overrides.containsKey(id);
	}

	public synchronized TextureOverride override(String id) {
		return this.overrides.get(id);
	}

	public synchronized Map<String, TextureOverride> overrides() {
		return Map.copyOf(this.overrides);
	}

	public synchronized List<Map.Entry<String, TextureOverride>> sortedOverrides() {
		List<Map.Entry<String, TextureOverride>> list = new ArrayList<>(this.overrides.entrySet());
		list.sort(Map.Entry.comparingByKey());
		return list;
	}

	public Path packDir() {
		return this.packDir;
	}

	public Path assetsDir() {
		return this.assetsDir;
	}

	public Path blobsDir() {
		return this.blobsDir;
	}

	public Path stateFile() {
		return this.stateFile;
	}

	public Path configDir() {
		return this.configDir;
	}

	public Path gameDir() {
		return this.gameDir;
	}

	public synchronized void applySingle(TextureEntry target, PngSource source) {
		if (target == null) {
			throw new UserError("error.no_target");
		}
		if (source == null) {
			throw new UserError("error.no_source");
		}
		try {
			writeTarget(target, source, "single");
			writePackMeta(this.overrides.size());
			copyPackIconIfMissing();
			cleanupBlobs();
			persistState();
		} catch (IOException e) {
			throw new UserError("error.write_failed", messageOf(e));
		}
	}

	public synchronized void applyBatch(List<TextureEntry> targets, PngSource source) {
		if (source == null) {
			throw new UserError("error.no_source");
		}
		if (targets == null || targets.isEmpty()) {
			throw new UserError("error.no_targets");
		}
		try {
			Set<String> seen = new java.util.LinkedHashSet<>();
			for (TextureEntry target : targets) {
				if (target != null && seen.add(target.id())) {
					writeTarget(target, source, "batch");
				}
			}
			writePackMeta(this.overrides.size());
			copyPackIconIfMissing();
			cleanupBlobs();
			persistState();
		} catch (IOException e) {
			throw new UserError("error.write_failed", messageOf(e));
		}
	}

	public synchronized boolean remove(String id) {
		TextureOverride removed = this.overrides.remove(id);
		if (removed == null) {
			return false;
		}
		TextureEntry entry = TextureEntry.tryParseId(id);
		try {
			if (entry != null) {
				Path target = this.packDir.resolve(entry.packPath());
				Files.deleteIfExists(target);
				pruneEmptyParents(target.getParent());
			}
			writePackMeta(this.overrides.size());
			cleanupBlobs();
			persistState();
		} catch (IOException ignored) {
			// State was already updated; the next load() reconciles from disk.
		}
		return true;
	}

	public synchronized void clearAll() {
		this.overrides.clear();
		try {
			deleteRecursively(this.assetsDir);
			deleteRecursively(this.blobsDir);
			writePackMeta(0);
			persistState();
		} catch (IOException ignored) {
			// Best effort cleanup.
		}
	}

	private void writeTarget(TextureEntry target, PngSource source, String mode) throws IOException {
		byte[] bytes = source.bytes();
		String sha = source.sha256();
		Files.createDirectories(this.blobsDir);
		Path blob = this.blobsDir.resolve(sha + ".png");
		if (!Files.isRegularFile(blob) || Files.size(blob) != bytes.length) {
			writeAtomic(blob, bytes);
		}

		Path targetFile = this.packDir.resolve(target.packPath());
		Files.createDirectories(targetFile.getParent());
		Files.deleteIfExists(targetFile);
		boolean linked = false;
		try {
			Files.createLink(targetFile, blob);
			linked = true;
		} catch (UnsupportedOperationException | IOException | SecurityException ignored) {
			linked = false;
		}
		if (!linked) {
			Path tmp = targetFile.resolveSibling(targetFile.getFileName() + ".tmpcopy");
			try {
				Files.copy(blob, tmp, StandardCopyOption.REPLACE_EXISTING);
				moveReplace(tmp, targetFile);
			} finally {
				Files.deleteIfExists(tmp);
			}
		}

		TextureOverride override = new TextureOverride();
		override.fileName = targetFile.getFileName().toString();
		override.sourceName = source.fileName();
		override.sha256 = sha;
		override.width = source.width();
		override.height = source.height();
		override.mode = mode;
		override.appliedAt = System.currentTimeMillis();
		this.overrides.put(target.id(), override);
	}

	private static void moveReplace(Path from, Path to) throws IOException {
		try {
			Files.move(from, to, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (AtomicMoveNotSupportedException e) {
			Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
		}
	}

	private static void writeAtomic(Path target, byte[] bytes) throws IOException {
		Path parent = target.getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
		try {
			Files.write(tmp, bytes);
			moveReplace(tmp, target);
		} finally {
			Files.deleteIfExists(tmp);
		}
	}

	private void writePackMeta(int count) throws IOException {
		Files.createDirectories(this.packDir);
		String description = "材質替換工坊｜" + count + " 個替換";
		String json = this.packMetaBuilder.apply(description);
		Path meta = this.packDir.resolve("pack.mcmeta");
		writeAtomic(meta, json.getBytes(StandardCharsets.UTF_8));
	}

	private void copyPackIconIfMissing() {
		Path icon = this.packDir.resolve("pack.png");
		if (Files.isRegularFile(icon)) {
			return;
		}
		try (InputStream in = TextureStore.class.getResourceAsStream("/assets/texturereplacer/icon.png")) {
			if (in == null) {
				return;
			}
			Files.createDirectories(this.packDir);
			Files.copy(in, icon);
		} catch (FileAlreadyExistsException ignored) {
			// Another thread created it.
		} catch (IOException | RuntimeException ignored) {
			// Icon is cosmetic only.
		}
	}

	private TextureEntry entryFromPackFile(Path file) {
		try {
			Path rel = this.assetsDir.relativize(file);
			if (rel.getNameCount() < 4) {
				return null;
			}
			String namespace = rel.getName(0).toString();
			if (!rel.getName(1).toString().equals("textures")) {
				return null;
			}
			StringBuilder rest = new StringBuilder();
			for (int i = 2; i < rel.getNameCount(); i++) {
				if (i > 2) {
					rest.append('/');
				}
				rest.append(rel.getName(i));
			}
			return TextureEntry.fromResource(namespace, "textures/" + rest);
		} catch (RuntimeException e) {
			return null;
		}
	}

	private static int[] probePngSize(Path file) {
		try {
			BufferedImage image = ImageIO.read(file.toFile());
			if (image != null) {
				return new int[] {image.getWidth(), image.getHeight()};
			}
		} catch (IOException | RuntimeException ignored) {
			// Unknown dimensions are fine for externally placed files.
		}
		return new int[] {0, 0};
	}

	private static long fileLastModified(Path file) {
		try {
			return Files.getLastModifiedTime(file).toMillis();
		} catch (IOException e) {
			return System.currentTimeMillis();
		}
	}

	private void cleanupBlobs() {
		if (!Files.isDirectory(this.blobsDir)) {
			return;
		}
		Set<String> used = this.overrides.values().stream()
			.map(o -> o.sha256)
			.filter(s -> s != null && !s.isBlank())
			.collect(Collectors.toSet());
		try (Stream<Path> list = Files.list(this.blobsDir)) {
			list.filter(Files::isRegularFile).forEach(file -> {
				String name = file.getFileName().toString();
				if (name.endsWith(".tmp")) {
					tryDelete(file);
					return;
				}
				if (!name.endsWith(".png")) {
					return;
				}
				String sha = name.substring(0, name.length() - ".png".length());
				if (!used.contains(sha)) {
					tryDelete(file);
				}
			});
		} catch (IOException ignored) {
		}
	}

	private static void tryDelete(Path file) {
		try {
			Files.deleteIfExists(file);
		} catch (IOException ignored) {
		}
	}

	private void pruneEmptyParents(Path dir) {
		Path current = dir;
		while (current != null && current.startsWith(this.packDir) && !current.equals(this.packDir)) {
			if (!Files.isDirectory(current)) {
				return;
			}
			try (Stream<Path> list = Files.list(current)) {
				if (list.findAny().isPresent()) {
					return;
				}
			} catch (IOException e) {
				return;
			}
			try {
				Files.deleteIfExists(current);
			} catch (IOException e) {
				return;
			}
			current = current.getParent();
		}
	}

	private static void deleteRecursively(Path dir) throws IOException {
		if (dir == null || !Files.exists(dir)) {
			return;
		}
		try (Stream<Path> walk = Files.walk(dir)) {
			List<Path> paths = walk.sorted(Comparator.reverseOrder()).toList();
			for (Path path : paths) {
				Files.deleteIfExists(path);
			}
		}
	}

	private Map<String, TextureOverride> readState() {
		Map<String, TextureOverride> map = new LinkedHashMap<>();
		if (!Files.isRegularFile(this.stateFile)) {
			return map;
		}
		try {
			String json = Files.readString(this.stateFile, StandardCharsets.UTF_8);
			StateFile state = GSON.fromJson(json, StateFile.class);
			if (state != null && state.overrides != null) {
				for (Map.Entry<String, TextureOverride> entry : state.overrides.entrySet()) {
					if (entry.getKey() != null && entry.getValue() != null) {
						map.put(entry.getKey(), entry.getValue());
					}
				}
			}
		} catch (IOException | RuntimeException ignored) {
		}
		return map;
	}

	private void persistState() {
		try {
			if (this.overrides.isEmpty()) {
				Files.deleteIfExists(this.stateFile);
				return;
			}
			Files.createDirectories(this.configDir);
			StateFile state = new StateFile();
			state.version = 1;
			state.overrides = new LinkedHashMap<>(this.overrides);
			writeAtomic(this.stateFile, GSON.toJson(state).getBytes(StandardCharsets.UTF_8));
		} catch (IOException | RuntimeException ignored) {
		}
	}

	private static String messageOf(Throwable t) {
		String message = t.getMessage();
		return message == null || message.isBlank() ? t.getClass().getSimpleName() : message;
	}

	public static final class TextureOverride {
		public String fileName;
		public String sourceName;
		public String sha256;
		public int width;
		public int height;
		public String mode;
		public long appliedAt;
	}

	private static final class StateFile {
		int version;
		Map<String, TextureOverride> overrides;
	}
}