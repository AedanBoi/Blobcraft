package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.config.BlobcraftConfig;
import com.blob.blobcraft.client.discord.ChatMessage;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Shared geometry and drawing helpers for the message popup box
 * (placement screen + in-game overlay).
 */
public final class MessagePopupLayout {
	/** Default / reset popup width in GUI pixels. */
	public static final int DEFAULT_BOX_WIDTH = 160;
	/** Alias retained for existing call sites; prefer {@link #configuredBoxWidth()}. */
	public static final int BOX_WIDTH = DEFAULT_BOX_WIDTH;
	/** Single-message box height used by placement / config preview defaults. */
	public static final int DEFAULT_BOX_HEIGHT = 44;
	public static final int BOX_HEIGHT = DEFAULT_BOX_HEIGHT;
	public static final int MIN_BOX_WIDTH = 120;
	public static final int MAX_BOX_WIDTH = 480;
	public static final float MIN_BOX_SCALE = 0.5f;
	public static final float MAX_BOX_SCALE = 2.5f;
	public static final int AVATAR_SIZE = 28;
	public static final int PADDING = 6;
	public static final int TIMER_BAR_HEIGHT = 3;
	public static final int ENTRY_HANDLE_LONG = 28;
	public static final int ENTRY_HANDLE_SHORT = 12;
	/** Keeps single-message {@link #boxHeight(int, boolean)} equal to {@link #BOX_HEIGHT}. */
	public static final int HEADER_HEIGHT = 14;
	public static final int MESSAGE_ROW_HEIGHT = 12;
	public static final int AUTHOR_ROW_HEIGHT = 12;
	public static final int AUTHOR_AVATAR_SIZE = 10;
	public static final int OVERFLOW_ROW_HEIGHT = 12;
	public static final int CONTENT_GAP = 2;
	/** Height of the inline reply input strip below the popup. */
	public static final int REPLY_INPUT_HEIGHT = 18;
	/** Edge hit-slop for resize handles. */
	public static final int RESIZE_EDGE = 4;
	/** Fixed duration for append / expand / row transitions. */
	public static final long APPEND_ANIM_MILLIS = 750L;
	/** Fraction of the message region occupied by each soft-edge fade band. */
	public static final float EDGE_BAND_FRACTION = 0.18f;
	/** Distance at which a snap guide is acquired (GUI pixels). */
	public static final float SNAP_ACQUIRE_PX = 8f;
	/** Distance at which an active snap guide is released (GUI pixels). */
	public static final float SNAP_RELEASE_PX = 14f;

	private static final int PLACEHOLDER_FILL = 0xFF334455;

	private MessagePopupLayout() {
	}

	/** Configured ordinary-popup width, clamped to practical bounds. */
	public static int configuredBoxWidth() {
		return clampBoxWidth(BlobcraftConfig.get().messagePopupWidth);
	}

	public static int clampBoxWidth(int width) {
		int value = width <= 0 ? DEFAULT_BOX_WIDTH : width;
		return Math.clamp(value, MIN_BOX_WIDTH, MAX_BOX_WIDTH);
	}

	/** Uniform popup scale factor (corner-drag in the position screen). */
	public static float configuredScale() {
		return clampBoxScale(BlobcraftConfig.get().messagePopupScale);
	}

	public static float clampBoxScale(float scale) {
		if (Float.isNaN(scale) || scale <= 0f) {
			return 1f;
		}
		return Math.clamp(scale, MIN_BOX_SCALE, MAX_BOX_SCALE);
	}

	public static int pixelX(int screenWidth, float normalizedX) {
		return pixelX(screenWidth, normalizedX, configuredBoxWidth());
	}

	public static int pixelX(int screenWidth, float normalizedX, int boxWidth) {
		int maxX = Math.max(0, screenWidth - boxWidth);
		return Math.round(clamp01(normalizedX) * maxX);
	}

	public static int pixelY(int screenHeight, float normalizedY) {
		return pixelY(screenHeight, normalizedY, BOX_HEIGHT);
	}

	public static int pixelY(int screenHeight, float normalizedY, int boxHeight) {
		int maxY = Math.max(0, screenHeight - boxHeight);
		return Math.round(clamp01(normalizedY) * maxY);
	}

	public static float normalizeX(int screenWidth, int pixelX) {
		return normalizeX(screenWidth, pixelX, configuredBoxWidth());
	}

	public static float normalizeX(int screenWidth, int pixelX, int boxWidth) {
		int maxX = Math.max(0, screenWidth - boxWidth);
		return maxX == 0 ? 0f : clamp01((float) pixelX / maxX);
	}

	public static float normalizeY(int screenHeight, int pixelY) {
		return normalizeY(screenHeight, pixelY, BOX_HEIGHT);
	}

	public static float normalizeY(int screenHeight, int pixelY, int boxHeight) {
		int maxY = Math.max(0, screenHeight - boxHeight);
		return maxY == 0 ? 0f : clamp01((float) pixelY / maxY);
	}

	public static int clampX(int screenWidth, int x) {
		return clampX(screenWidth, x, configuredBoxWidth());
	}

	public static int clampX(int screenWidth, int x, int boxWidth) {
		return Math.clamp(x, 0, Math.max(0, screenWidth - boxWidth));
	}

	public static int clampY(int screenHeight, int y) {
		return clampY(screenHeight, y, BOX_HEIGHT);
	}

	public static int clampY(int screenHeight, int y, int boxHeight) {
		return Math.clamp(y, 0, Math.max(0, screenHeight - boxHeight));
	}

	public static int configPixelX(int screenWidth) {
		// Anchor with the scaled on-screen width so edge-flush positions hold at any scale.
		return pixelX(screenWidth, BlobcraftConfig.get().messagePopupX,
				Math.round(configuredBoxWidth() * configuredScale()));
	}

	public static int configPixelY(int screenHeight) {
		return pixelY(screenHeight, BlobcraftConfig.get().messagePopupY,
				Math.round(BOX_HEIGHT * configuredScale()));
	}

	/**
	 * Configured top-left Y for a popup of {@code boxHeight}, preserving the same
	 * center as the single-message placement box, then clamping on-screen.
	 */
	public static int configPixelYForHeight(int screenHeight, int boxHeight) {
		float centerY = configPixelY(screenHeight) + BOX_HEIGHT * configuredScale() * 0.5f;
		int top = Math.round(centerY - boxHeight * 0.5f);
		return clampY(screenHeight, top, boxHeight);
	}

	/**
	 * Top-left Y that keeps {@code boxHeight} centered on {@code centerY}, clamped on-screen.
	 */
	public static int topFromCenterY(int screenHeight, float centerY, int boxHeight) {
		int top = Math.round(centerY - boxHeight * 0.5f);
		return clampY(screenHeight, top, boxHeight);
	}

	/**
	 * Total popup height for a header + optional overflow row + {@code visibleMessages} message rows.
	 */
	public static int boxHeight(int visibleMessages, boolean showOverflow) {
		return boxHeight(visibleMessages, 0, showOverflow);
	}

	/**
	 * Total popup height including author-header rows interleaved with message rows.
	 */
	public static int boxHeight(int visibleMessages, int authorHeaders, boolean showOverflow) {
		int rows = Math.max(0, visibleMessages);
		int headers = Math.max(0, authorHeaders);
		int height = PADDING + HEADER_HEIGHT + CONTENT_GAP;
		if (showOverflow) {
			height += OVERFLOW_ROW_HEIGHT;
		}
		height += headers * AUTHOR_ROW_HEIGHT;
		height += rows * MESSAGE_ROW_HEIGHT;
		height += PADDING + TIMER_BAR_HEIGHT + 1;
		return height;
	}

	/** Horizontal space available for message text inside the configured popup box. */
	public static int messageWrapWidth() {
		return messageWrapWidth(configuredBoxWidth());
	}

	public static int messageWrapWidth(int boxWidth) {
		return Math.max(8, boxWidth - PADDING * 2 - AVATAR_SIZE - 4);
	}

	/**
	 * Non-message chrome for a pop-out panel: padding, header, gap, optional bottom padding.
	 * Message region and overflow sit between header and bottom padding.
	 */
	public static int popOutChromeHeight(boolean includeBottomPad) {
		int height = PADDING + HEADER_HEIGHT + CONTENT_GAP;
		if (includeBottomPad) {
			height += PADDING;
		}
		return height;
	}

	/**
	 * Fits as many newest messages as possible into {@code maxContentHeight}, honouring
	 * {@code preferredLimit} when it is finite. Returns visible/hidden counts and the
	 * pixel height of the fitted message block (including overflow row when needed).
	 */
	public static FitResult fitMessages(
			Font font,
			List<ChatMessage> messages,
			int boxWidth,
			int maxContentHeight,
			int preferredLimit
	) {
		int total = messages == null ? 0 : messages.size();
		if (total == 0) {
			return new FitResult(0, 0, 0);
		}
		int wrapWidth = messageWrapWidth(boxWidth);
		int budget = Math.max(MESSAGE_ROW_HEIGHT, maxContentHeight);
		int hardCap = preferredLimit == Integer.MAX_VALUE
				? total
				: Math.min(total, Math.max(1, preferredLimit));

		int bestVisible = 0;
		int bestHeight = 0;
		for (int visible = 1; visible <= hardCap; visible++) {
			int start = total - visible;
			int headers = countAuthorHeaders(messages, start, total);
			int lines = 0;
			for (int i = start; i < total; i++) {
				lines += wrapMessage(font, messages.get(i).content(), wrapWidth).size();
			}
			boolean overflow = visible < total;
			int height = 0;
			if (overflow) {
				height += OVERFLOW_ROW_HEIGHT;
			}
			height += headers * AUTHOR_ROW_HEIGHT;
			height += lines * MESSAGE_ROW_HEIGHT;
			if (height > budget) {
				break;
			}
			bestVisible = visible;
			bestHeight = height;
		}

		if (bestVisible == 0) {
			// Even one message is too tall — still show newest message truncated by scissor.
			int start = total - 1;
			int headers = countAuthorHeaders(messages, start, total);
			int lines = wrapMessage(font, messages.get(start).content(), wrapWidth).size();
			boolean overflow = total > 1;
			bestVisible = 1;
			bestHeight = Math.min(
					budget,
					(overflow ? OVERFLOW_ROW_HEIGHT : 0)
							+ headers * AUTHOR_ROW_HEIGHT
							+ Math.max(MESSAGE_ROW_HEIGHT, lines * MESSAGE_ROW_HEIGHT)
			);
		}
		return new FitResult(bestVisible, Math.max(0, total - bestVisible), bestHeight);
	}

	public static int countAuthorHeaders(List<ChatMessage> messages, int startIndex, int endIndex) {
		int count = 0;
		long previousAuthor = Long.MIN_VALUE;
		for (int i = startIndex; i < endIndex; i++) {
			ChatMessage entry = messages.get(i);
			if (entry.authorId() != previousAuthor) {
				count++;
				previousAuthor = entry.authorId();
			}
		}
		return count;
	}

	/**
	 * Word-wraps a message to {@code maxWidth}. Breaks at spaces; a single word wider
	 * than the line is split with a trailing "-" to show it continues.
	 */
	public static List<String> wrapMessage(Font font, String text, int maxWidth) {
		List<String> lines = new ArrayList<>();
		if (text == null || text.isEmpty() || maxWidth <= 8) {
			lines.add(text == null ? "" : text);
			return lines;
		}
		int hyphenWidth = font.width("-");
		StringBuilder line = new StringBuilder();
		for (String word : text.split(" ", -1)) {
			String candidate = line.isEmpty() ? word : line + " " + word;
			if (font.width(candidate) <= maxWidth) {
				line = new StringBuilder(candidate);
				continue;
			}
			if (!line.isEmpty()) {
				lines.add(line.toString());
				line = new StringBuilder();
			}
			String remaining = word;
			while (font.width(remaining) > maxWidth) {
				String chunk = font.plainSubstrByWidth(remaining, Math.max(1, maxWidth - hyphenWidth));
				if (chunk.isEmpty()) {
					chunk = remaining.substring(0, 1);
				}
				lines.add(chunk + "-");
				remaining = remaining.substring(chunk.length());
			}
			line = new StringBuilder(remaining);
		}
		lines.add(line.toString());
		return lines;
	}

	public static int parseRgb(String hex) {
		String cleaned = sanitizeHex(hex);
		if (cleaned.length() != 6) {
			return 0x22AADD;
		}
		try {
			return Integer.parseInt(cleaned, 16) & 0xFFFFFF;
		} catch (NumberFormatException ignored) {
			return 0x22AADD;
		}
	}

	public static String sanitizeHex(String hex) {
		if (hex == null) {
			return "";
		}
		String cleaned = hex.trim();
		if (cleaned.startsWith("#")) {
			cleaned = cleaned.substring(1);
		}
		cleaned = cleaned.toUpperCase();
		StringBuilder out = new StringBuilder(6);
		for (int i = 0; i < cleaned.length() && out.length() < 6; i++) {
			char c = cleaned.charAt(i);
			if ((c >= '0' && c <= '9') || (c >= 'A' && c <= 'F')) {
				out.append(c);
			}
		}
		return out.toString();
	}

	public static boolean isValidHex(String hex) {
		return sanitizeHex(hex).length() == 6;
	}

	public static String formatHex(int rgb) {
		return String.format("%06X", rgb & 0xFFFFFF);
	}

	public static int withAlpha(int rgb, float alpha) {
		int a = Math.clamp(Math.round(clamp01(alpha) * 255f), 0, 255);
		return (a << 24) | (rgb & 0xFFFFFF);
	}

	public static int lighten(int rgb, float amount) {
		int r = (rgb >> 16) & 0xFF;
		int g = (rgb >> 8) & 0xFF;
		int b = rgb & 0xFF;
		float t = clamp01(amount);
		r = Math.round(r + (255 - r) * t);
		g = Math.round(g + (255 - g) * t);
		b = Math.round(b + (255 - b) * t);
		return (r << 16) | (g << 8) | b;
	}

	public static void drawHolographicBox(GuiGraphicsExtractor graphics, int x, int y, boolean highlight) {
		drawHolographicBox(graphics, x, y, BOX_WIDTH, BOX_HEIGHT, highlight);
	}

	public static void drawHolographicBox(
			GuiGraphicsExtractor graphics,
			int x,
			int y,
			int width,
			int height,
			boolean highlight
	) {
		drawHolographicBox(graphics, x, y, width, height, highlight, 1f);
	}

	public static void drawHolographicBox(
			GuiGraphicsExtractor graphics,
			int x,
			int y,
			int width,
			int height,
			boolean highlight,
			float alphaMultiplier
	) {
		drawHolographicBox(graphics, x, y, width, height, highlight, alphaMultiplier,
				parseRgb(BlobcraftConfig.get().messagePopupColor));
	}

	/** Variant with an explicit base RGB (per-conversation color overrides). */
	public static void drawHolographicBox(
			GuiGraphicsExtractor graphics,
			int x,
			int y,
			int width,
			int height,
			boolean highlight,
			float alphaMultiplier,
			int rgb
	) {
		BlobcraftConfig config = BlobcraftConfig.get();
		float opacity = clamp01(config.messagePopupOpacity) * clamp01(alphaMultiplier);
		if (highlight) {
			rgb = lighten(rgb, 0.25f);
			opacity = Math.min(clamp01(alphaMultiplier), opacity + 0.25f * clamp01(alphaMultiplier));
		}
		int fill = withAlpha(rgb, opacity);
		int border = withAlpha(
				lighten(rgb, highlight ? 0.55f : 0.4f),
				Math.min(clamp01(alphaMultiplier), opacity + 0.35f * clamp01(alphaMultiplier))
		);
		graphics.fill(x, y, x + width, y + height, fill);
		graphics.fill(x, y, x + width, y + 1, border);
		graphics.fill(x, y + height - 1, x + width, y + height, border);
		graphics.fill(x, y, x + 1, y + height, border);
		graphics.fill(x + width - 1, y, x + width, y + height, border);
	}

	public static void drawPlaceholderAvatar(GuiGraphicsExtractor graphics, int x, int y, long userId, String name) {
		drawPlaceholderAvatar(graphics, x, y, userId, name, 1f);
	}

	public static void drawPlaceholderAvatar(
			GuiGraphicsExtractor graphics,
			int x,
			int y,
			long userId,
			String name,
			float alphaMultiplier
	) {
		int color = PLACEHOLDER_FILL ^ (int) (userId * 0x9E3779B9L);
		color = withAlpha(color & 0x00FFFFFF, alphaMultiplier);
		graphics.fill(x, y, x + AVATAR_SIZE, y + AVATAR_SIZE, color);
		String initial = "?";
		if (name != null && !name.isBlank()) {
			initial = name.substring(0, 1).toUpperCase();
		}
		int textX = x + (AVATAR_SIZE - 6) / 2;
		int textY = y + (AVATAR_SIZE - 8) / 2;
		graphics.text(
				net.minecraft.client.Minecraft.getInstance().font,
				initial,
				textX,
				textY,
				withAlpha(0xFFFFFF, alphaMultiplier),
				true
		);
	}

	public static Edge parseEdge(String edge) {
		if (edge == null) {
			return Edge.RIGHT;
		}
		return switch (edge.toLowerCase()) {
			case "left" -> Edge.LEFT;
			case "top" -> Edge.TOP;
			case "bottom" -> Edge.BOTTOM;
			default -> Edge.RIGHT;
		};
	}

	public static MessageAppearance parseMessageAppearance(String value) {
		if (value == null) {
			return MessageAppearance.FADE;
		}
		return switch (value.toLowerCase()) {
			case "appear" -> MessageAppearance.APPEAR;
			case "slide_bottom", "slide", "slide_from_bottom" -> MessageAppearance.SLIDE_BOTTOM;
			default -> MessageAppearance.FADE;
		};
	}

	public static DismissalStyle parseDismissalStyle(String value) {
		if (value == null) {
			return DismissalStyle.DISAPPEAR;
		}
		return switch (value.toLowerCase()) {
			case "fade", "fade_out" -> DismissalStyle.FADE;
			case "slide", "slide_out" -> DismissalStyle.SLIDE;
			default -> DismissalStyle.DISAPPEAR;
		};
	}

	public static int clampVisibleMessageLimit(int limit) {
		return Math.clamp(limit, 1, 10);
	}

	public static String overflowLabel(int hiddenCount) {
		if (hiddenCount <= 0) {
			return "";
		}
		if (hiddenCount == 1) {
			return "+ 1 more message…";
		}
		return "+ " + hiddenCount + " more messages…";
	}

	public static int[] entryHandleBounds(int screenWidth, int screenHeight, Edge edge, float fraction) {
		float f = clamp01(fraction);
		return switch (edge) {
			case LEFT -> {
				int y = Math.round((screenHeight - ENTRY_HANDLE_LONG) * f);
				yield new int[]{0, y, ENTRY_HANDLE_SHORT, ENTRY_HANDLE_LONG};
			}
			case RIGHT -> {
				int y = Math.round((screenHeight - ENTRY_HANDLE_LONG) * f);
				yield new int[]{screenWidth - ENTRY_HANDLE_SHORT, y, ENTRY_HANDLE_SHORT, ENTRY_HANDLE_LONG};
			}
			case TOP -> {
				int x = Math.round((screenWidth - ENTRY_HANDLE_LONG) * f);
				yield new int[]{x, 0, ENTRY_HANDLE_LONG, ENTRY_HANDLE_SHORT};
			}
			case BOTTOM -> {
				int x = Math.round((screenWidth - ENTRY_HANDLE_LONG) * f);
				yield new int[]{x, screenHeight - ENTRY_HANDLE_SHORT, ENTRY_HANDLE_LONG, ENTRY_HANDLE_SHORT};
			}
		};
	}

	/**
	 * Projects a mouse position onto the nearest screen edge and returns edge + fraction along it.
	 */
	public static EdgePlacement projectToNearestEdge(int screenWidth, int screenHeight, double mouseX, double mouseY) {
		double clampedX = Math.clamp(mouseX, 0, screenWidth);
		double clampedY = Math.clamp(mouseY, 0, screenHeight);
		double distLeft = clampedX;
		double distRight = screenWidth - clampedX;
		double distTop = clampedY;
		double distBottom = screenHeight - clampedY;
		double min = Math.min(Math.min(distLeft, distRight), Math.min(distTop, distBottom));
		if (min == distLeft) {
			return new EdgePlacement(Edge.LEFT, clamp01((float) (clampedY / Math.max(1, screenHeight))));
		}
		if (min == distRight) {
			return new EdgePlacement(Edge.RIGHT, clamp01((float) (clampedY / Math.max(1, screenHeight))));
		}
		if (min == distTop) {
			return new EdgePlacement(Edge.TOP, clamp01((float) (clampedX / Math.max(1, screenWidth))));
		}
		return new EdgePlacement(Edge.BOTTOM, clamp01((float) (clampedX / Math.max(1, screenWidth))));
	}

	/**
	 * Off-screen start position for the popup box, just beyond the entry edge.
	 * The box is centered on the entry fraction along that edge.
	 */
	public static int[] slideStartPosition(int screenWidth, int screenHeight, Edge edge, float fraction) {
		return slideStartPosition(screenWidth, screenHeight, edge, fraction, BOX_HEIGHT);
	}

	public static int[] slideStartPosition(
			int screenWidth,
			int screenHeight,
			Edge edge,
			float fraction,
			int boxHeight
	) {
		return slideStartPosition(screenWidth, screenHeight, edge, fraction, boxHeight, configuredBoxWidth());
	}

	public static int[] slideStartPosition(
			int screenWidth,
			int screenHeight,
			Edge edge,
			float fraction,
			int boxHeight,
			int boxWidth
	) {
		float f = clamp01(fraction);
		int maxY = Math.max(0, screenHeight - boxHeight);
		int maxX = Math.max(0, screenWidth - boxWidth);
		return switch (edge) {
			case LEFT -> new int[]{
					-boxWidth,
					Math.clamp(Math.round(maxY * f), 0, maxY)
			};
			case RIGHT -> new int[]{
					screenWidth,
					Math.clamp(Math.round(maxY * f), 0, maxY)
			};
			case TOP -> new int[]{
					Math.clamp(Math.round(maxX * f), 0, maxX),
					-boxHeight
			};
			case BOTTOM -> new int[]{
					Math.clamp(Math.round(maxX * f), 0, maxX),
					screenHeight
			};
		};
	}

	public static float clamp01(float value) {
		return Math.clamp(value, 0f, 1f);
	}

	/**
	 * Alpha for a message row based purely on its current position within
	 * {@code [regionTop, regionBottom]}. The fade bands are centered on the region
	 * boundaries, so any row resting fully inside the region renders at 100% opacity;
	 * only rows actually crossing an edge dissolve. Independent of timers; opacity only.
	 */
	public static float edgeMaskAlpha(float rowTop, float rowHeight, float regionTop, float regionBottom) {
		float regionHeight = regionBottom - regionTop;
		if (regionHeight <= 0f || rowHeight <= 0f) {
			return 0f;
		}
		float band = Math.clamp(regionHeight * EDGE_BAND_FRACTION, 4f, (float) MESSAGE_ROW_HEIGHT);
		float half = band * 0.5f;
		float center = rowTop + rowHeight * 0.5f;
		float topAlpha = clamp01((center - (regionTop - half)) / band);
		float bottomAlpha = clamp01(((regionBottom + half) - center) / band);
		return smoothstep(Math.min(topAlpha, bottomAlpha));
	}

	/** Hermite smoothstep for a softer edge-band ramp. */
	public static float smoothstep(float t) {
		float x = clamp01(t);
		return x * x * (3f - 2f * x);
	}

	public static float boxCenterX(int boxX) {
		return boxCenterX(boxX, configuredBoxWidth());
	}

	public static float boxCenterX(int boxX, int boxWidth) {
		return boxX + boxWidth * 0.5f;
	}

	public static float boxCenterY(int boxY) {
		return boxCenterY(boxY, BOX_HEIGHT);
	}

	public static float boxCenterY(int boxY, int boxHeight) {
		return boxY + boxHeight * 0.5f;
	}

	public static float handleCenterX(int screenWidth, int screenHeight, Edge edge, float fraction) {
		int[] bounds = entryHandleBounds(screenWidth, screenHeight, edge, fraction);
		return bounds[0] + bounds[2] * 0.5f;
	}

	public static float handleCenterY(int screenWidth, int screenHeight, Edge edge, float fraction) {
		int[] bounds = entryHandleBounds(screenWidth, screenHeight, edge, fraction);
		return bounds[1] + bounds[3] * 0.5f;
	}

	/**
	 * Converts a desired handle-center coordinate on the free axis of {@code edge} into an entry fraction.
	 */
	public static float fractionFromHandleCenter(int screenWidth, int screenHeight, Edge edge, float center) {
		return switch (edge) {
			case LEFT, RIGHT -> {
				float travel = Math.max(1f, screenHeight - ENTRY_HANDLE_LONG);
				yield clamp01((center - ENTRY_HANDLE_LONG * 0.5f) / travel);
			}
			case TOP, BOTTOM -> {
				float travel = Math.max(1f, screenWidth - ENTRY_HANDLE_LONG);
				yield clamp01((center - ENTRY_HANDLE_LONG * 0.5f) / travel);
			}
		};
	}

	/**
	 * Proposed free-axis handle center from a mouse position already projected onto {@code edge}.
	 */
	public static float handleCenterFromMouse(int screenWidth, int screenHeight, Edge edge, double mouseX, double mouseY) {
		return switch (edge) {
			case LEFT, RIGHT -> (float) Math.clamp(
					mouseY,
					ENTRY_HANDLE_LONG * 0.5,
					Math.max(ENTRY_HANDLE_LONG * 0.5, screenHeight - ENTRY_HANDLE_LONG * 0.5)
			);
			case TOP, BOTTOM -> (float) Math.clamp(
					mouseX,
					ENTRY_HANDLE_LONG * 0.5,
					Math.max(ENTRY_HANDLE_LONG * 0.5, screenWidth - ENTRY_HANDLE_LONG * 0.5)
			);
		};
	}

	public static boolean isVerticalEdge(Edge edge) {
		return edge == Edge.LEFT || edge == Edge.RIGHT;
	}

	/**
	 * One-dimensional snap with acquisition/release hysteresis.
	 * {@code proposed} should be the cursor-derived value (not the previously snapped value).
	 */
	public static final class AxisSnap {
		private boolean active;

		public float apply(float proposed, float guide) {
			float distance = Math.abs(proposed - guide);
			if (active) {
				if (distance > SNAP_RELEASE_PX) {
					active = false;
					return proposed;
				}
				return guide;
			}
			if (distance <= SNAP_ACQUIRE_PX) {
				active = true;
				return guide;
			}
			return proposed;
		}

		public void clear() {
			active = false;
		}

		public boolean active() {
			return active;
		}
	}

	public enum Edge {
		LEFT("left"),
		RIGHT("right"),
		TOP("top"),
		BOTTOM("bottom");

		private final String id;

		Edge(String id) {
			this.id = id;
		}

		public String id() {
			return id;
		}
	}

	public enum MessageAppearance {
		FADE("fade"),
		APPEAR("appear"),
		SLIDE_BOTTOM("slide_bottom");

		private final String id;

		MessageAppearance(String id) {
			this.id = id;
		}

		public String id() {
			return id;
		}

		public String label() {
			return switch (this) {
				case FADE -> "Fade In";
				case APPEAR -> "Appear";
				case SLIDE_BOTTOM -> "Slide In From Bottom";
			};
		}
	}

	public enum DismissalStyle {
		DISAPPEAR("disappear", "Disappear"),
		FADE("fade", "Fade Out"),
		SLIDE("slide", "Slide Out");

		private final String id;
		private final String label;

		DismissalStyle(String id, String label) {
			this.id = id;
			this.label = label;
		}

		public String id() {
			return id;
		}

		public String label() {
			return label;
		}
	}

	public record EdgePlacement(Edge edge, float fraction) {
	}

	public record FitResult(int visibleMessages, int hiddenMessages, int contentHeight) {
	}
}
