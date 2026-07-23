package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.config.BlobcraftConfig;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * Dimmed placement screen: drag the holographic message-popup box and optional entry handle.
 * Left/right edges resize width. Enter saves; Esc cancels; Space toggles animation.
 * <p>
 * While dragging: Control snaps to the other object; Shift snaps to screen-center guides.
 * Control wins if both are held. Modifiers are sampled live every frame, so they can be
 * pressed or released mid-drag.
 */
public class MessagePopupPositionScreen extends Screen {
	private static final int DIM_ARGB = 0x99000000;
	private static final int HINT_ARGB = 0xFFFFFFFF;
	private static final int HINT_DIM_ARGB = 0xFFAAAAAA;
	private static final int HINT_ACTIVE_ARGB = 0xFF55FF55;
	private static final int HANDLE_FILL = 0xFFFFEE55;
	private static final int HANDLE_BORDER = 0xFFFFFFFF;
	private static final int HANDLE_HOVER = 0xFFFFFF88;
	private static final int GUIDE_ARGB = 0xAA55FF55;
	private static final int RESET_W = 110;
	private static final int RESET_H = 18;

	/** Corner grab square size (with a little slop in hit tests). */
	private static final int CORNER_GRAB = 6;

	private final Screen parent;
	private int boxX;
	private int boxY;
	private int boxWidth;
	/** Uniform scale factor; corner-dragging changes this, keeping proportions. */
	private float boxScale = 1f;
	private boolean draggingBox;
	private boolean draggingHandle;
	private boolean resizingLeft;
	private boolean resizingRight;
	/** Corner being scale-dragged: 0=TL, 1=TR, 2=BL, 3=BR, or -1. */
	private int resizingCorner = -1;
	/** Fixed opposite-corner anchor captured when a corner drag starts. */
	private int cornerAnchorX;
	private int cornerAnchorY;
	private int grabOffsetX;
	private int grabOffsetY;
	private boolean animationEnabled;
	private MessagePopupLayout.Edge entryEdge;
	private float entryFraction;

	private final MessagePopupLayout.AxisSnap boxSnapX = new MessagePopupLayout.AxisSnap();
	private final MessagePopupLayout.AxisSnap boxSnapY = new MessagePopupLayout.AxisSnap();
	private final MessagePopupLayout.AxisSnap handleSnap = new MessagePopupLayout.AxisSnap();
	private final MessagePopupLayout.AxisSnap voiceSnapX = new MessagePopupLayout.AxisSnap();
	private final MessagePopupLayout.AxisSnap voiceSnapY = new MessagePopupLayout.AxisSnap();

	/** Vertical guide line x, or null when no snap is active on that axis. */
	private Float guideVerticalX;
	/** Horizontal guide line y, or null when no snap is active on that axis. */
	private Float guideHorizontalY;

	/** True right after grabbing, until the (possibly warped) cursor reports a move. */
	private boolean awaitingFirstMove;
	private boolean cursorHidden;

	// Voice overlay preview (white holographic box; no horizontal resize).
	private int voiceX;
	private int voiceY;
	private float voiceScale = 1f;
	private int voiceMaxHeight = VoiceOverlayLayout.DEFAULT_MAX_HEIGHT;
	private VoiceOverlayLayout.Align voiceAlign = VoiceOverlayLayout.Align.LEFT;
	private boolean draggingVoice;
	private boolean resizingVoiceBottom;
	private int voiceResizingCorner = -1;
	private int voiceCornerAnchorX;
	private int voiceCornerAnchorY;
	private int voiceGrabOffsetX;
	private int voiceGrabOffsetY;
	/** Which object was last interacted with — drives the alignment dropdown. */
	private boolean voiceSelected = true;

	// Lobby chat preview (green holographic box; independent width/height edge resize).
	private int lobbyX;
	private int lobbyY;
	private float lobbyScale = 1f;
	private int lobbyWidth = LobbyChatLayout.DEFAULT_WIDTH;
	private int lobbyHeight = LobbyChatLayout.DEFAULT_HEIGHT;
	private boolean draggingLobby;
	private boolean resizingLobbyLeft;
	private boolean resizingLobbyRight;
	private boolean resizingLobbyBottom;
	private int lobbyResizingCorner = -1;
	private int lobbyCornerAnchorX;
	private int lobbyCornerAnchorY;
	private int lobbyGrabOffsetX;
	private int lobbyGrabOffsetY;
	private final MessagePopupLayout.AxisSnap lobbySnapX = new MessagePopupLayout.AxisSnap();
	private final MessagePopupLayout.AxisSnap lobbySnapY = new MessagePopupLayout.AxisSnap();

	public MessagePopupPositionScreen(Screen parent) {
		super(Component.literal("Message Popup Position"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		BlobcraftConfig config = BlobcraftConfig.get();
		this.boxWidth = MessagePopupLayout.clampBoxWidth(config.messagePopupWidth);
		this.boxScale = MessagePopupLayout.clampBoxScale(config.messagePopupScale);
		this.boxX = MessagePopupLayout.pixelX(this.width, config.messagePopupX, scaledW());
		this.boxY = MessagePopupLayout.pixelY(this.height, config.messagePopupY, scaledH());
		this.animationEnabled = config.messagePopupAnimationEnabled;
		this.entryEdge = MessagePopupLayout.parseEdge(config.messagePopupEntryEdge);
		this.entryFraction = MessagePopupLayout.clamp01(config.messagePopupEntryFraction);
		this.voiceScale = VoiceOverlayLayout.clampScale(config.voiceOverlayScale);
		this.voiceMaxHeight = VoiceOverlayLayout.clampMaxHeight(config.voiceOverlayMaxHeight);
		this.voiceAlign = VoiceOverlayLayout.Align.parse(config.voiceOverlayAlign);
		this.voiceX = VoiceOverlayLayout.pixelX(this.width, config.voiceOverlayX, voiceScaledW());
		this.voiceY = VoiceOverlayLayout.pixelY(this.height, config.voiceOverlayY, voiceScaledH());
		LobbyChatLayout.applyDefaults(config);
		this.lobbyScale = LobbyChatLayout.clampScale(config.lobbyChatScale);
		this.lobbyWidth = LobbyChatLayout.clampWidth(config.lobbyChatWidth);
		this.lobbyHeight = LobbyChatLayout.clampHeight(config.lobbyChatHeight);
		this.lobbyX = LobbyChatLayout.pixelX(this.width, config.lobbyChatX, lobbyScaledW());
		this.lobbyY = LobbyChatLayout.pixelY(this.height, config.lobbyChatY, lobbyScaledH());
		this.draggingBox = false;
		this.draggingHandle = false;
		this.resizingLeft = false;
		this.resizingRight = false;
		this.resizingCorner = -1;
		this.draggingVoice = false;
		this.resizingVoiceBottom = false;
		this.voiceResizingCorner = -1;
		this.draggingLobby = false;
		this.resizingLobbyLeft = false;
		this.resizingLobbyRight = false;
		this.resizingLobbyBottom = false;
		this.lobbyResizingCorner = -1;
		this.awaitingFirstMove = false;
		clearSnapsAndGuides();
	}

	private int lobbyScaledW() {
		return LobbyChatLayout.scaledW(lobbyScale, lobbyWidth);
	}

	private int lobbyScaledH() {
		return LobbyChatLayout.scaledH(lobbyScale, lobbyHeight);
	}

	private boolean lobbyInteracting() {
		return draggingLobby || resizingLobbyLeft || resizingLobbyRight
				|| resizingLobbyBottom || lobbyResizingCorner >= 0;
	}

	private int voiceScaledW() {
		return VoiceOverlayLayout.scaledLayoutWidth(voiceScale);
	}

	private int voiceScaledH() {
		return VoiceOverlayLayout.scaledMaxHeight(voiceScale, voiceMaxHeight);
	}

	/** On-screen (scaled) footprint width. */
	private int scaledW() {
		return Math.round(boxWidth * boxScale);
	}

	/** On-screen (scaled) footprint height. */
	private int scaledH() {
		return Math.round(MessagePopupLayout.BOX_HEIGHT * boxScale);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		if ((draggingBox || draggingHandle || resizingLeft || resizingRight || resizingCorner >= 0
				|| draggingVoice || resizingVoiceBottom || voiceResizingCorner >= 0
				|| lobbyInteracting())
				&& !awaitingFirstMove) {
			updateDrag(mouseX, mouseY);
		}

		graphics.fill(0, 0, this.width, this.height, DIM_ARGB);

		if (guideVerticalX != null) {
			int gx = Math.round(guideVerticalX);
			graphics.fill(gx, 0, gx + 1, this.height, GUIDE_ARGB);
		}
		if (guideHorizontalY != null) {
			int gy = Math.round(guideHorizontalY);
			graphics.fill(0, gy, this.width, gy + 1, GUIDE_ARGB);
		}

		int sw = scaledW();
		int sh = scaledH();
		boolean hoverBox = mouseOverBox(mouseX, mouseY)
				|| draggingBox || resizingLeft || resizingRight || resizingCorner >= 0;
		MessagePopupLayout.drawHolographicBox(graphics, boxX, boxY, sw, sh, hoverBox);

		// Resize edge indicators
		int edge = MessagePopupLayout.RESIZE_EDGE;
		boolean hoverLeft = mouseOverLeftEdge(mouseX, mouseY) || resizingLeft;
		boolean hoverRight = mouseOverRightEdge(mouseX, mouseY) || resizingRight;
		graphics.fill(boxX, boxY, boxX + edge, boxY + sh,
				hoverLeft ? 0xAAFFFF88 : 0x66FFFFFF);
		graphics.fill(boxX + sw - edge, boxY, boxX + sw, boxY + sh,
				hoverRight ? 0xAAFFFF88 : 0x66FFFFFF);

		// Corner scale handles
		int hoverCorner = resizingCorner >= 0 ? resizingCorner : cornerAt(mouseX, mouseY);
		int cs = CORNER_GRAB;
		int[][] corners = {
				{boxX, boxY},
				{boxX + sw - cs, boxY},
				{boxX, boxY + sh - cs},
				{boxX + sw - cs, boxY + sh - cs}
		};
		for (int i = 0; i < corners.length; i++) {
			int fill = i == hoverCorner ? 0xEEFFEE55 : 0x99FFEE55;
			graphics.fill(corners[i][0], corners[i][1],
					corners[i][0] + cs, corners[i][1] + cs, fill);
		}

		// Preview content scales with the box: same layout, bigger/smaller glyphs.
		var pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(boxX, boxY);
		pose.scale(boxScale, boxScale);
		pose.translate(-boxX, -boxY);
		int avatarX = boxX + MessagePopupLayout.PADDING;
		int avatarY = boxY + MessagePopupLayout.PADDING;
		MessagePopupLayout.drawPlaceholderAvatar(graphics, avatarX, avatarY, 0L, "You");
		int textX = avatarX + MessagePopupLayout.AVATAR_SIZE + 4;
		int textMax = Math.max(8, boxX + boxWidth - MessagePopupLayout.PADDING - textX);
		graphics.text(this.font, ellipsize("Username", textMax), textX, boxY + 6, 0xFFFFFFFF, true);
		graphics.text(this.font, ellipsize("Message preview…", textMax), textX, boxY + 18, 0xFFCCEEFF, true);
		pose.popMatrix();

		if (hoverCorner >= 0) {
			String scaleLabel = String.format("Scale ×%.2f", boxScale);
			int labelX = boxX + sw / 2 - this.font.width(scaleLabel) / 2;
			int labelY = boxY + sh + 6 <= this.height - 12 ? boxY + sh + 6 : boxY - 14;
			graphics.text(this.font, scaleLabel, labelX, labelY, 0xFFFFEE88, true);
		}

		if (animationEnabled) {
			int[] handle = MessagePopupLayout.entryHandleBounds(this.width, this.height, entryEdge, entryFraction);
			boolean hoverHandle = mouseOverHandle(mouseX, mouseY) || draggingHandle;
			drawHandle(graphics, handle[0], handle[1], handle[2], handle[3], hoverHandle);
		}

		// Voice overlay preview — white holographic panel with live example rows.
		int vw = voiceScaledW();
		int vh = voiceScaledH();
		boolean hoverVoice = mouseOverVoice(mouseX, mouseY) || draggingVoice
				|| resizingVoiceBottom || voiceResizingCorner >= 0;
		MessagePopupLayout.drawHolographicBox(graphics, voiceX, voiceY, vw, vh, hoverVoice, 1f, 0xFFFFFF);
		graphics.text(this.font, "Voice Call", voiceX + 4, voiceY - 12, 0xFFFFFFFF, true);
		var voicePose = graphics.pose();
		voicePose.pushMatrix();
		voicePose.translate(voiceX, voiceY);
		voicePose.scale(voiceScale, voiceScale);
		voicePose.translate(-voiceX, -voiceY);
		drawVoicePreviewRows(graphics, voiceX, voiceY, VoiceOverlayLayout.LAYOUT_WIDTH, voiceMaxHeight);
		voicePose.popMatrix();
		int voiceHoverCorner = voiceResizingCorner >= 0 ? voiceResizingCorner : voiceCornerAt(mouseX, mouseY);
		int[][] voiceCorners = {
				{voiceX, voiceY},
				{voiceX + vw - CORNER_GRAB, voiceY},
				{voiceX, voiceY + vh - CORNER_GRAB},
				{voiceX + vw - CORNER_GRAB, voiceY + vh - CORNER_GRAB}
		};
		for (int i = 0; i < voiceCorners.length; i++) {
			int fill = i == voiceHoverCorner ? 0xEEFFEE55 : 0x99FFEE55;
			graphics.fill(voiceCorners[i][0], voiceCorners[i][1],
					voiceCorners[i][0] + CORNER_GRAB, voiceCorners[i][1] + CORNER_GRAB, fill);
		}
		boolean hoverVoiceBottom = mouseOverVoiceBottom(mouseX, mouseY) || resizingVoiceBottom;
		graphics.fill(voiceX, voiceY + vh - MessagePopupLayout.RESIZE_EDGE, voiceX + vw, voiceY + vh,
				hoverVoiceBottom ? 0xAAFFFF88 : 0x66FFFFFF);

		drawLobbyPreview(graphics, mouseX, mouseY);

		if (voiceSelected) {
			drawAlignDropdown(graphics, mouseX, mouseY);
		}

		boolean hoverReset = mouseOverReset(mouseX, mouseY);
		int[] reset = resetBounds();
		MessagePopupLayout.drawHolographicBox(
				graphics, reset[0], reset[1], reset[2], reset[3], hoverReset);
		String resetLabel = "Reset All";
		graphics.text(
				this.font,
				resetLabel,
				reset[0] + (reset[2] - this.font.width(resetLabel)) / 2,
				reset[1] + (reset[3] - 8) / 2,
				0xFFFFFFFF,
				true
		);

		String hint = "Enter confirms  ·  Message/Lobby: edges+corners  ·  Voice: height/corners/align";
		String animHint = "Press Space to toggle animation: " + (animationEnabled ? "ON" : "OFF");
		graphics.text(
				this.font,
				hint,
				this.width / 2 - this.font.width(hint) / 2,
				this.height - 52,
				HINT_ARGB,
				true
		);
		graphics.text(
				this.font,
				animHint,
				this.width / 2 - this.font.width(animHint) / 2,
				this.height - 38,
				0xFFCCEEFF,
				true
		);

		String ctrlPart = "Ctrl: align to each other";
		String sepPart = "  |  ";
		String shiftPart = "Shift: snap to screen center";
		int totalWidth = this.font.width(ctrlPart) + this.font.width(sepPart) + this.font.width(shiftPart);
		int snapX = this.width / 2 - totalWidth / 2;
		int snapY = this.height - 24;
		graphics.text(this.font, ctrlPart, snapX, snapY, isControlHeld() ? HINT_ACTIVE_ARGB : HINT_DIM_ARGB, true);
		snapX += this.font.width(ctrlPart);
		graphics.text(this.font, sepPart, snapX, snapY, HINT_DIM_ARGB, true);
		snapX += this.font.width(sepPart);
		graphics.text(this.font, shiftPart, snapX, snapY, isShiftHeld() ? HINT_ACTIVE_ARGB : HINT_DIM_ARGB, true);
	}

	private String ellipsize(String text, int maxWidth) {
		if (this.font.width(text) <= maxWidth) {
			return text;
		}
		return this.font.plainSubstrByWidth(text, Math.max(0, maxWidth - this.font.width("…"))) + "…";
	}

	private static void drawHandle(GuiGraphicsExtractor graphics, int x, int y, int w, int h, boolean highlight) {
		int fill = highlight ? HANDLE_HOVER : HANDLE_FILL;
		graphics.fill(x - 1, y - 1, x + w + 1, y + h + 1, HANDLE_BORDER);
		graphics.fill(x, y, x + w, y + h, fill);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (event.button() != 0) {
			return super.mouseClicked(event, doubleClick);
		}
		clearSnapsAndGuides();
		if (voiceSelected && hitAlignOption(event.x(), event.y()) >= 0) {
			int opt = hitAlignOption(event.x(), event.y());
			voiceAlign = switch (opt) {
				case 1 -> VoiceOverlayLayout.Align.CENTER;
				case 2 -> VoiceOverlayLayout.Align.RIGHT;
				default -> VoiceOverlayLayout.Align.LEFT;
			};
			return true;
		}
		if (mouseOverReset(event.x(), event.y())) {
			float centerX = boxX + scaledW() * 0.5f;
			float centerY = boxY + scaledH() * 0.5f;
			boxWidth = MessagePopupLayout.DEFAULT_BOX_WIDTH;
			boxScale = 1f;
			boxX = MessagePopupLayout.clampX(this.width, Math.round(centerX - scaledW() * 0.5f), scaledW());
			boxY = MessagePopupLayout.clampY(this.height, Math.round(centerY - scaledH() * 0.5f), scaledH());
			float vcx = voiceX + voiceScaledW() * 0.5f;
			float vcy = voiceY + voiceScaledH() * 0.5f;
			voiceScale = 1f;
			voiceMaxHeight = VoiceOverlayLayout.DEFAULT_MAX_HEIGHT;
			voiceAlign = VoiceOverlayLayout.Align.LEFT;
			voiceX = VoiceOverlayLayout.clampX(this.width, Math.round(vcx - voiceScaledW() * 0.5f), voiceScaledW());
			voiceY = VoiceOverlayLayout.clampY(this.height, Math.round(vcy - voiceScaledH() * 0.5f), voiceScaledH());
			float lcx = lobbyX + lobbyScaledW() * 0.5f;
			float lcy = lobbyY + lobbyScaledH() * 0.5f;
			lobbyScale = 1f;
			lobbyWidth = LobbyChatLayout.DEFAULT_WIDTH;
			lobbyHeight = LobbyChatLayout.DEFAULT_HEIGHT;
			lobbyX = MessagePopupLayout.clampX(this.width, Math.round(lcx - lobbyScaledW() * 0.5f), lobbyScaledW());
			lobbyY = MessagePopupLayout.clampY(this.height, Math.round(lcy - lobbyScaledH() * 0.5f), lobbyScaledH());
			return true;
		}
		if (animationEnabled && mouseOverHandle(event.x(), event.y())) {
			draggingHandle = true;
			voiceSelected = false;
			beginGrab(
					MessagePopupLayout.handleCenterX(this.width, this.height, entryEdge, entryFraction),
					MessagePopupLayout.handleCenterY(this.width, this.height, entryEdge, entryFraction)
			);
			return true;
		}
		int voiceCorner = voiceCornerAt(event.x(), event.y());
		if (voiceCorner >= 0) {
			voiceSelected = true;
			voiceResizingCorner = voiceCorner;
			boolean leftCorner = voiceCorner == 0 || voiceCorner == 2;
			boolean topCorner = voiceCorner == 0 || voiceCorner == 1;
			voiceCornerAnchorX = leftCorner ? voiceX + voiceScaledW() : voiceX;
			voiceCornerAnchorY = topCorner ? voiceY + voiceScaledH() : voiceY;
			return true;
		}
		if (mouseOverVoiceBottom(event.x(), event.y())) {
			voiceSelected = true;
			resizingVoiceBottom = true;
			return true;
		}
		if (mouseOverVoice(event.x(), event.y())) {
			voiceSelected = true;
			draggingVoice = true;
			voiceGrabOffsetX = (int) event.x() - voiceX;
			voiceGrabOffsetY = (int) event.y() - voiceY;
			beginGrab(voiceX + voiceScaledW() * 0.5f, voiceY + voiceScaledH() * 0.5f);
			return true;
		}
		int lobbyCorner = lobbyCornerAt(event.x(), event.y());
		if (lobbyCorner >= 0) {
			voiceSelected = false;
			lobbyResizingCorner = lobbyCorner;
			boolean leftCorner = lobbyCorner == 0 || lobbyCorner == 2;
			boolean topCorner = lobbyCorner == 0 || lobbyCorner == 1;
			lobbyCornerAnchorX = leftCorner ? lobbyX + lobbyScaledW() : lobbyX;
			lobbyCornerAnchorY = topCorner ? lobbyY + lobbyScaledH() : lobbyY;
			return true;
		}
		if (mouseOverLobbyBottom(event.x(), event.y())) {
			voiceSelected = false;
			resizingLobbyBottom = true;
			return true;
		}
		if (mouseOverLobbyLeftEdge(event.x(), event.y())) {
			voiceSelected = false;
			resizingLobbyLeft = true;
			return true;
		}
		if (mouseOverLobbyRightEdge(event.x(), event.y())) {
			voiceSelected = false;
			resizingLobbyRight = true;
			return true;
		}
		if (mouseOverLobby(event.x(), event.y())) {
			voiceSelected = false;
			draggingLobby = true;
			// Cursor warps to the box center in beginGrab, so grab by the center.
			lobbyGrabOffsetX = lobbyScaledW() / 2;
			lobbyGrabOffsetY = lobbyScaledH() / 2;
			beginGrab(lobbyX + lobbyScaledW() * 0.5f, lobbyY + lobbyScaledH() * 0.5f);
			return true;
		}
		int corner = cornerAt(event.x(), event.y());
		if (corner >= 0) {
			voiceSelected = false;
			resizingCorner = corner;
			boolean leftCorner = corner == 0 || corner == 2;
			boolean topCorner = corner == 0 || corner == 1;
			cornerAnchorX = leftCorner ? boxX + scaledW() : boxX;
			cornerAnchorY = topCorner ? boxY + scaledH() : boxY;
			return true;
		}
		if (mouseOverLeftEdge(event.x(), event.y())) {
			voiceSelected = false;
			resizingLeft = true;
			return true;
		}
		if (mouseOverRightEdge(event.x(), event.y())) {
			voiceSelected = false;
			resizingRight = true;
			return true;
		}
		if (mouseOverBox(event.x(), event.y())) {
			voiceSelected = false;
			draggingBox = true;
			grabOffsetX = scaledW() / 2;
			grabOffsetY = scaledH() / 2;
			beginGrab(
					MessagePopupLayout.boxCenterX(boxX, scaledW()),
					MessagePopupLayout.boxCenterY(boxY, scaledH())
			);
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public void mouseMoved(double mouseX, double mouseY) {
		awaitingFirstMove = false;
		super.mouseMoved(mouseX, mouseY);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if ((draggingBox || draggingHandle || resizingLeft || resizingRight || resizingCorner >= 0
				|| draggingVoice || resizingVoiceBottom || voiceResizingCorner >= 0
				|| lobbyInteracting())
				&& event.button() == 0) {
			awaitingFirstMove = false;
			updateDrag(event.x(), event.y());
			return true;
		}
		return super.mouseDragged(event, dx, dy);
	}

	/**
	 * Applies the drag with current cursor position and live modifier state.
	 * Also refreshes the visual guide lines.
	 */
	private void updateDrag(double mouseX, double mouseY) {
		boolean control = isControlHeld();
		boolean shift = isShiftHeld() && !control;
		guideVerticalX = null;
		guideHorizontalY = null;

		if (lobbyResizingCorner >= 0) {
			scaleLobby(mouseX, mouseY);
			return;
		}
		if (resizingLobbyBottom) {
			int minH = Math.round(70 * lobbyScale);
			int h = Math.max(minH, (int) mouseY - lobbyY);
			lobbyHeight = LobbyChatLayout.clampHeight(Math.round(h / lobbyScale));
			lobbyY = MessagePopupLayout.clampY(this.height, lobbyY, lobbyScaledH());
			return;
		}
		if (resizingLobbyLeft || resizingLobbyRight) {
			resizeLobby(mouseX);
			return;
		}
		if (draggingLobby) {
			dragLobby(mouseX, mouseY, control, shift);
			return;
		}
		if (voiceResizingCorner >= 0) {
			scaleVoice(mouseX, mouseY);
			return;
		}
		if (resizingVoiceBottom) {
			int h = Math.max(VoiceOverlayLayout.scaledMaxHeight(voiceScale, VoiceOverlayLayout.MIN_MAX_HEIGHT),
					(int) mouseY - voiceY);
			voiceMaxHeight = VoiceOverlayLayout.clampMaxHeight(Math.round(h / voiceScale));
			voiceY = VoiceOverlayLayout.clampY(this.height, voiceY, voiceScaledH());
			return;
		}
		if (draggingVoice) {
			dragVoice(mouseX, mouseY, control, shift);
			return;
		}
		if (resizingCorner >= 0) {
			scaleBox(mouseX, mouseY);
			return;
		}
		if (resizingLeft || resizingRight) {
			resizeBox(mouseX);
			return;
		}
		if (draggingHandle) {
			dragHandle(mouseX, mouseY, control, shift);
		} else if (draggingBox) {
			dragBox(mouseX, mouseY, control, shift);
		}
	}

	private void scaleLobby(double mouseX, double mouseY) {
		boolean leftCorner = lobbyResizingCorner == 0 || lobbyResizingCorner == 2;
		boolean topCorner = lobbyResizingCorner == 0 || lobbyResizingCorner == 1;
		float sx = (float) Math.abs(mouseX - lobbyCornerAnchorX) / Math.max(1, lobbyWidth);
		float sy = (float) Math.abs(mouseY - lobbyCornerAnchorY) / Math.max(1, lobbyHeight);
		float proposed = Math.max(sx, sy);
		int availX = leftCorner ? lobbyCornerAnchorX : this.width - lobbyCornerAnchorX;
		int availY = topCorner ? lobbyCornerAnchorY : this.height - lobbyCornerAnchorY;
		proposed = Math.min(proposed, availX / (float) Math.max(1, lobbyWidth));
		proposed = Math.min(proposed, availY / (float) Math.max(1, lobbyHeight));
		lobbyScale = LobbyChatLayout.clampScale(proposed);
		lobbyX = leftCorner ? lobbyCornerAnchorX - lobbyScaledW() : lobbyCornerAnchorX;
		lobbyY = topCorner ? lobbyCornerAnchorY - lobbyScaledH() : lobbyCornerAnchorY;
		lobbyX = MessagePopupLayout.clampX(this.width, lobbyX, lobbyScaledW());
		lobbyY = MessagePopupLayout.clampY(this.height, lobbyY, lobbyScaledH());
	}

	private void resizeLobby(double mouseX) {
		int minW = Math.round(140 * lobbyScale);
		if (resizingLobbyRight) {
			int right = Math.clamp((int) mouseX, lobbyX + minW, this.width);
			lobbyWidth = LobbyChatLayout.clampWidth(Math.round((right - lobbyX) / lobbyScale));
			lobbyX = MessagePopupLayout.clampX(this.width, lobbyX, lobbyScaledW());
			return;
		}
		int right = lobbyX + lobbyScaledW();
		int left = Math.clamp((int) mouseX, 0, right - minW);
		lobbyWidth = LobbyChatLayout.clampWidth(Math.round((right - left) / lobbyScale));
		lobbyX = MessagePopupLayout.clampX(this.width, right - lobbyScaledW(), lobbyScaledW());
	}

	private void dragLobby(double mouseX, double mouseY, boolean control, boolean shift) {
		int lw = lobbyScaledW();
		int lh = lobbyScaledH();
		int proposedX = MessagePopupLayout.clampX(this.width, (int) mouseX - lobbyGrabOffsetX, lw);
		int proposedY = MessagePopupLayout.clampY(this.height, (int) mouseY - lobbyGrabOffsetY, lh);
		float proposedCenterX = proposedX + lw * 0.5f;
		float proposedCenterY = proposedY + lh * 0.5f;
		if (control) {
			float msgCx = MessagePopupLayout.boxCenterX(boxX, scaledW());
			float msgCy = MessagePopupLayout.boxCenterY(boxY, scaledH());
			float cx = lobbySnapX.apply(proposedCenterX, msgCx);
			float cy = lobbySnapY.apply(proposedCenterY, msgCy);
			lobbyX = MessagePopupLayout.clampX(this.width, Math.round(cx - lw * 0.5f), lw);
			lobbyY = MessagePopupLayout.clampY(this.height, Math.round(cy - lh * 0.5f), lh);
			if (lobbySnapX.active()) {
				guideVerticalX = msgCx;
			}
			if (lobbySnapY.active()) {
				guideHorizontalY = msgCy;
			}
			return;
		}
		if (shift) {
			float centerGuideX = this.width * 0.5f;
			float centerGuideY = this.height * 0.5f;
			float cx = lobbySnapX.apply(proposedCenterX, centerGuideX);
			float cy = lobbySnapY.apply(proposedCenterY, centerGuideY);
			lobbyX = MessagePopupLayout.clampX(this.width, Math.round(cx - lw * 0.5f), lw);
			lobbyY = MessagePopupLayout.clampY(this.height, Math.round(cy - lh * 0.5f), lh);
			if (lobbySnapX.active()) {
				guideVerticalX = centerGuideX;
			}
			if (lobbySnapY.active()) {
				guideHorizontalY = centerGuideY;
			}
			return;
		}
		lobbySnapX.clear();
		lobbySnapY.clear();
		lobbyX = proposedX;
		lobbyY = proposedY;
	}

	private void scaleVoice(double mouseX, double mouseY) {
		boolean leftCorner = voiceResizingCorner == 0 || voiceResizingCorner == 2;
		boolean topCorner = voiceResizingCorner == 0 || voiceResizingCorner == 1;
		float sx = (float) Math.abs(mouseX - voiceCornerAnchorX) / VoiceOverlayLayout.LAYOUT_WIDTH;
		float sy = (float) Math.abs(mouseY - voiceCornerAnchorY) / Math.max(1, voiceMaxHeight);
		float proposed = Math.max(sx, sy);
		int availX = leftCorner ? voiceCornerAnchorX : this.width - voiceCornerAnchorX;
		int availY = topCorner ? voiceCornerAnchorY : this.height - voiceCornerAnchorY;
		proposed = Math.min(proposed, availX / (float) VoiceOverlayLayout.LAYOUT_WIDTH);
		proposed = Math.min(proposed, availY / (float) Math.max(1, voiceMaxHeight));
		voiceScale = VoiceOverlayLayout.clampScale(proposed);
		voiceX = leftCorner ? voiceCornerAnchorX - voiceScaledW() : voiceCornerAnchorX;
		voiceY = topCorner ? voiceCornerAnchorY - voiceScaledH() : voiceCornerAnchorY;
		voiceX = VoiceOverlayLayout.clampX(this.width, voiceX, voiceScaledW());
		voiceY = VoiceOverlayLayout.clampY(this.height, voiceY, voiceScaledH());
	}

	private void dragVoice(double mouseX, double mouseY, boolean control, boolean shift) {
		int vw = voiceScaledW();
		int vh = voiceScaledH();
		int proposedX = VoiceOverlayLayout.clampX(this.width, (int) mouseX - voiceGrabOffsetX, vw);
		int proposedY = VoiceOverlayLayout.clampY(this.height, (int) mouseY - voiceGrabOffsetY, vh);
		float proposedCenterX = proposedX + vw * 0.5f;
		float proposedCenterY = proposedY + vh * 0.5f;
		if (control) {
			float msgCx = MessagePopupLayout.boxCenterX(boxX, scaledW());
			float msgCy = MessagePopupLayout.boxCenterY(boxY, scaledH());
			float cx = voiceSnapX.apply(proposedCenterX, msgCx);
			float cy = voiceSnapY.apply(proposedCenterY, msgCy);
			voiceX = VoiceOverlayLayout.clampX(this.width, Math.round(cx - vw * 0.5f), vw);
			voiceY = VoiceOverlayLayout.clampY(this.height, Math.round(cy - vh * 0.5f), vh);
			if (voiceSnapX.active()) {
				guideVerticalX = msgCx;
			}
			if (voiceSnapY.active()) {
				guideHorizontalY = msgCy;
			}
			return;
		}
		if (shift) {
			float centerGuideX = this.width * 0.5f;
			float centerGuideY = this.height * 0.5f;
			float cx = voiceSnapX.apply(proposedCenterX, centerGuideX);
			float cy = voiceSnapY.apply(proposedCenterY, centerGuideY);
			voiceX = VoiceOverlayLayout.clampX(this.width, Math.round(cx - vw * 0.5f), vw);
			voiceY = VoiceOverlayLayout.clampY(this.height, Math.round(cy - vh * 0.5f), vh);
			if (voiceSnapX.active()) {
				guideVerticalX = centerGuideX;
			}
			if (voiceSnapY.active()) {
				guideHorizontalY = centerGuideY;
			}
			return;
		}
		voiceSnapX.clear();
		voiceSnapY.clear();
		voiceX = proposedX;
		voiceY = proposedY;
	}

	private void resizeBox(double mouseX) {
		int minW = Math.round(MessagePopupLayout.MIN_BOX_WIDTH * boxScale);
		if (resizingRight) {
			int right = Math.clamp((int) mouseX, boxX + minW, this.width);
			boxWidth = MessagePopupLayout.clampBoxWidth(Math.round((right - boxX) / boxScale));
			boxX = MessagePopupLayout.clampX(this.width, boxX, scaledW());
			return;
		}
		int right = boxX + scaledW();
		int left = Math.clamp((int) mouseX, 0, right - minW);
		boxWidth = MessagePopupLayout.clampBoxWidth(Math.round((right - left) / boxScale));
		boxX = MessagePopupLayout.clampX(this.width, right - scaledW(), scaledW());
	}

	/**
	 * Corner drag: uniform scaling anchored at the opposite corner. Keeps the box's
	 * proportions and adjusts the scale factor that sizes text and images.
	 */
	private void scaleBox(double mouseX, double mouseY) {
		boolean leftCorner = resizingCorner == 0 || resizingCorner == 2;
		boolean topCorner = resizingCorner == 0 || resizingCorner == 1;
		float sx = (float) Math.abs(mouseX - cornerAnchorX) / boxWidth;
		float sy = (float) Math.abs(mouseY - cornerAnchorY) / MessagePopupLayout.BOX_HEIGHT;
		float proposed = Math.max(sx, sy);
		// Keep the footprint on-screen relative to the fixed anchor.
		int availX = leftCorner ? cornerAnchorX : this.width - cornerAnchorX;
		int availY = topCorner ? cornerAnchorY : this.height - cornerAnchorY;
		proposed = Math.min(proposed, availX / (float) boxWidth);
		proposed = Math.min(proposed, availY / (float) MessagePopupLayout.BOX_HEIGHT);
		boxScale = Math.clamp(proposed, MessagePopupLayout.MIN_BOX_SCALE, MessagePopupLayout.MAX_BOX_SCALE);
		boxX = leftCorner ? cornerAnchorX - scaledW() : cornerAnchorX;
		boxY = topCorner ? cornerAnchorY - scaledH() : cornerAnchorY;
		boxX = MessagePopupLayout.clampX(this.width, boxX, scaledW());
		boxY = MessagePopupLayout.clampY(this.height, boxY, scaledH());
	}

	private void dragHandle(double mouseX, double mouseY, boolean control, boolean shift) {
		MessagePopupLayout.EdgePlacement placement =
				MessagePopupLayout.projectToNearestEdge(this.width, this.height, mouseX, mouseY);
		entryEdge = placement.edge();

		float proposedCenter = MessagePopupLayout.handleCenterFromMouse(
				this.width, this.height, entryEdge, mouseX, mouseY);

		if (!control && !shift) {
			handleSnap.clear();
			entryFraction = MessagePopupLayout.fractionFromHandleCenter(
					this.width, this.height, entryEdge, proposedCenter);
			return;
		}

		float guideCenter;
		if (control) {
			guideCenter = MessagePopupLayout.isVerticalEdge(entryEdge)
					? MessagePopupLayout.boxCenterY(boxY, scaledH())
					: MessagePopupLayout.boxCenterX(boxX, scaledW());
		} else {
			guideCenter = MessagePopupLayout.isVerticalEdge(entryEdge)
					? this.height * 0.5f
					: this.width * 0.5f;
		}

		float snappedCenter = handleSnap.apply(proposedCenter, guideCenter);
		entryFraction = MessagePopupLayout.fractionFromHandleCenter(
				this.width, this.height, entryEdge, snappedCenter);

		if (handleSnap.active()) {
			if (MessagePopupLayout.isVerticalEdge(entryEdge)) {
				guideHorizontalY = guideCenter;
			} else {
				guideVerticalX = guideCenter;
			}
		}
	}

	private void dragBox(double mouseX, double mouseY, boolean control, boolean shift) {
		int sw = scaledW();
		int sh = scaledH();
		int proposedX = MessagePopupLayout.clampX(this.width, (int) mouseX - grabOffsetX, sw);
		int proposedY = MessagePopupLayout.clampY(this.height, (int) mouseY - grabOffsetY, sh);
		float proposedCenterX = MessagePopupLayout.boxCenterX(proposedX, sw);
		float proposedCenterY = MessagePopupLayout.boxCenterY(proposedY, sh);

		if (control && animationEnabled) {
			float handleCx = MessagePopupLayout.handleCenterX(this.width, this.height, entryEdge, entryFraction);
			float handleCy = MessagePopupLayout.handleCenterY(this.width, this.height, entryEdge, entryFraction);
			if (MessagePopupLayout.isVerticalEdge(entryEdge)) {
				boxSnapX.clear();
				float cy = boxSnapY.apply(proposedCenterY, handleCy);
				boxX = proposedX;
				boxY = MessagePopupLayout.clampY(this.height, Math.round(cy - sh * 0.5f), sh);
				if (boxSnapY.active()) {
					guideHorizontalY = handleCy;
				}
			} else {
				boxSnapY.clear();
				float cx = boxSnapX.apply(proposedCenterX, handleCx);
				boxX = MessagePopupLayout.clampX(this.width, Math.round(cx - sw * 0.5f), sw);
				boxY = proposedY;
				if (boxSnapX.active()) {
					guideVerticalX = handleCx;
				}
			}
			return;
		}

		if (shift) {
			float centerGuideX = this.width * 0.5f;
			float centerGuideY = this.height * 0.5f;
			float cx = boxSnapX.apply(proposedCenterX, centerGuideX);
			float cy = boxSnapY.apply(proposedCenterY, centerGuideY);
			boxX = MessagePopupLayout.clampX(this.width, Math.round(cx - sw * 0.5f), sw);
			boxY = MessagePopupLayout.clampY(this.height, Math.round(cy - sh * 0.5f), sh);
			if (boxSnapX.active()) {
				guideVerticalX = centerGuideX;
			}
			if (boxSnapY.active()) {
				guideHorizontalY = centerGuideY;
			}
			return;
		}

		boxSnapX.clear();
		boxSnapY.clear();
		boxX = proposedX;
		boxY = proposedY;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (event.button() == 0
				&& (draggingBox || draggingHandle || resizingLeft || resizingRight || resizingCorner >= 0
				|| draggingVoice || resizingVoiceBottom || voiceResizingCorner >= 0
				|| lobbyInteracting())) {
			boolean grabbed = draggingBox || draggingHandle || draggingVoice || draggingLobby;
			float centerX;
			float centerY;
			if (draggingHandle) {
				centerX = MessagePopupLayout.handleCenterX(this.width, this.height, entryEdge, entryFraction);
				centerY = MessagePopupLayout.handleCenterY(this.width, this.height, entryEdge, entryFraction);
			} else if (draggingVoice) {
				centerX = voiceX + voiceScaledW() * 0.5f;
				centerY = voiceY + voiceScaledH() * 0.5f;
			} else if (draggingLobby) {
				centerX = lobbyX + lobbyScaledW() * 0.5f;
				centerY = lobbyY + lobbyScaledH() * 0.5f;
			} else {
				centerX = MessagePopupLayout.boxCenterX(boxX, scaledW());
				centerY = MessagePopupLayout.boxCenterY(boxY, scaledH());
			}
			draggingBox = false;
			draggingHandle = false;
			resizingLeft = false;
			resizingRight = false;
			resizingCorner = -1;
			draggingVoice = false;
			resizingVoiceBottom = false;
			voiceResizingCorner = -1;
			draggingLobby = false;
			resizingLobbyLeft = false;
			resizingLobbyRight = false;
			resizingLobbyBottom = false;
			lobbyResizingCorner = -1;
			clearSnapsAndGuides();
			if (grabbed) {
				endGrab(centerX, centerY);
			}
			return true;
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.key() == InputConstants.KEY_SPACE) {
			animationEnabled = !animationEnabled;
			if (!animationEnabled) {
				handleSnap.clear();
				if (draggingHandle) {
					draggingHandle = false;
					clearSnapsAndGuides();
					showCursor();
				}
			}
			return true;
		}
		if (event.isConfirmation()) {
			confirmAndClose();
			return true;
		}
		if (event.isEscape()) {
			onClose();
			return true;
		}
		return super.keyPressed(event);
	}

	private void beginGrab(float objectCenterX, float objectCenterY) {
		hideCursor();
		warpCursorTo(objectCenterX, objectCenterY);
		awaitingFirstMove = true;
	}

	private void endGrab(float objectCenterX, float objectCenterY) {
		warpCursorTo(objectCenterX, objectCenterY);
		showCursor();
	}

	private void hideCursor() {
		if (!cursorHidden) {
			cursorHidden = true;
			GLFW.glfwSetInputMode(this.minecraft.getWindow().handle(), GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_HIDDEN);
		}
	}

	private void showCursor() {
		if (cursorHidden) {
			cursorHidden = false;
			GLFW.glfwSetInputMode(this.minecraft.getWindow().handle(), GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_NORMAL);
		}
	}

	private void warpCursorTo(float guiX, float guiY) {
		int scale = this.minecraft.getWindow().getGuiScale();
		GLFW.glfwSetCursorPos(
				this.minecraft.getWindow().handle(),
				guiX * (double) scale,
				guiY * (double) scale
		);
	}

	private boolean isControlHeld() {
		var window = this.minecraft.getWindow();
		return InputConstants.isKeyDown(window, InputConstants.KEY_LCONTROL)
				|| InputConstants.isKeyDown(window, InputConstants.KEY_RCONTROL);
	}

	private boolean isShiftHeld() {
		var window = this.minecraft.getWindow();
		return InputConstants.isKeyDown(window, InputConstants.KEY_LSHIFT)
				|| InputConstants.isKeyDown(window, InputConstants.KEY_RSHIFT);
	}

	private void clearSnapsAndGuides() {
		boxSnapX.clear();
		boxSnapY.clear();
		handleSnap.clear();
		voiceSnapX.clear();
		voiceSnapY.clear();
		lobbySnapX.clear();
		lobbySnapY.clear();
		guideVerticalX = null;
		guideHorizontalY = null;
	}

	private void confirmAndClose() {
		BlobcraftConfig config = BlobcraftConfig.get();
		config.messagePopupWidth = MessagePopupLayout.clampBoxWidth(boxWidth);
		config.messagePopupScale = MessagePopupLayout.clampBoxScale(boxScale);
		config.messagePopupX = MessagePopupLayout.normalizeX(this.width, boxX, scaledW());
		config.messagePopupY = MessagePopupLayout.normalizeY(this.height, boxY, scaledH());
		config.messagePopupAnimationEnabled = animationEnabled;
		config.messagePopupEntryEdge = entryEdge.id();
		config.messagePopupEntryFraction = entryFraction;
		config.voiceOverlayScale = VoiceOverlayLayout.clampScale(voiceScale);
		config.voiceOverlayMaxHeight = VoiceOverlayLayout.clampMaxHeight(voiceMaxHeight);
		config.voiceOverlayX = VoiceOverlayLayout.normalizeX(this.width, voiceX, voiceScaledW());
		config.voiceOverlayY = VoiceOverlayLayout.normalizeY(this.height, voiceY, voiceScaledH());
		config.voiceOverlayAlign = voiceAlign.id();
		config.lobbyChatScale = LobbyChatLayout.clampScale(lobbyScale);
		config.lobbyChatWidth = LobbyChatLayout.clampWidth(lobbyWidth);
		config.lobbyChatHeight = LobbyChatLayout.clampHeight(lobbyHeight);
		config.lobbyChatX = LobbyChatLayout.normX(this.width, lobbyX, lobbyScaledW());
		config.lobbyChatY = LobbyChatLayout.normY(this.height, lobbyY, lobbyScaledH());
		BlobcraftConfig.save();
		showCursor();
		this.minecraft.gui.setScreen(this.parent);
	}

	@Override
	public void onClose() {
		showCursor();
		this.minecraft.gui.setScreen(this.parent);
	}

	@Override
	public void removed() {
		showCursor();
		super.removed();
	}

	private boolean mouseOverBox(double mouseX, double mouseY) {
		return mouseX >= boxX
				&& mouseY >= boxY
				&& mouseX < boxX + scaledW()
				&& mouseY < boxY + scaledH();
	}

	private boolean mouseOverLeftEdge(double mouseX, double mouseY) {
		int slop = MessagePopupLayout.RESIZE_EDGE + 2;
		return mouseX >= boxX - 2 && mouseX < boxX + slop
				&& mouseY >= boxY && mouseY < boxY + scaledH();
	}

	private boolean mouseOverRightEdge(double mouseX, double mouseY) {
		int slop = MessagePopupLayout.RESIZE_EDGE + 2;
		int sw = scaledW();
		return mouseX >= boxX + sw - slop && mouseX < boxX + sw + 2
				&& mouseY >= boxY && mouseY < boxY + scaledH();
	}

	/** Corner under the mouse: 0=TL, 1=TR, 2=BL, 3=BR, or -1. */
	private int cornerAt(double mouseX, double mouseY) {
		int cs = CORNER_GRAB + 2;
		int sw = scaledW();
		int sh = scaledH();
		boolean nearLeft = mouseX >= boxX - 2 && mouseX < boxX + cs;
		boolean nearRight = mouseX >= boxX + sw - cs && mouseX < boxX + sw + 2;
		boolean nearTop = mouseY >= boxY - 2 && mouseY < boxY + cs;
		boolean nearBottom = mouseY >= boxY + sh - cs && mouseY < boxY + sh + 2;
		if (nearTop && nearLeft) {
			return 0;
		}
		if (nearTop && nearRight) {
			return 1;
		}
		if (nearBottom && nearLeft) {
			return 2;
		}
		if (nearBottom && nearRight) {
			return 3;
		}
		return -1;
	}

	private int[] resetBounds() {
		int x = this.width / 2 - RESET_W / 2;
		int y = this.height - 74;
		return new int[]{x, y, RESET_W, RESET_H};
	}

	private boolean mouseOverReset(double mouseX, double mouseY) {
		int[] b = resetBounds();
		return mouseX >= b[0] && mouseY >= b[1] && mouseX < b[0] + b[2] && mouseY < b[1] + b[3];
	}

	private boolean mouseOverVoice(double mouseX, double mouseY) {
		return mouseX >= voiceX && mouseY >= voiceY
				&& mouseX < voiceX + voiceScaledW() && mouseY < voiceY + voiceScaledH();
	}

	private boolean mouseOverVoiceBottom(double mouseX, double mouseY) {
		int slop = MessagePopupLayout.RESIZE_EDGE + 2;
		int vh = voiceScaledH();
		return mouseX >= voiceX && mouseX < voiceX + voiceScaledW()
				&& mouseY >= voiceY + vh - slop && mouseY < voiceY + vh + 2;
	}

	private int voiceCornerAt(double mouseX, double mouseY) {
		int cs = CORNER_GRAB + 2;
		int vw = voiceScaledW();
		int vh = voiceScaledH();
		boolean nearLeft = mouseX >= voiceX - 2 && mouseX < voiceX + cs;
		boolean nearRight = mouseX >= voiceX + vw - cs && mouseX < voiceX + vw + 2;
		boolean nearTop = mouseY >= voiceY - 2 && mouseY < voiceY + cs;
		boolean nearBottom = mouseY >= voiceY + vh - cs && mouseY < voiceY + vh + 2;
		if (nearTop && nearLeft) {
			return 0;
		}
		if (nearTop && nearRight) {
			return 1;
		}
		if (nearBottom && nearLeft) {
			return 2;
		}
		if (nearBottom && nearRight) {
			return 3;
		}
		return -1;
	}

	private void drawLobbyPreview(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		int lw = lobbyScaledW();
		int lh = lobbyScaledH();
		boolean hoverLobby = mouseOverLobby(mouseX, mouseY) || lobbyInteracting();
		MessagePopupLayout.drawHolographicBox(graphics, lobbyX, lobbyY, lw, lh, hoverLobby, 1f, 0x55FFAA);
		graphics.text(this.font, "Lobby Chat", lobbyX + 4, lobbyY - 12, 0xFFAAFFCC, true);

		// Preview lines scale with the box like the live overlay.
		var pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(lobbyX, lobbyY);
		pose.scale(lobbyScale, lobbyScale);
		pose.translate(-lobbyX, -lobbyY);
		graphics.text(this.font, "Friend: hello!", lobbyX + 4, lobbyY + 14, 0xFFFFFFFF, false);
		graphics.text(this.font, "You: hi there", lobbyX + 4, lobbyY + 24, 0xFFAADDFF, false);
		pose.popMatrix();

		// Left/right edges resize width; bottom edge resizes height.
		int edge = MessagePopupLayout.RESIZE_EDGE;
		boolean hoverLeft = mouseOverLobbyLeftEdge(mouseX, mouseY) || resizingLobbyLeft;
		boolean hoverRight = mouseOverLobbyRightEdge(mouseX, mouseY) || resizingLobbyRight;
		boolean hoverBottom = mouseOverLobbyBottom(mouseX, mouseY) || resizingLobbyBottom;
		graphics.fill(lobbyX, lobbyY, lobbyX + edge, lobbyY + lh, hoverLeft ? 0xAAFFFF88 : 0x66FFFFFF);
		graphics.fill(lobbyX + lw - edge, lobbyY, lobbyX + lw, lobbyY + lh, hoverRight ? 0xAAFFFF88 : 0x66FFFFFF);
		graphics.fill(lobbyX, lobbyY + lh - edge, lobbyX + lw, lobbyY + lh, hoverBottom ? 0xAAFFFF88 : 0x66FFFFFF);

		int hoverCorner = lobbyResizingCorner >= 0 ? lobbyResizingCorner : lobbyCornerAt(mouseX, mouseY);
		int[][] corners = {
				{lobbyX, lobbyY},
				{lobbyX + lw - CORNER_GRAB, lobbyY},
				{lobbyX, lobbyY + lh - CORNER_GRAB},
				{lobbyX + lw - CORNER_GRAB, lobbyY + lh - CORNER_GRAB}
		};
		for (int i = 0; i < corners.length; i++) {
			int fill = i == hoverCorner ? 0xEEFFEE55 : 0x99FFEE55;
			graphics.fill(corners[i][0], corners[i][1],
					corners[i][0] + CORNER_GRAB, corners[i][1] + CORNER_GRAB, fill);
		}

		if (hoverCorner >= 0) {
			String scaleLabel = String.format("Scale ×%.2f", lobbyScale);
			int labelX = lobbyX + lw / 2 - this.font.width(scaleLabel) / 2;
			int labelY = lobbyY + lh + 6 <= this.height - 12 ? lobbyY + lh + 6 : lobbyY - 26;
			graphics.text(this.font, scaleLabel, labelX, labelY, 0xFFFFEE88, true);
		}
	}

	private boolean mouseOverLobby(double mouseX, double mouseY) {
		return mouseX >= lobbyX && mouseY >= lobbyY
				&& mouseX < lobbyX + lobbyScaledW() && mouseY < lobbyY + lobbyScaledH();
	}

	private boolean mouseOverLobbyLeftEdge(double mouseX, double mouseY) {
		int slop = MessagePopupLayout.RESIZE_EDGE + 2;
		return mouseX >= lobbyX - 2 && mouseX < lobbyX + slop
				&& mouseY >= lobbyY && mouseY < lobbyY + lobbyScaledH();
	}

	private boolean mouseOverLobbyRightEdge(double mouseX, double mouseY) {
		int slop = MessagePopupLayout.RESIZE_EDGE + 2;
		int lw = lobbyScaledW();
		return mouseX >= lobbyX + lw - slop && mouseX < lobbyX + lw + 2
				&& mouseY >= lobbyY && mouseY < lobbyY + lobbyScaledH();
	}

	private boolean mouseOverLobbyBottom(double mouseX, double mouseY) {
		int slop = MessagePopupLayout.RESIZE_EDGE + 2;
		int lh = lobbyScaledH();
		return mouseX >= lobbyX && mouseX < lobbyX + lobbyScaledW()
				&& mouseY >= lobbyY + lh - slop && mouseY < lobbyY + lh + 2;
	}

	private int lobbyCornerAt(double mouseX, double mouseY) {
		int cs = CORNER_GRAB + 2;
		int lw = lobbyScaledW();
		int lh = lobbyScaledH();
		boolean nearLeft = mouseX >= lobbyX - 2 && mouseX < lobbyX + cs;
		boolean nearRight = mouseX >= lobbyX + lw - cs && mouseX < lobbyX + lw + 2;
		boolean nearTop = mouseY >= lobbyY - 2 && mouseY < lobbyY + cs;
		boolean nearBottom = mouseY >= lobbyY + lh - cs && mouseY < lobbyY + lh + 2;
		if (nearTop && nearLeft) {
			return 0;
		}
		if (nearTop && nearRight) {
			return 1;
		}
		if (nearBottom && nearLeft) {
			return 2;
		}
		if (nearBottom && nearRight) {
			return 3;
		}
		return -1;
	}

	private void drawVoicePreviewRows(GuiGraphicsExtractor graphics, int x, int y, int w, int maxH) {
		String[] names = {"You", "Friend", "Teammate"};
		boolean[] speaking = {true, false, true};
		boolean[] muted = {false, true, false};
		int capacity = VoiceOverlayLayout.visibleRowCapacity(maxH);
		int rows = Math.min(names.length, capacity);
		for (int i = 0; i < rows; i++) {
			int rowY = y + VoiceOverlayLayout.PAD + i * VoiceOverlayLayout.ROW_HEIGHT;
			String label = names[i] + (muted[i] ? " M" : "");
			int clusterW = VoiceOverlayLayout.AVATAR_SIZE + 4 + this.font.width(label);
			int clusterX = switch (voiceAlign) {
				case CENTER -> x + (w - clusterW) / 2;
				case RIGHT -> x + w - VoiceOverlayLayout.PAD - clusterW;
				case LEFT -> x + VoiceOverlayLayout.PAD;
			};
			VoiceOverlayRenderer.drawRoundAvatar(
					graphics, i + 1L, names[i], clusterX, rowY + 2,
					VoiceOverlayLayout.AVATAR_SIZE, speaking[i] ? 1f : 0.45f, speaking[i]);
			graphics.text(this.font, label, clusterX + VoiceOverlayLayout.AVATAR_SIZE + 4,
					rowY + 6, speaking[i] ? 0xFFFFFFFF : 0xFF9AA0A6, true);
		}
	}

	private void drawAlignDropdown(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		int menuW = 72;
		int rowH = 16;
		int menuX = Math.clamp(voiceX + voiceScaledW() + 6, 0, Math.max(0, this.width - menuW));
		int menuY = Math.clamp(voiceY, 0, Math.max(0, this.height - rowH * 3 - 4));
		MessagePopupLayout.drawHolographicBox(graphics, menuX, menuY, menuW, rowH * 3 + 4, false, 1f, 0xFFFFFF);
		String[] labels = {"Align Left", "Align Center", "Align Right"};
		VoiceOverlayLayout.Align[] values = {
				VoiceOverlayLayout.Align.LEFT,
				VoiceOverlayLayout.Align.CENTER,
				VoiceOverlayLayout.Align.RIGHT
		};
		for (int i = 0; i < labels.length; i++) {
			int rowY = menuY + 2 + i * rowH;
			boolean selected = voiceAlign == values[i];
			boolean hover = mouseX >= menuX && mouseX < menuX + menuW && mouseY >= rowY && mouseY < rowY + rowH;
			if (selected || hover) {
				graphics.fill(menuX + 1, rowY, menuX + menuW - 1, rowY + rowH - 1,
						selected ? 0x66FFFFFF : 0x33FFFFFF);
			}
			graphics.text(this.font, labels[i], menuX + 6, rowY + 4, 0xFF202020, false);
		}
	}

	/** 0=left, 1=center, 2=right, or -1. */
	private int hitAlignOption(double mouseX, double mouseY) {
		int menuW = 72;
		int rowH = 16;
		int menuX = Math.clamp(voiceX + voiceScaledW() + 6, 0, Math.max(0, this.width - menuW));
		int menuY = Math.clamp(voiceY, 0, Math.max(0, this.height - rowH * 3 - 4));
		if (mouseX < menuX || mouseX >= menuX + menuW || mouseY < menuY || mouseY >= menuY + rowH * 3 + 4) {
			return -1;
		}
		return Math.clamp((int) ((mouseY - menuY - 2) / rowH), 0, 2);
	}

	private boolean mouseOverHandle(double mouseX, double mouseY) {
		int[] handle = MessagePopupLayout.entryHandleBounds(this.width, this.height, entryEdge, entryFraction);
		int pad = 4;
		return mouseX >= handle[0] - pad
				&& mouseY >= handle[1] - pad
				&& mouseX < handle[0] + handle[2] + pad
				&& mouseY < handle[1] + handle[3] + pad;
	}
}
