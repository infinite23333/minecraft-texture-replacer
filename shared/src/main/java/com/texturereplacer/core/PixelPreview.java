package com.texturereplacer.core;

import java.awt.image.BufferedImage;

/** Small nearest-neighbour ARGB thumbnail used by the custom preview widgets. */
public record PixelPreview(int width, int height, int[] pixels) {
	private static final int MAX_SIDE = 64;

	public static PixelPreview invalid() {
		return new PixelPreview(0, 0, new int[0]);
	}

	public boolean valid() {
		return width > 0 && height > 0 && pixels != null && pixels.length == width * height;
	}

	public int pixel(int x, int y) {
		if (x < 0 || y < 0 || x >= width || y >= height) {
			return 0;
		}
		return pixels[y * width + x];
	}

	public static PixelPreview sample(BufferedImage image) {
		if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0) {
			return invalid();
		}
		int srcW = image.getWidth();
		int srcH = image.getHeight();
		float scale = Math.min(1.0f, (float) MAX_SIDE / Math.max(srcW, srcH));
		int dstW = Math.max(1, Math.round(srcW * scale));
		int dstH = Math.max(1, Math.round(srcH * scale));
		int[] data = new int[dstW * dstH];
		for (int y = 0; y < dstH; y++) {
			int sy = Math.min(srcH - 1, (int) ((y + 0.5f) * srcH / dstH));
			for (int x = 0; x < dstW; x++) {
				int sx = Math.min(srcW - 1, (int) ((x + 0.5f) * srcW / dstW));
				data[y * dstW + x] = image.getRGB(sx, sy);
			}
		}
		return new PixelPreview(dstW, dstH, data);
	}
}