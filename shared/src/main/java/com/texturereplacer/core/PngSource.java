package com.texturereplacer.core;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import javax.imageio.ImageIO;

/** An immutable, validated PNG selected by the player. */
public final class PngSource {
	private static final byte[] PNG_SIGNATURE = {
		(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
	};

	private final Path path;
	private final String fileName;
	private final byte[] bytes;
	private final String sha256;
	private final int width;
	private final int height;
	private final PixelPreview preview;

	private PngSource(Path path, String fileName, byte[] bytes, String sha256, int width, int height,
		PixelPreview preview) {
		this.path = path;
		this.fileName = fileName;
		this.bytes = bytes;
		this.sha256 = sha256;
		this.width = width;
		this.height = height;
		this.preview = preview;
	}

	public static PngSource load(Path file) {
		if (file == null) {
			throw new UserError("error.not_png", "null");
		}
		String fileName = file.getFileName() == null ? file.toString() : file.getFileName().toString();
		if (!fileName.toLowerCase(Locale.ROOT).endsWith(".png")) {
			throw new UserError("error.not_png", fileName);
		}
		byte[] bytes;
		try {
			bytes = Files.readAllBytes(file);
		} catch (IOException | SecurityException e) {
			throw new UserError("error.read_failed", fileName);
		}
		if (!hasPngSignature(bytes)) {
			throw new UserError("error.not_png", fileName);
		}
		BufferedImage image;
		try {
			image = ImageIO.read(new ByteArrayInputStream(bytes));
		} catch (IOException | RuntimeException e) {
			throw new UserError("error.not_png", fileName);
		}
		if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0) {
			throw new UserError("error.not_png", fileName);
		}
		return new PngSource(file.toAbsolutePath().normalize(), fileName, bytes, sha256(bytes),
			image.getWidth(), image.getHeight(), PixelPreview.sample(image));
	}

	private static boolean hasPngSignature(byte[] bytes) {
		if (bytes == null || bytes.length < PNG_SIGNATURE.length) {
			return false;
		}
		for (int i = 0; i < PNG_SIGNATURE.length; i++) {
			if (bytes[i] != PNG_SIGNATURE[i]) {
				return false;
			}
		}
		return true;
	}

	private static String sha256(byte[] bytes) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			return HexFormat.of().formatHex(digest.digest(bytes));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 unavailable", e);
		}
	}

	public Path path() {
		return path;
	}

	public String fileName() {
		return fileName;
	}

	public byte[] bytes() {
		return bytes;
	}

	public String sha256() {
		return sha256;
	}

	public int width() {
		return width;
	}

	public int height() {
		return height;
	}

	public PixelPreview preview() {
		return preview;
	}
}