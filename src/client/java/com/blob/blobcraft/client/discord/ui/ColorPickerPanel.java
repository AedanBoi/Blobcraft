package com.blob.blobcraft.client.discord.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;

import java.util.function.IntConsumer;

/**
 * Modal HSV color picker: saturation/value square + hue bar, with the
 * preview swatch and RGB/hex readout in a column on the right.
 */
public final class ColorPickerPanel {
	private static final int SV_SIZE = 128;
	private static final int HUE_BAR_HEIGHT = 14;
	private static final int PADDING = 10;
	private static final int READOUT_W = 56;
	public static final int WIDTH = PADDING + SV_SIZE + 8 + READOUT_W + PADDING;
	public static final int HEIGHT = PADDING + SV_SIZE + 8 + HUE_BAR_HEIGHT + PADDING;

	private final IntConsumer onColorChanged;
	private int panelX;
	private int panelY;
	private float hue; // 0..360
	private float saturation; // 0..1
	private float value; // 0..1
	private boolean draggingSv;
	private boolean draggingHue;

	public ColorPickerPanel(int rgb, IntConsumer onColorChanged) {
		this.onColorChanged = onColorChanged;
		float[] hsv = rgbToHsv(rgb);
		this.hue = hsv[0];
		this.saturation = hsv[1];
		this.value = hsv[2];
	}

	public void setPosition(int x, int y) {
		this.panelX = x;
		this.panelY = y;
	}

	public void setRgb(int rgb) {
		float[] hsv = rgbToHsv(rgb);
		this.hue = hsv[0];
		this.saturation = hsv[1];
		this.value = hsv[2];
	}

	public int currentRgb() {
		return hsvToRgb(hue, saturation, value);
	}

	public boolean contains(double mouseX, double mouseY) {
		return mouseX >= panelX && mouseY >= panelY
				&& mouseX < panelX + WIDTH && mouseY < panelY + HEIGHT;
	}

	public void extractRenderState(GuiGraphicsExtractor graphics, Font font, int mouseX, int mouseY) {
		graphics.fill(panelX, panelY, panelX + WIDTH, panelY + HEIGHT, 0xFF101820);
		graphics.fill(panelX, panelY, panelX + WIDTH, panelY + 1, 0xFF88EEFF);
		graphics.fill(panelX, panelY + HEIGHT - 1, panelX + WIDTH, panelY + HEIGHT, 0xFF88EEFF);
		graphics.fill(panelX, panelY, panelX + 1, panelY + HEIGHT, 0xFF88EEFF);
		graphics.fill(panelX + WIDTH - 1, panelY, panelX + WIDTH, panelY + HEIGHT, 0xFF88EEFF);

		int svX = panelX + PADDING;
		int svY = panelY + PADDING;
		drawSvSquare(graphics, svX, svY);
		int hueX = svX;
		int hueY = svY + SV_SIZE + 8;
		drawHueBar(graphics, hueX, hueY);

		// Readout column to the right of the SV square: preview, RGB, hex.
		int rgb = currentRgb();
		int colX = svX + SV_SIZE + 8;
		graphics.fill(colX - 1, svY - 1, colX + READOUT_W + 1, svY + 25, 0xFF88EEFF);
		graphics.fill(colX, svY, colX + READOUT_W, svY + 24, 0xFF000000 | rgb);
		graphics.text(font, "R " + ((rgb >> 16) & 0xFF), colX, svY + 32, 0xFFFFFFFF, false);
		graphics.text(font, "G " + ((rgb >> 8) & 0xFF), colX, svY + 44, 0xFFFFFFFF, false);
		graphics.text(font, "B " + (rgb & 0xFF), colX, svY + 56, 0xFFFFFFFF, false);
		graphics.text(font, "#" + MessagePopupLayout.formatHex(rgb), colX, svY + 72, 0xFFCCEEFF, false);

		// Cursor dots
		int satPx = Math.round(saturation * (SV_SIZE - 1));
		int valPx = Math.round((1f - value) * (SV_SIZE - 1));
		drawDot(graphics, svX + satPx, svY + valPx, 0xFFFFFFFF);
		int huePx = Math.round((hue / 360f) * (SV_SIZE - 1));
		drawDot(graphics, hueX + huePx, hueY + HUE_BAR_HEIGHT / 2, 0xFFFFFFFF);
	}

	public boolean mouseClicked(MouseButtonEvent event) {
		if (event.button() != 0 || !contains(event.x(), event.y())) {
			return false;
		}
		if (inSv(event.x(), event.y())) {
			draggingSv = true;
			updateSv(event.x(), event.y());
			return true;
		}
		if (inHue(event.x(), event.y())) {
			draggingHue = true;
			updateHue(event.x());
			return true;
		}
		return true; // absorb clicks inside panel
	}

	public boolean mouseDragged(MouseButtonEvent event) {
		if (event.button() != 0) {
			return false;
		}
		if (draggingSv) {
			updateSv(event.x(), event.y());
			return true;
		}
		if (draggingHue) {
			updateHue(event.x());
			return true;
		}
		return false;
	}

	public boolean mouseReleased(MouseButtonEvent event) {
		if (event.button() == 0 && (draggingSv || draggingHue)) {
			draggingSv = false;
			draggingHue = false;
			return true;
		}
		return false;
	}

	private void updateSv(double mouseX, double mouseY) {
		int svX = panelX + PADDING;
		int svY = panelY + PADDING;
		saturation = MessagePopupLayout.clamp01((float) ((mouseX - svX) / (SV_SIZE - 1)));
		value = MessagePopupLayout.clamp01(1f - (float) ((mouseY - svY) / (SV_SIZE - 1)));
		onColorChanged.accept(currentRgb());
	}

	private void updateHue(double mouseX) {
		int hueX = panelX + PADDING;
		hue = MessagePopupLayout.clamp01((float) ((mouseX - hueX) / (SV_SIZE - 1))) * 360f;
		onColorChanged.accept(currentRgb());
	}

	private boolean inSv(double mouseX, double mouseY) {
		int svX = panelX + PADDING;
		int svY = panelY + PADDING;
		return mouseX >= svX && mouseY >= svY && mouseX < svX + SV_SIZE && mouseY < svY + SV_SIZE;
	}

	private boolean inHue(double mouseX, double mouseY) {
		int hueX = panelX + PADDING;
		int hueY = panelY + PADDING + SV_SIZE + 8;
		return mouseX >= hueX && mouseY >= hueY && mouseX < hueX + SV_SIZE && mouseY < hueY + HUE_BAR_HEIGHT;
	}

	private void drawSvSquare(GuiGraphicsExtractor graphics, int x, int y) {
		int steps = 32;
		for (int i = 0; i < steps; i++) {
			float s = i / (float) (steps - 1);
			int top = hsvToRgb(hue, s, 1f);
			int bottom = hsvToRgb(hue, s, 0f);
			int x0 = x + Math.round(i * (SV_SIZE / (float) steps));
			int x1 = x + Math.round((i + 1) * (SV_SIZE / (float) steps));
			graphics.fillGradient(x0, y, x1, y + SV_SIZE, 0xFF000000 | top, 0xFF000000 | bottom);
		}
	}

	private void drawHueBar(GuiGraphicsExtractor graphics, int x, int y) {
		int steps = 36;
		for (int i = 0; i < steps; i++) {
			float h0 = i * (360f / steps);
			float h1 = (i + 1) * (360f / steps);
			int x0 = x + Math.round(i * (SV_SIZE / (float) steps));
			int x1 = x + Math.round((i + 1) * (SV_SIZE / (float) steps));
			int mid = hsvToRgb((h0 + h1) * 0.5f, 1f, 1f);
			graphics.fill(x0, y, x1, y + HUE_BAR_HEIGHT, 0xFF000000 | mid);
		}
	}

	private static void drawDot(GuiGraphicsExtractor graphics, int cx, int cy, int color) {
		graphics.fill(cx - 2, cy - 2, cx + 3, cy + 3, 0xFF000000);
		graphics.fill(cx - 1, cy - 1, cx + 2, cy + 2, color);
	}

	public static float[] rgbToHsv(int rgb) {
		float r = ((rgb >> 16) & 0xFF) / 255f;
		float g = ((rgb >> 8) & 0xFF) / 255f;
		float b = (rgb & 0xFF) / 255f;
		float max = Math.max(r, Math.max(g, b));
		float min = Math.min(r, Math.min(g, b));
		float delta = max - min;
		float h;
		if (delta == 0f) {
			h = 0f;
		} else if (max == r) {
			h = 60f * (((g - b) / delta) % 6f);
		} else if (max == g) {
			h = 60f * (((b - r) / delta) + 2f);
		} else {
			h = 60f * (((r - g) / delta) + 4f);
		}
		if (h < 0f) {
			h += 360f;
		}
		float s = max == 0f ? 0f : delta / max;
		return new float[]{h, s, max};
	}

	public static int hsvToRgb(float h, float s, float v) {
		float c = v * s;
		float x = c * (1f - Math.abs((h / 60f) % 2f - 1f));
		float m = v - c;
		float r1;
		float g1;
		float b1;
		if (h < 60f) {
			r1 = c;
			g1 = x;
			b1 = 0f;
		} else if (h < 120f) {
			r1 = x;
			g1 = c;
			b1 = 0f;
		} else if (h < 180f) {
			r1 = 0f;
			g1 = c;
			b1 = x;
		} else if (h < 240f) {
			r1 = 0f;
			g1 = x;
			b1 = c;
		} else if (h < 300f) {
			r1 = x;
			g1 = 0f;
			b1 = c;
		} else {
			r1 = c;
			g1 = 0f;
			b1 = x;
		}
		int r = Math.clamp(Math.round((r1 + m) * 255f), 0, 255);
		int g = Math.clamp(Math.round((g1 + m) * 255f), 0, 255);
		int b = Math.clamp(Math.round((b1 + m) * 255f), 0, 255);
		return (r << 16) | (g << 8) | b;
	}
}
