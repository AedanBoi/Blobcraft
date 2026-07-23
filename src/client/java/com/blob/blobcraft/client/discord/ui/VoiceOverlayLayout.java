package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.config.BlobcraftConfig;

/**
 * Geometry and clamps for the voice-call participant overlay.
 */
public final class VoiceOverlayLayout {
	public static final int AVATAR_SIZE = 16;
	public static final int ROW_HEIGHT = 20;
	public static final int PAD = 4;
	public static final int STATUS_GAP = 4;
	public static final int CONTROL_SIZE = 12;
	public static final int CONTROL_GAP = 4;
	public static final int MIN_MAX_HEIGHT = 48;
	public static final int MAX_MAX_HEIGHT = 400;
	public static final int DEFAULT_MAX_HEIGHT = 140;
	public static final float MIN_SCALE = 0.5f;
	public static final float MAX_SCALE = 2.5f;
	/** Logical content width used for positioning (names expand visually beyond this). */
	public static final int LAYOUT_WIDTH = 160;
	public static final int RESIZE_EDGE = 4;
	public static final int CORNER_GRAB = 6;

	public enum Align {
		LEFT("left"),
		CENTER("center"),
		RIGHT("right");

		private final String id;

		Align(String id) {
			this.id = id;
		}

		public String id() {
			return id;
		}

		public static Align parse(String value) {
			if (value == null) {
				return LEFT;
			}
			return switch (value.toLowerCase()) {
				case "center" -> CENTER;
				case "right" -> RIGHT;
				default -> LEFT;
			};
		}
	}

	private VoiceOverlayLayout() {
	}

	public static float configuredScale() {
		return clampScale(BlobcraftConfig.get().voiceOverlayScale);
	}

	public static float clampScale(float scale) {
		if (Float.isNaN(scale) || Float.isInfinite(scale)) {
			return 1f;
		}
		return Math.clamp(scale, MIN_SCALE, MAX_SCALE);
	}

	public static int configuredMaxHeight() {
		return clampMaxHeight(BlobcraftConfig.get().voiceOverlayMaxHeight);
	}

	public static int clampMaxHeight(int height) {
		return Math.clamp(height, MIN_MAX_HEIGHT, MAX_MAX_HEIGHT);
	}

	public static Align configuredAlign() {
		return Align.parse(BlobcraftConfig.get().voiceOverlayAlign);
	}

	public static int scaledLayoutWidth(float scale) {
		return Math.round(LAYOUT_WIDTH * scale);
	}

	public static int scaledMaxHeight(float scale, int logicalMaxHeight) {
		return Math.round(clampMaxHeight(logicalMaxHeight) * scale);
	}

	public static int pixelX(int screenWidth, float normalizedX, int width) {
		int avail = Math.max(0, screenWidth - width);
		return Math.round(MessagePopupLayout.clamp01(normalizedX) * avail);
	}

	public static int pixelY(int screenHeight, float normalizedY, int height) {
		int avail = Math.max(0, screenHeight - height);
		return Math.round(MessagePopupLayout.clamp01(normalizedY) * avail);
	}

	public static float normalizeX(int screenWidth, int pixelX, int width) {
		int avail = Math.max(1, screenWidth - width);
		return MessagePopupLayout.clamp01(pixelX / (float) avail);
	}

	public static float normalizeY(int screenHeight, int pixelY, int height) {
		int avail = Math.max(1, screenHeight - height);
		return MessagePopupLayout.clamp01(pixelY / (float) avail);
	}

	public static int clampX(int screenWidth, int x, int width) {
		return Math.clamp(x, 0, Math.max(0, screenWidth - width));
	}

	public static int clampY(int screenHeight, int y, int height) {
		return Math.clamp(y, 0, Math.max(0, screenHeight - height));
	}

	/** How many participant rows fit in the logical max height (excluding controls). */
	public static int visibleRowCapacity(int logicalMaxHeight) {
		int content = Math.max(ROW_HEIGHT, clampMaxHeight(logicalMaxHeight) - PAD * 2 - CONTROL_SIZE - 4);
		return Math.max(1, content / ROW_HEIGHT);
	}
}
