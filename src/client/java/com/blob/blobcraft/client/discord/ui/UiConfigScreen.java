package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.config.BlobcraftConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Discord UI configuration, organized into a scrollable list of labeled sections:
 * overlay positions, notification popups, lobby chat, and chat/menu behavior.
 * Every control has a one-line description so its effect is clear.
 */
public class UiConfigScreen extends Screen {
	/** Top of the scrollable viewport (below the fixed title). */
	private static final int VIEW_TOP = 24;
	private static final int ROW_H = 24;
	private static final int ROW_WITH_DESC_H = 36;
	private static final int SECTION_GAP = 8;
	private static final int SWATCH_SIZE = 20;

	private final Screen parent;

	private EditBox hexBox;
	private EditBox slideTimeBox;
	private EditBox messagesShownBox;
	private EditBox afterResponseTimeBox;
	private Button styleButton;
	private Button appearanceButton;
	private Button dismissalButton;
	private Button pauseOnResponseButton;
	private Button chatHubPauseButton;
	private Button directMouseButton;
	private Button voicePauseEditButton;
	private OpacitySlider opacitySlider;
	private LobbyOpacitySlider lobbyChatOpenOpacitySlider;
	private LobbyOpacitySlider lobbyChatClosedOpacitySlider;
	private boolean styleDropdownOpen;
	private boolean appearanceDropdownOpen;
	private boolean dismissalDropdownOpen;
	private ColorPickerPanel colorPicker;
	private int swatchBaseY;

	// Scroll layout: widgets keep a fixed "base" Y; scrolling just offsets everything.
	private final Map<AbstractWidget, Integer> rowBaseY = new LinkedHashMap<>();
	private final List<TextLine> textLines = new ArrayList<>();
	private int contentHeight;
	private double scroll;

	private record TextLine(int baseY, String text, boolean header) {
	}

	public UiConfigScreen(Screen parent) {
		super(Component.literal("UI Config"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		BlobcraftConfig config = BlobcraftConfig.get();
		rowBaseY.clear();
		textLines.clear();
		int cx = this.width / 2;
		int y = VIEW_TOP + 4;

		// --- Overlay positions ---
		y = section(y, "Overlay Positions");
		y = addRow(y, Button.builder(Component.literal("Move & Resize Overlays…"), button ->
						this.minecraft.gui.setScreen(new MessagePopupPositionScreen(this))
				).bounds(cx - 120, 0, 240, 20).build(),
				"Drag the notification popup, voice overlay, and lobby chat anywhere");

		// --- Notification popups ---
		y = section(y, "Notification Popups");

		hexBox = new EditBox(this.font, cx - 120, 0, 180, 20, Component.literal("Color hex"));
		hexBox.setMaxLength(7);
		hexBox.setValue("#" + MessagePopupLayout.sanitizeHex(config.messagePopupColor));
		hexBox.setResponder(this::onHexTyped);
		swatchBaseY = y;
		y = addRow(y, hexBox, "Popup color (hex) — or click the swatch for a color picker");

		opacitySlider = new OpacitySlider(cx - 120, 0, 240, 20, MessagePopupLayout.clamp01(config.messagePopupOpacity));
		y = addRow(y, opacitySlider, "Background opacity of the notification popup");

		styleButton = Button.builder(styleLabel(config), button -> {
			styleDropdownOpen = !styleDropdownOpen;
			appearanceDropdownOpen = false;
			dismissalDropdownOpen = false;
		}).bounds(cx - 120, 0, 240, 20).build();
		y = addRow(y, styleButton, "Animation curve used when the popup slides in");

		slideTimeBox = new EditBox(this.font, cx - 120, 0, 240, 20, Component.literal("Slide-in time"));
		slideTimeBox.setMaxLength(8);
		slideTimeBox.setValue(formatSeconds(config.messagePopupSlideInSeconds));
		slideTimeBox.setHint(Component.literal("Message slide-in time (seconds)"));
		y = addRow(y, slideTimeBox, "Slide-in duration in seconds (0.1 – 10)");

		appearanceButton = Button.builder(appearanceLabel(config), button -> {
			appearanceDropdownOpen = !appearanceDropdownOpen;
			styleDropdownOpen = false;
			dismissalDropdownOpen = false;
		}).bounds(cx - 120, 0, 240, 20).build();
		y = addRow(y, appearanceButton, "How additional messages appear inside an open popup");

		dismissalButton = Button.builder(dismissalLabel(config), button -> {
			dismissalDropdownOpen = !dismissalDropdownOpen;
			styleDropdownOpen = false;
			appearanceDropdownOpen = false;
		}).bounds(cx - 120, 0, 240, 20).build();
		y = addRow(y, dismissalButton, "How the popup leaves when its timer runs out");

		messagesShownBox = new EditBox(this.font, cx - 120, 0, 240, 20, Component.literal("Messages shown"));
		messagesShownBox.setMaxLength(2);
		messagesShownBox.setValue(Integer.toString(
				MessagePopupLayout.clampVisibleMessageLimit(config.messagePopupVisibleMessageLimit)));
		messagesShownBox.setHint(Component.literal("Messages shown (1-10)"));
		y = addRow(y, messagesShownBox, "Newest messages shown before collapsing into \"+ N more…\" (1 – 10)");

		afterResponseTimeBox = new EditBox(this.font, cx - 120, 0, 240, 20, Component.literal("Show time after response"));
		afterResponseTimeBox.setMaxLength(8);
		afterResponseTimeBox.setValue(formatSeconds(config.messagePopupShowTimeAfterResponseSeconds));
		afterResponseTimeBox.setHint(Component.literal("Show time after response (seconds)"));
		y = addRow(y, afterResponseTimeBox, "Seconds the popup stays open after you reply (1 – 120)");

		pauseOnResponseButton = Button.builder(pauseLabel(config), button -> {
			BlobcraftConfig cfg = BlobcraftConfig.get();
			cfg.messagePopupPauseOnResponse = !cfg.messagePopupPauseOnResponse;
			pauseOnResponseButton.setMessage(pauseLabel(cfg));
			closeDropdowns();
		}).bounds(cx - 120, 0, 240, 20).build();
		y = addRow(y, pauseOnResponseButton, "Pause the game while typing a quick reply");

		// --- Lobby chat ---
		y = section(y, "Lobby Chat");

		lobbyChatOpenOpacitySlider = new LobbyOpacitySlider(
				cx - 120, 0, 240, 20, true,
				LobbyChatLayout.clampOpacity(config.lobbyChatOpenOpacity));
		y = addRow(y, lobbyChatOpenOpacitySlider, "Background opacity while you are typing in lobby chat");

		lobbyChatClosedOpacitySlider = new LobbyOpacitySlider(
				cx - 120, 0, 240, 20, false,
				LobbyChatLayout.clampOpacity(config.lobbyChatClosedOpacity));
		y = addRow(y, lobbyChatClosedOpacitySlider, "Background opacity while lobby chat is idle");

		// --- Chat & menus ---
		y = section(y, "Chat & Menus");

		chatHubPauseButton = Button.builder(chatHubPauseLabel(config), button -> {
			BlobcraftConfig cfg = BlobcraftConfig.get();
			cfg.chatHubPauseGame = !cfg.chatHubPauseGame;
			chatHubPauseButton.setMessage(chatHubPauseLabel(cfg));
			BlobcraftConfig.save();
			closeDropdowns();
		}).bounds(cx - 120, 0, 240, 20).build();
		y = addRow(y, chatHubPauseButton, "Pause the game when opening the chat hub with its keybind");

		directMouseButton = Button.builder(directMouseLabel(config), button -> {
			BlobcraftConfig cfg = BlobcraftConfig.get();
			cfg.popOutDirectMouseInteraction = !cfg.popOutDirectMouseInteraction;
			directMouseButton.setMessage(directMouseLabel(cfg));
			BlobcraftConfig.save();
			closeDropdowns();
		}).bounds(cx - 120, 0, 240, 20).build();
		y = addRow(y, directMouseButton, "Let the free cursor drag pop-out chats in any menu");

		voicePauseEditButton = Button.builder(voicePauseEditLabel(config), button -> {
			BlobcraftConfig cfg = BlobcraftConfig.get();
			cfg.voiceOverlayPauseEditing = !cfg.voiceOverlayPauseEditing;
			voicePauseEditButton.setMessage(voicePauseEditLabel(cfg));
			BlobcraftConfig.save();
			closeDropdowns();
		}).bounds(cx - 120, 0, 240, 20).build();
		y = addRow(y, voicePauseEditButton, "Allow moving the voice overlay from the pause menu");

		y += SECTION_GAP;
		y = addRow(y, Button.builder(Component.literal("Done"), button -> onClose())
				.bounds(cx - 100, 0, 200, 20).build(), null);

		contentHeight = y;
		closeDropdowns();
		colorPicker = null;
		clampScroll();
		applyScroll();
	}

	/** Adds a section header line and returns the next row Y. */
	private int section(int y, String label) {
		y += SECTION_GAP;
		textLines.add(new TextLine(y, label, true));
		return y + 13;
	}

	/** Registers a widget row (plus optional description line) and returns the next row Y. */
	private int addRow(int y, AbstractWidget widget, String description) {
		rowBaseY.put(widget, y);
		this.addRenderableWidget(widget);
		if (description != null) {
			textLines.add(new TextLine(y + 21, description, false));
			return y + ROW_WITH_DESC_H;
		}
		return y + ROW_H;
	}

	private void closeDropdowns() {
		styleDropdownOpen = false;
		appearanceDropdownOpen = false;
		dismissalDropdownOpen = false;
	}

	private int maxScroll() {
		return Math.max(0, contentHeight - (this.height - VIEW_TOP));
	}

	private void clampScroll() {
		scroll = Math.clamp(scroll, 0, maxScroll());
	}

	private void applyScroll() {
		int offset = (int) Math.round(scroll);
		for (Map.Entry<AbstractWidget, Integer> entry : rowBaseY.entrySet()) {
			AbstractWidget widget = entry.getKey();
			int wy = entry.getValue() - offset;
			widget.setY(wy);
			widget.visible = wy >= VIEW_TOP - 2 && wy + widget.getHeight() <= this.height - 2;
		}
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (colorPicker != null) {
			return true;
		}
		closeDropdowns();
		scroll -= scrollY * 24;
		clampScroll();
		applyScroll();
		return true;
	}

	private void onHexTyped(String text) {
		String cleaned = MessagePopupLayout.sanitizeHex(text);
		if (cleaned.length() == 6) {
			BlobcraftConfig.get().messagePopupColor = cleaned;
			if (colorPicker != null) {
				colorPicker.setRgb(MessagePopupLayout.parseRgb(cleaned));
			}
		}
	}

	private void persistFields() {
		BlobcraftConfig config = BlobcraftConfig.get();
		String hex = MessagePopupLayout.sanitizeHex(hexBox.getValue());
		if (hex.length() == 6) {
			config.messagePopupColor = hex;
		}
		config.messagePopupOpacity = opacitySlider.opacity();
		if (lobbyChatOpenOpacitySlider != null) {
			config.lobbyChatOpenOpacity = lobbyChatOpenOpacitySlider.opacity();
		}
		if (lobbyChatClosedOpacitySlider != null) {
			config.lobbyChatClosedOpacity = lobbyChatClosedOpacitySlider.opacity();
		}
		config.messagePopupSlideInSeconds = parseSeconds(slideTimeBox.getValue(), config.messagePopupSlideInSeconds);
		if (!"linear".equalsIgnoreCase(config.messagePopupAnimationStyle)
				&& !"smooth".equalsIgnoreCase(config.messagePopupAnimationStyle)) {
			config.messagePopupAnimationStyle = "smooth";
		}
		MessagePopupLayout.MessageAppearance appearance =
				MessagePopupLayout.parseMessageAppearance(config.messagePopupMessageAppearance);
		config.messagePopupMessageAppearance = appearance.id();
		MessagePopupLayout.DismissalStyle dismissal =
				MessagePopupLayout.parseDismissalStyle(config.messagePopupDismissalStyle);
		config.messagePopupDismissalStyle = dismissal.id();
		config.messagePopupVisibleMessageLimit = parseMessagesShown(
				messagesShownBox.getValue(),
				config.messagePopupVisibleMessageLimit
		);
		config.messagePopupShowTimeAfterResponseSeconds = parseAfterResponseSeconds(
				afterResponseTimeBox.getValue(),
				config.messagePopupShowTimeAfterResponseSeconds
		);
		BlobcraftConfig.save();
	}

	private static float parseSeconds(String text, float fallback) {
		try {
			float value = Float.parseFloat(text.trim());
			return Math.clamp(value, 0.1f, 10f);
		} catch (NumberFormatException ignored) {
			return Math.clamp(fallback, 0.1f, 10f);
		}
	}

	private static int parseMessagesShown(String text, int fallback) {
		try {
			return MessagePopupLayout.clampVisibleMessageLimit(Integer.parseInt(text.trim()));
		} catch (NumberFormatException ignored) {
			return MessagePopupLayout.clampVisibleMessageLimit(fallback);
		}
	}

	private static float parseAfterResponseSeconds(String text, float fallback) {
		try {
			return Math.clamp(Float.parseFloat(text.trim()), 1f, 120f);
		} catch (NumberFormatException ignored) {
			return Math.clamp(fallback, 1f, 120f);
		}
	}

	private static Component pauseLabel(BlobcraftConfig config) {
		return Component.literal("Pause Game On Response: " + (config.messagePopupPauseOnResponse ? "On" : "Off"));
	}

	private static Component chatHubPauseLabel(BlobcraftConfig config) {
		return Component.literal("Pause Game In Chat Menu: " + (config.chatHubPauseGame ? "On" : "Off"));
	}

	private static Component directMouseLabel(BlobcraftConfig config) {
		return Component.literal("Mouse Moves Pop-outs In Menus: " + (config.popOutDirectMouseInteraction ? "On" : "Off"));
	}

	private static Component voicePauseEditLabel(BlobcraftConfig config) {
		return Component.literal("Edit Voice Overlay On Pause: " + (config.voiceOverlayPauseEditing ? "On" : "Off"));
	}

	private static String formatSeconds(float seconds) {
		if (Math.abs(seconds - Math.rint(seconds)) < 0.001f) {
			return Integer.toString(Math.round(seconds));
		}
		return String.format(java.util.Locale.ROOT, "%.2f", seconds).replaceAll("0+$", "").replaceAll("\\.$", "");
	}

	private static Component styleLabel(BlobcraftConfig config) {
		boolean smooth = !"linear".equalsIgnoreCase(config.messagePopupAnimationStyle);
		return Component.literal("Slide Style: " + (smooth ? "Smooth" : "Linear"));
	}

	private static Component appearanceLabel(BlobcraftConfig config) {
		MessagePopupLayout.MessageAppearance appearance =
				MessagePopupLayout.parseMessageAppearance(config.messagePopupMessageAppearance);
		return Component.literal("Message Appearance: " + appearance.label());
	}

	private static Component dismissalLabel(BlobcraftConfig config) {
		MessagePopupLayout.DismissalStyle dismissal =
				MessagePopupLayout.parseDismissalStyle(config.messagePopupDismissalStyle);
		return Component.literal("Dismissal: " + dismissal.label());
	}

	private void selectStyle(String style) {
		BlobcraftConfig config = BlobcraftConfig.get();
		config.messagePopupAnimationStyle = style;
		styleButton.setMessage(styleLabel(config));
		styleDropdownOpen = false;
	}

	private void selectAppearance(MessagePopupLayout.MessageAppearance appearance) {
		BlobcraftConfig config = BlobcraftConfig.get();
		config.messagePopupMessageAppearance = appearance.id();
		appearanceButton.setMessage(appearanceLabel(config));
		appearanceDropdownOpen = false;
	}

	private void selectDismissal(MessagePopupLayout.DismissalStyle dismissal) {
		BlobcraftConfig config = BlobcraftConfig.get();
		config.messagePopupDismissalStyle = dismissal.id();
		dismissalButton.setMessage(dismissalLabel(config));
		dismissalDropdownOpen = false;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		super.extractRenderState(graphics, mouseX, mouseY, delta);
		graphics.text(this.font, this.title, this.width / 2 - this.font.width(this.title) / 2, 8, 0xFFFFFFFF, true);

		int offset = (int) Math.round(scroll);
		int cx = this.width / 2;

		for (TextLine line : textLines) {
			int ly = line.baseY() - offset;
			if (ly < VIEW_TOP || ly + 10 > this.height) {
				continue;
			}
			if (line.header()) {
				int textW = this.font.width(line.text());
				int tx = cx - textW / 2;
				graphics.text(this.font, line.text(), tx, ly, 0xFFDDDDDD, true);
				graphics.fill(cx - 120, ly + 4, tx - 6, ly + 5, 0x40FFFFFF);
				graphics.fill(tx + textW + 6, ly + 4, cx + 120, ly + 5, 0x40FFFFFF);
			} else {
				graphics.text(this.font, line.text(), cx - 120, ly, 0xFF9A9CA3, true);
			}
		}

		// Color swatch tracks the hex box row.
		int swatchY = swatchBaseY - offset;
		if (swatchY >= VIEW_TOP && swatchY + SWATCH_SIZE <= this.height) {
			int rgb = MessagePopupLayout.parseRgb(BlobcraftConfig.get().messagePopupColor);
			graphics.fill(cx + 69, swatchY - 1, cx + 71 + SWATCH_SIZE, swatchY + SWATCH_SIZE + 1, 0xFFFFFFFF);
			graphics.fill(cx + 70, swatchY, cx + 70 + SWATCH_SIZE, swatchY + SWATCH_SIZE, 0xFF000000 | rgb);
		}

		drawStackedPreview(graphics);

		if (styleDropdownOpen && styleButton.visible) {
			drawDropdown(graphics, styleButton, mouseX, mouseY, new String[]{"Linear", "Smooth"});
		}
		if (appearanceDropdownOpen && appearanceButton.visible) {
			drawDropdown(graphics, appearanceButton, mouseX, mouseY, new String[]{
					"Fade In",
					"Appear",
					"Slide In From Bottom"
			});
		}
		if (dismissalDropdownOpen && dismissalButton.visible) {
			drawDropdown(graphics, dismissalButton, mouseX, mouseY, new String[]{
					"Disappear",
					"Fade Out",
					"Slide Out"
			});
		}

		drawScrollbar(graphics);

		if (colorPicker != null) {
			graphics.fill(0, 0, this.width, this.height, 0x88000000);
			colorPicker.extractRenderState(graphics, this.font, mouseX, mouseY);
		}
	}

	private void drawScrollbar(GuiGraphicsExtractor graphics) {
		int max = maxScroll();
		if (max <= 0) {
			return;
		}
		int trackTop = VIEW_TOP;
		int trackBottom = this.height - 4;
		int trackH = trackBottom - trackTop;
		int thumbH = Math.max(20, trackH * (this.height - VIEW_TOP) / contentHeight);
		int thumbY = trackTop + (int) Math.round((trackH - thumbH) * (scroll / max));
		graphics.fill(this.width - 6, trackTop, this.width - 2, trackBottom, 0x33FFFFFF);
		graphics.fill(this.width - 6, thumbY, this.width - 2, thumbY + thumbH, 0xAAFFFFFF);
	}

	private void drawStackedPreview(GuiGraphicsExtractor graphics) {
		BlobcraftConfig config = BlobcraftConfig.get();
		int limit = parseMessagesShown(
				messagesShownBox != null ? messagesShownBox.getValue() : Integer.toString(config.messagePopupVisibleMessageLimit),
				config.messagePopupVisibleMessageLimit
		);
		int previewVisible = Math.min(limit, 3);
		int height = MessagePopupLayout.boxHeight(previewVisible, true);
		int boxWidth = MessagePopupLayout.configuredBoxWidth();
		float scale = MessagePopupLayout.configuredScale();
		int footprintW = Math.round(boxWidth * scale);
		int rightX = this.width - footprintW - 16;
		// Only draw the live preview when there is free space right of the controls.
		if (rightX <= this.width / 2 + 130) {
			return;
		}
		int previewX = rightX;
		int previewY = 40;

		var pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(previewX, previewY);
		pose.scale(scale, scale);
		pose.translate(-previewX, -previewY);

		MessagePopupLayout.drawHolographicBox(
				graphics,
				previewX,
				previewY,
				boxWidth,
				height,
				false
		);
		MessagePopupLayout.drawPlaceholderAvatar(
				graphics,
				previewX + MessagePopupLayout.PADDING,
				previewY + MessagePopupLayout.PADDING,
				0L,
				"You"
		);
		int textX = previewX + MessagePopupLayout.PADDING + MessagePopupLayout.AVATAR_SIZE + 4;
		graphics.text(this.font, "Preview", textX, previewY + 6, 0xFFFFFFFF, true);
		int rowY = previewY + MessagePopupLayout.PADDING + MessagePopupLayout.HEADER_HEIGHT + MessagePopupLayout.CONTENT_GAP;
		if (height > MessagePopupLayout.BOX_HEIGHT) {
			graphics.text(this.font, MessagePopupLayout.overflowLabel(2), textX, rowY, 0xFF888888, true);
			rowY += MessagePopupLayout.OVERFLOW_ROW_HEIGHT;
			String[] samples = {"Newest message", "Earlier message", "Oldest visible"};
			for (int i = 0; i < previewVisible; i++) {
				graphics.text(this.font, samples[Math.min(i, samples.length - 1)], textX, rowY, 0xFFCCEEFF, true);
				rowY += MessagePopupLayout.MESSAGE_ROW_HEIGHT;
			}
		}

		pose.popMatrix();
	}

	private void drawDropdown(
			GuiGraphicsExtractor graphics,
			Button button,
			int mouseX,
			int mouseY,
			String[] options
	) {
		int dx = button.getX();
		int dy = button.getY() + button.getHeight();
		int h = options.length * 22;
		graphics.fill(dx, dy, dx + 240, dy + h, 0xEE101820);
		for (int i = 0; i < options.length; i++) {
			int oy = dy + i * 22;
			boolean hover = mouseX >= dx && mouseX < dx + 240 && mouseY >= oy && mouseY < oy + 22;
			if (hover) {
				graphics.fill(dx, oy, dx + 240, oy + 22, 0x5533AADD);
			}
			graphics.text(this.font, options[i], dx + 8, oy + 6, 0xFFFFFFFF, false);
		}
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (colorPicker != null) {
			if (colorPicker.mouseClicked(event)) {
				return true;
			}
			if (event.button() == 0 && !colorPicker.contains(event.x(), event.y())) {
				colorPicker = null;
				return true;
			}
			return true;
		}

		int cx = this.width / 2;
		int swatchY = swatchBaseY - (int) Math.round(scroll);
		if (event.button() == 0
				&& swatchY >= VIEW_TOP && swatchY + SWATCH_SIZE <= this.height
				&& event.x() >= cx + 70 && event.x() < cx + 70 + SWATCH_SIZE
				&& event.y() >= swatchY && event.y() < swatchY + SWATCH_SIZE) {
			int rgb = MessagePopupLayout.parseRgb(BlobcraftConfig.get().messagePopupColor);
			colorPicker = new ColorPickerPanel(rgb, this::onPickerColor);
			colorPicker.setPosition(
					Math.min(cx + 70 - ColorPickerPanel.WIDTH + SWATCH_SIZE, this.width - ColorPickerPanel.WIDTH - 8),
					Math.min(swatchY + SWATCH_SIZE + 4, this.height - ColorPickerPanel.HEIGHT - 8)
			);
			closeDropdowns();
			return true;
		}

		if (styleDropdownOpen && event.button() == 0) {
			int dx = styleButton.getX();
			int dy = styleButton.getY() + styleButton.getHeight();
			if (event.x() >= dx && event.x() < dx + 240 && event.y() >= dy && event.y() < dy + 22) {
				selectStyle("linear");
				return true;
			}
			if (event.x() >= dx && event.x() < dx + 240 && event.y() >= dy + 22 && event.y() < dy + 44) {
				selectStyle("smooth");
				return true;
			}
			styleDropdownOpen = false;
		}

		if (appearanceDropdownOpen && event.button() == 0) {
			int dx = appearanceButton.getX();
			int dy = appearanceButton.getY() + appearanceButton.getHeight();
			if (event.x() >= dx && event.x() < dx + 240) {
				if (event.y() >= dy && event.y() < dy + 22) {
					selectAppearance(MessagePopupLayout.MessageAppearance.FADE);
					return true;
				}
				if (event.y() >= dy + 22 && event.y() < dy + 44) {
					selectAppearance(MessagePopupLayout.MessageAppearance.APPEAR);
					return true;
				}
				if (event.y() >= dy + 44 && event.y() < dy + 66) {
					selectAppearance(MessagePopupLayout.MessageAppearance.SLIDE_BOTTOM);
					return true;
				}
			}
			appearanceDropdownOpen = false;
		}

		if (dismissalDropdownOpen && event.button() == 0) {
			int dx = dismissalButton.getX();
			int dy = dismissalButton.getY() + dismissalButton.getHeight();
			if (event.x() >= dx && event.x() < dx + 240) {
				if (event.y() >= dy && event.y() < dy + 22) {
					selectDismissal(MessagePopupLayout.DismissalStyle.DISAPPEAR);
					return true;
				}
				if (event.y() >= dy + 22 && event.y() < dy + 44) {
					selectDismissal(MessagePopupLayout.DismissalStyle.FADE);
					return true;
				}
				if (event.y() >= dy + 44 && event.y() < dy + 66) {
					selectDismissal(MessagePopupLayout.DismissalStyle.SLIDE);
					return true;
				}
			}
			dismissalDropdownOpen = false;
		}

		return super.mouseClicked(event, doubleClick);
	}

	private void onPickerColor(int rgb) {
		String hex = MessagePopupLayout.formatHex(rgb);
		BlobcraftConfig.get().messagePopupColor = hex;
		if (hexBox != null) {
			hexBox.setResponder(value -> {
			});
			hexBox.setValue("#" + hex);
			hexBox.setResponder(this::onHexTyped);
		}
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (colorPicker != null && colorPicker.mouseDragged(event)) {
			return true;
		}
		return super.mouseDragged(event, dx, dy);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (colorPicker != null && colorPicker.mouseReleased(event)) {
			return true;
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (colorPicker != null && event.isEscape()) {
			colorPicker = null;
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public void onClose() {
		// Persist on any exit path (Done button or Escape).
		persistFields();
		this.minecraft.gui.setScreen(this.parent);
	}

	private final class OpacitySlider extends AbstractSliderButton {
		OpacitySlider(int x, int y, int width, int height, double value) {
			super(x, y, width, height, Component.empty(), value);
			updateMessage();
		}

		float opacity() {
			return (float) this.value;
		}

		@Override
		protected void updateMessage() {
			int percent = (int) Math.round(this.value * 100.0);
			setMessage(Component.literal("Popup Opacity: " + percent + "%"));
		}

		@Override
		protected void applyValue() {
			BlobcraftConfig.get().messagePopupOpacity = (float) this.value;
		}
	}

	private final class LobbyOpacitySlider extends AbstractSliderButton {
		private final boolean openMode;

		LobbyOpacitySlider(int x, int y, int width, int height, boolean openMode, double value) {
			super(x, y, width, height, Component.empty(), value);
			this.openMode = openMode;
			updateMessage();
		}

		float opacity() {
			return (float) this.value;
		}

		@Override
		protected void updateMessage() {
			String label = openMode ? "Open Opacity" : "Closed Opacity";
			int percent = (int) Math.round(this.value * 100.0);
			setMessage(Component.literal(label + ": " + percent + "%"));
		}

		@Override
		protected void applyValue() {
			BlobcraftConfig cfg = BlobcraftConfig.get();
			if (openMode) {
				cfg.lobbyChatOpenOpacity = (float) this.value;
			} else {
				cfg.lobbyChatClosedOpacity = (float) this.value;
			}
		}
	}
}
