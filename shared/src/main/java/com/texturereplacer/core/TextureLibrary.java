package com.texturereplacer.core;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Absolute-path PNG library stored directly inside the game directory.
 * The directory name is fixed ({@value #FOLDER_NAME}); the game directory is
 * supplied by Fabric Loader and normalized to an absolute path, so custom
 * game directories work without relative path lookups.
 */
public final class TextureLibrary {
	public static final String FOLDER_NAME = "texture-replacer-library";

	private final Path directory;

	public TextureLibrary(Path gameDir) {
		if (gameDir == null) {
			throw new IllegalArgumentException("gameDir is null");
		}
		this.directory = gameDir.toAbsolutePath().normalize().resolve(FOLDER_NAME).normalize();
	}

	public Path directory() {
		return this.directory;
	}

	public boolean ensureExists() {
		try {
			Files.createDirectories(this.directory);
			return true;
		} catch (IOException | SecurityException e) {
			return false;
		}
	}

	public List<Path> listPngs() {
		this.ensureExists();
		List<Path> out = new ArrayList<>();
		if (!Files.isDirectory(this.directory)) {
			return List.of();
		}
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(this.directory)) {
			for (Path path : stream) {
				String name = path.getFileName() == null ? "" : path.getFileName().toString();
				if (Files.isRegularFile(path) && name.toLowerCase(Locale.ROOT).endsWith(".png")) {
					out.add(path.toAbsolutePath().normalize());
				}
			}
		} catch (IOException | SecurityException e) {
			return List.of();
		}
		out.sort(Comparator.comparing(path -> path.getFileName().toString().toLowerCase(Locale.ROOT)));
		return List.copyOf(out);
	}

	/**
	 * Copies selected PNG files from any folder into the library. Files with
	 * the same name and content reuse the existing library file; different
	 * content with the same name is stored with a numeric suffix.
	 */
	public ImportResult importFiles(List<Path> sources) {
		ImportResult result = new ImportResult();
		if (sources == null || sources.isEmpty()) {
			return result;
		}
		if (!this.ensureExists()) {
			result.failed = sources.size();
			result.firstError = "cannot create library folder";
			return result;
		}
		for (Path source : sources) {
			if (source == null) {
				continue;
			}
			try {
				Path src = source.toAbsolutePath().normalize();
				String name = src.getFileName() == null ? "" : src.getFileName().toString();
				if (!Files.isRegularFile(src) || !name.toLowerCase(Locale.ROOT).endsWith(".png")) {
					result.failed++;
					if (result.firstError == null) {
						result.firstError = "not a PNG file: " + name;
					}
					continue;
				}
				// Validate before importing.
				PngSource.load(src);
				Path dest = this.chooseDestination(name, src);
				if (!dest.equals(src) && !Files.exists(dest)) {
					Path tmp = this.directory.resolve(name + ".import.tmp");
					try {
						Files.copy(src, tmp, StandardCopyOption.REPLACE_EXISTING);
						try {
							Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
						} catch (AtomicMoveNotSupportedException e) {
							Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING);
						}
						result.copied++;
					} finally {
						Files.deleteIfExists(tmp);
					}
				}
				result.imported.add(dest);
			} catch (IOException | RuntimeException e) {
				result.failed++;
				if (result.firstError == null) {
					result.firstError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
				}
			}
		}
		return result;
	}

	private Path chooseDestination(String name, Path source) throws IOException {
		Path direct = this.directory.resolve(name).normalize();
		if (!direct.getParent().equals(this.directory)) {
			throw new IOException("invalid file name: " + name);
		}
		if (Files.isRegularFile(direct)) {
			Path existing = direct.toAbsolutePath().normalize();
			if (existing.equals(source) || sameBytes(existing, source)) {
				return existing;
			}
		}
		if (!Files.exists(direct)) {
			return direct;
		}
		int dot = name.lastIndexOf('.');
		String stem = dot > 0 ? name.substring(0, dot) : name;
		String extension = dot > 0 ? name.substring(dot) : "";
		for (int i = 2; i < 10_000; i++) {
			Path candidate = this.directory.resolve(stem + "_" + i + extension).normalize();
			if (!candidate.getParent().equals(this.directory)) {
				throw new IOException("invalid file name: " + name);
			}
			if (!Files.exists(candidate)) {
				return candidate;
			}
			if (sameBytes(candidate, source)) {
				return candidate.toAbsolutePath().normalize();
			}
		}
		throw new IOException("too many duplicate files: " + name);
	}

	private static boolean sameBytes(Path a, Path b) {
		try {
			return Files.size(a) == Files.size(b) && Files.mismatch(a, b) == -1L;
		} catch (IOException | RuntimeException e) {
			return false;
		}
	}

	public static final class ImportResult {
		public final List<Path> imported = new ArrayList<>();
		public int copied;
		public int failed;
		public String firstError;
	}
}