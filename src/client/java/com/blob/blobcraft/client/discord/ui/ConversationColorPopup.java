package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.config.BlobcraftConfig;
import com.blob.blobcraft.client.discord.ConversationColors;
import com.blob.blobcraft.client.discord.ReplyTarget;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.OptionalInt;

/**
 * Small anchored popup for per-conversation color overrides. Each row is one
 * {@link ConversationColors.Slot} with an enable checkbox, a swatch that opens
 * the HSV picker, and an editable hex field (click to type, Enter applies).
 * The host screen closes the popup when a click lands outside {@link #contains},
 * and must forward key/char events so the hex fields receive typing.
 */
public final class ConversationColorPopup {
	public static final int WIDTH = 176;
	private static final int ROW_H = 20;
	private static final int HEADER_H = 16;
	private static final int HINT_H = 12;
	private static final int PAD = 6;
	private static final int CHECK = 10;
	private static final int SWATCH = 12;
	private static final int HEX_FIELD_W = 52;
	private static final int HEX_FIELD_H = 13;

	private final ReplyTarget target;
	private final String title;
	private final List<ConversationColors.Slot> slots;

	private int x;
	private int y;
	private ColorPickerPanel picker;
	private ConversationColors.Slot pickerSlot;

	/** Hex field editing state; null slot means no field is focused. */
	private ConversationColors.Slot editingSlot;
	private final StringBuilder editBuffer = new StringBuilder();
	private Integer editOriginal;

	public ConversationColorPopup(ReplyTarget target, String title, List<ConversationColors.Slot> slots) {
		this.target = target;
		this.title = title == null ? "Change color" : title;
		this.slots = slots;
	}

	public int height() {
		return HEADER_H + slots.size() * ROW_H + HINT_H + PAD;
	}

	/** Anchors near the given point, keeping the popup (and picker space) on-screen. */
	public void setPosition(int anchorX, int anchorY, int screenW, int screenH) {
		this.x = Math.clamp(anchorX, 0, Math.max(0, screenW - WIDTH));
		this.y = Math.clamp(anchorY, 0, Math.max(0, screenH - height()));
		repositionPicker(screenW, screenH);
	}

	public boolean contains(double mouseX, double mouseY) {
		boolean inPopup = mouseX >= x && mouseX < x + WIDTH && mouseY >= y && mouseY < y + height();
		return inPopup || (picker != null && picker.contains(mouseX, mouseY));
	}

	/** Persists any in-progress changes; call when the popup closes. */
	public void close() {
		commitEdit();
		ConversationColors.save();
	}

	public void render(GuiGraphicsExtractor graphics, Font font, int mouseX, int mouseY) {
		graphics.fill(x, y, x + WIDTH, y + height(), 0xFF101820);
		graphics.fill(x, y, x + WIDTH, y + 1, 0xFF88EEFF);
		graphics.fill(x, y + height() - 1, x + WIDTH, y + height(), 0xFF88EEFF);
		graphics.fill(x, y, x + 1, y + height(), 0xFF88EEFF);
		graphics.fill(x + WIDTH - 1, y, x + WIDTH, y + height(), 0xFF88EEFF);
		graphics.text(font, title, x + PAD, y + 4, 0xFFE8F8FF, true);

		for (int i = 0; i < slots.size(); i++) {
			ConversationColors.Slot slot = slots.get(i);
			int rowY = y + HEADER_H + i * ROW_H;
			boolean enabled = ConversationColors.color(target, slot).isPresent();
			boolean editing = editingSlot == slot;
			int effective = effectiveRgb(slot);

			// Checkbox
			int cbX = x + PAD;
			int cbY = rowY + (ROW_H - CHECK) / 2;
			boolean hoverCb = mouseX >= cbX && mouseX < cbX + CHECK && mouseY >= cbY && mouseY < cbY + CHECK;
			graphics.fill(cbX, cbY, cbX + CHECK, cbY + CHECK, hoverCb ? 0xFF3A4A5A : 0xFF20303F);
			graphics.fill(cbX, cbY, cbX + CHECK, cbY + 1, 0xFF88EEFF);
			graphics.fill(cbX, cbY + CHECK - 1, cbX + CHECK, cbY + CHECK, 0xFF88EEFF);
			graphics.fill(cbX, cbY, cbX + 1, cbY + CHECK, 0xFF88EEFF);
			graphics.fill(cbX + CHECK - 1, cbY, cbX + CHECK, cbY + CHECK, 0xFF88EEFF);
			if (enabled) {
				graphics.fill(cbX + 2, cbY + 2, cbX + CHECK - 2, cbY + CHECK - 2, 0xFF66EEFF);
			}

			graphics.text(font, label(slot), cbX + CHECK + 4, rowY + 6,
					enabled ? 0xFFFFFFFF : 0xFF9AA6B0, true);

			// Swatch (dimmed when the override is off)
			int swX = swatchX();
			int swY = rowY + (ROW_H - SWATCH) / 2;
			boolean hoverSw = mouseX >= swX && mouseX < swX + SWATCH && mouseY >= swY && mouseY < swY + SWATCH;
			int swatchColor = 0xFF000000 | effective;
			if (!enabled) {
				swatchColor = (swatchColor & 0x00FFFFFF) | 0x66000000;
			}
			graphics.fill(swX, swY, swX + SWATCH, swY + SWATCH, swatchColor);
			if (hoverSw || (picker != null && pickerSlot == slot)) {
				graphics.fill(swX - 1, swY - 1, swX + SWATCH + 1, swY, 0xFFFFFFFF);
				graphics.fill(swX - 1, swY + SWATCH, swX + SWATCH + 1, swY + SWATCH + 1, 0xFFFFFFFF);
				graphics.fill(swX - 1, swY, swX, swY + SWATCH, 0xFFFFFFFF);
				graphics.fill(swX + SWATCH, swY, swX + SWATCH + 1, swY + SWATCH, 0xFFFFFFFF);
			}

			// Editable hex field
			int fx = hexFieldX();
			int fy = rowY + (ROW_H - HEX_FIELD_H) / 2;
			boolean hoverHex = mouseX >= fx && mouseX < fx + HEX_FIELD_W
					&& mouseY >= fy && mouseY < fy + HEX_FIELD_H;
			int border = editing ? 0xFFFFFFFF : (hoverHex ? 0xFFAADDEE : 0xFF446677);
			graphics.fill(fx - 1, fy - 1, fx + HEX_FIELD_W + 1, fy + HEX_FIELD_H + 1, border);
			graphics.fill(fx, fy, fx + HEX_FIELD_W, fy + HEX_FIELD_H, 0xFF0A121A);
			String text = editing
					? "#" + editBuffer
					: "#" + MessagePopupLayout.formatHex(effective);
			int textColor = editing ? 0xFFFFFFFF : (enabled ? 0xFFCCEEFF : 0xFF7A8690);
			graphics.text(font, text, fx + 3, fy + 3, textColor, false);
			if (editing && (System.currentTimeMillis() / 500) % 2 == 0 && editBuffer.length() < 6) {
				int caretX = fx + 3 + font.width(text);
				graphics.fill(caretX, fy + 2, caretX + 1, fy + HEX_FIELD_H - 2, 0xFFFFFFFF);
			}
		}

		String hint = editingSlot != null ? "Enter applies · Esc cancels" : "Click a hex code to type/paste";
		graphics.text(font, hint, x + PAD, y + height() - HINT_H, 0xFF8899AA, false);

		if (picker != null) {
			picker.extractRenderState(graphics, font, mouseX, mouseY);
		}
	}

	/**
	 * @return true when the click was handled (inside the popup/picker, or an outside
	 * click that only dismissed the picker layer). False means the click landed outside
	 * with no picker open — the host should close the whole popup.
	 */
	public boolean mouseClicked(MouseButtonEvent event) {
		if (picker != null && picker.contains(event.x(), event.y())) {
			commitEdit();
			return picker.mouseClicked(event);
		}
		if (!(event.x() >= x && event.x() < x + WIDTH && event.y() >= y && event.y() < y + height())) {
			// Clicking anywhere off the picker dismisses just the picker and keeps the
			// popup open; only the next outside click closes the popup itself.
			if (picker != null) {
				closePicker();
				return true;
			}
			return false;
		}
		// Clicks on the popup body (rows, header) also dismiss an open picker, unless
		// the row handler below re-opens or re-targets it via a swatch click.
		boolean hadPicker = picker != null && !overSwatchColumn(event.x());
		if (hadPicker) {
			closePicker();
		}
		if (event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
			return true;
		}
		for (int i = 0; i < slots.size(); i++) {
			ConversationColors.Slot slot = slots.get(i);
			int rowY = y + HEADER_H + i * ROW_H;
			if (event.y() < rowY || event.y() >= rowY + ROW_H) {
				continue;
			}
			boolean onCheckboxOrLabel = event.x() >= x + PAD && event.x() < swatchX() - 4;
			boolean onSwatch = event.x() >= swatchX() && event.x() < swatchX() + SWATCH;
			boolean onHex = event.x() >= hexFieldX() && event.x() < hexFieldX() + HEX_FIELD_W;
			if (onCheckboxOrLabel) {
				commitEdit();
				toggle(slot);
				return true;
			}
			if (onSwatch) {
				commitEdit();
				openPicker(slot);
				return true;
			}
			if (onHex) {
				if (editingSlot != slot) {
					beginEdit(slot);
				}
				return true;
			}
			commitEdit();
			return true;
		}
		commitEdit();
		return true; // absorb clicks on header/hint area
	}

	public boolean mouseDragged(MouseButtonEvent event) {
		return picker != null && picker.mouseDragged(event);
	}

	public boolean mouseReleased(MouseButtonEvent event) {
		return picker != null && picker.mouseReleased(event);
	}

	/** Keyboard input for the focused hex field; false when nothing is being edited. */
	public boolean keyPressed(KeyEvent event) {
		if (editingSlot == null) {
			// Escape dismisses the picker layer before the host closes the popup.
			if (picker != null && event.isEscape()) {
				closePicker();
				return true;
			}
			return false;
		}
		if (event.key() == InputConstants.KEY_RETURN
				|| event.key() == InputConstants.KEY_NUMPADENTER
				|| event.isConfirmation()) {
			commitEdit();
			return true;
		}
		if (event.isEscape()) {
			cancelEdit();
			return true;
		}
		if (event.key() == GLFW.GLFW_KEY_BACKSPACE) {
			if (!editBuffer.isEmpty()) {
				editBuffer.deleteCharAt(editBuffer.length() - 1);
				applyBufferIfComplete();
			}
			return true;
		}
		if (event.isPaste()) {
			String clip = Minecraft.getInstance().keyboardHandler.getClipboard();
			if (clip != null) {
				String cleaned = clip.replaceAll("[^0-9a-fA-F]", "");
				editBuffer.setLength(0);
				editBuffer.append(cleaned, 0, Math.min(6, cleaned.length()));
				applyBufferIfComplete();
			}
			return true;
		}
		if (event.isCopy()) {
			Minecraft.getInstance().keyboardHandler.setClipboard("#" + editBuffer);
			return true;
		}
		return true; // absorb remaining keys while a field is focused
	}

	/** Typed characters for the focused hex field; false when nothing is being edited. */
	public boolean charTyped(CharacterEvent event) {
		if (editingSlot == null) {
			return false;
		}
		String typed = event.codepointAsString();
		for (int i = 0; i < typed.length() && editBuffer.length() < 6; i++) {
			char c = typed.charAt(i);
			if (isHexChar(c)) {
				editBuffer.append(Character.toUpperCase(c));
			}
		}
		applyBufferIfComplete();
		return true;
	}

	private void beginEdit(ConversationColors.Slot slot) {
		commitEdit();
		editingSlot = slot;
		OptionalInt current = ConversationColors.color(target, slot);
		editOriginal = current.isPresent() ? current.getAsInt() : null;
		editBuffer.setLength(0);
		editBuffer.append(MessagePopupLayout.formatHex(effectiveRgb(slot)));
	}

	/** Live-applies the buffer once it holds a full 6-digit color. */
	private void applyBufferIfComplete() {
		if (editingSlot == null || editBuffer.length() != 6) {
			return;
		}
		try {
			int rgb = Integer.parseInt(editBuffer.toString(), 16) & 0xFFFFFF;
			ConversationColors.setColorTransient(target, editingSlot, rgb);
			if (picker != null && pickerSlot == editingSlot) {
				picker.setRgb(rgb);
			}
		} catch (NumberFormatException ignored) {
		}
	}

	private void commitEdit() {
		if (editingSlot == null) {
			return;
		}
		applyBufferIfComplete();
		if (editBuffer.length() != 6 && editOriginal == null) {
			// Incomplete entry on a slot that had no override: leave it off.
			ConversationColors.setColorTransient(target, editingSlot, null);
		}
		ConversationColors.save();
		editingSlot = null;
		editOriginal = null;
	}

	private void cancelEdit() {
		if (editingSlot == null) {
			return;
		}
		ConversationColors.setColorTransient(target, editingSlot, editOriginal);
		editingSlot = null;
		editOriginal = null;
	}

	private void toggle(ConversationColors.Slot slot) {
		if (ConversationColors.color(target, slot).isPresent()) {
			ConversationColors.setColor(target, slot, null);
			if (pickerSlot == slot) {
				picker = null;
				pickerSlot = null;
			}
		} else {
			ConversationColors.setColor(target, slot, defaultRgb());
		}
	}

	private void closePicker() {
		if (picker == null) {
			return;
		}
		picker = null;
		pickerSlot = null;
		ConversationColors.save();
	}

	private boolean overSwatchColumn(double mouseX) {
		return mouseX >= swatchX() && mouseX < swatchX() + SWATCH;
	}

	private void openPicker(ConversationColors.Slot slot) {
		if (ConversationColors.color(target, slot).isEmpty()) {
			ConversationColors.setColor(target, slot, defaultRgb());
		}
		if (picker != null && pickerSlot == slot) {
			closePicker();
			return;
		}
		pickerSlot = slot;
		picker = new ColorPickerPanel(effectiveRgb(slot),
				rgb -> ConversationColors.setColorTransient(target, slot, rgb));
		Minecraft client = Minecraft.getInstance();
		repositionPicker(client.gui.screen() != null ? client.gui.screen().width : WIDTH * 2,
				client.gui.screen() != null ? client.gui.screen().height : height() * 2);
	}

	private void repositionPicker(int screenW, int screenH) {
		if (picker == null) {
			return;
		}
		int px = x + WIDTH + 4;
		if (px + ColorPickerPanel.WIDTH > screenW) {
			px = Math.max(0, x - ColorPickerPanel.WIDTH - 4);
		}
		int py = Math.clamp(y, 0, Math.max(0, screenH - ColorPickerPanel.HEIGHT));
		picker.setPosition(px, py);
	}

	private int effectiveRgb(ConversationColors.Slot slot) {
		OptionalInt override = ConversationColors.color(target, slot);
		return override.isPresent() ? override.getAsInt() : defaultRgb();
	}

	private static int defaultRgb() {
		return MessagePopupLayout.parseRgb(BlobcraftConfig.get().messagePopupColor);
	}

	private int hexFieldX() {
		return x + WIDTH - PAD - HEX_FIELD_W;
	}

	private int swatchX() {
		return hexFieldX() - 6 - SWATCH;
	}

	private static boolean isHexChar(char c) {
		return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
	}

	private static String label(ConversationColors.Slot slot) {
		return switch (slot) {
			case POP_OUT -> "Pop-out chat";
			case NOTIFICATION -> "Notification";
			case HUB_CHAT -> "Menu chat";
		};
	}
}
