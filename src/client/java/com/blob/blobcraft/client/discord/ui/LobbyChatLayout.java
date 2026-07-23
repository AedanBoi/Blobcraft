package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.config.BlobcraftConfig;

/**
 * Geometry helpers for the provisional lobby chat overlay.
 */
public final class LobbyChatLayout {
	public static final int DEFAULT_WIDTH = 220;
	public static final int DEFAULT_HEIGHT = 120;
	public static final float MIN_SCALE = 0.5f;
	public static final float MAX_SCALE = 2.5f;

	private LobbyChatLayout() {
	}

	public static int clampWidth(int width) {
		return Math.clamp(width, 140, 480);
	}

	public static int clampHeight(int height) {
		return Math.clamp(height, 70, 320);
	}

	public static float clampScale(float scale) {
		if (Float.isNaN(scale) || scale <= 0f) {
			return 1f;
		}
		return Math.clamp(scale, MIN_SCALE, MAX_SCALE);
	}

	public static float clampOpacity(float opacity) {
		if (Float.isNaN(opacity)) {
			return 0.55f;
		}
		return Math.clamp(opacity, 0.05f, 1f);
	}

	public static int scaledW(float scale, int width) {
		return Math.round(clampWidth(width) * clampScale(scale));
	}

	public static int scaledH(float scale, int height) {
		return Math.round(clampHeight(height) * clampScale(scale));
	}

	public static int pixelX(int screenW, float normX, int boxW) {
		float n = Math.clamp(normX, 0f, 1f);
		int avail = Math.max(0, screenW - boxW);
		return Math.round(avail * n);
	}

	public static int pixelY(int screenH, float normY, int boxH) {
		float n = Math.clamp(normY, 0f, 1f);
		int avail = Math.max(0, screenH - boxH);
		return Math.round(avail * n);
	}

	public static float normX(int screenW, int pixelX, int boxW) {
		int avail = Math.max(1, screenW - boxW);
		return Math.clamp(pixelX / (float) avail, 0f, 1f);
	}

	public static float normY(int screenH, int pixelY, int boxH) {
		int avail = Math.max(1, screenH - boxH);
		return Math.clamp(pixelY / (float) avail, 0f, 1f);
	}

	public static void applyDefaults(BlobcraftConfig config) {
		if (Float.isNaN(config.lobbyChatX)) {
			config.lobbyChatX = 0.5f;
		}
		if (Float.isNaN(config.lobbyChatY)) {
			config.lobbyChatY = 0.78f;
		}
		config.lobbyChatScale = clampScale(config.lobbyChatScale);
		config.lobbyChatWidth = clampWidth(config.lobbyChatWidth);
		config.lobbyChatHeight = clampHeight(config.lobbyChatHeight);
		config.lobbyChatOpenOpacity = clampOpacity(config.lobbyChatOpenOpacity);
		config.lobbyChatClosedOpacity = clampOpacity(config.lobbyChatClosedOpacity);
	}
}
