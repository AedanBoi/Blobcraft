package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.config.BlobcraftConfig;
import com.blob.blobcraft.client.discord.ChatMessage;
import com.blob.blobcraft.client.discord.ConversationColors;
import com.blob.blobcraft.client.discord.DiscordAvatarCache;
import com.blob.blobcraft.client.discord.ReplyTarget;
import com.blob.blobcraft.client.discord.ui.PopOutChatManager.PanelGeometry;
import com.blob.blobcraft.client.discord.ui.PopOutChatManager.PopOutPanel;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;

import java.util.List;

/**
 * HUD renderer for persistent pop-out chat panels. Always draws behind normal screens;
 * interactive chrome (hover highlight, buttons) brightens when {@link PopOutChatScreen} is open.
 */
public final class PopOutChatOverlay {
	private static final Identifier ID = Identifier.fromNamespaceAndPath("blobcraft", "pop_out_chat");
	private static final int TITLE_ARGB = 0xFFFFFFFF;
	private static final int MESSAGE_ARGB = 0xFFCCEEFF;
	private static final int SELF_MESSAGE_ARGB = 0xFFE8F8FF;
	private static final int OVERFLOW_ARGB = 0xFF888888;
	private static final int AUTHOR_ARGB = 0xFFFFFFFF;
	private static final int SELF_AUTHOR_ARGB = 0xFFFFFFAA;
	private static final int MEDIA_ARGB = 0xFFAAAAAA;
	private static final int BUTTON_ARGB = 0xFFFFFFFF;
	private static final int BUTTON_HOVER_ARGB = 0xFFFFEE88;

	private PopOutChatOverlay() {
	}

	public static void register() {
		HudElementRegistry.addLast(ID, PopOutChatOverlay::extractRenderState);
	}

	private static void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		if (DiscordOverlayRenderer.shouldDeferHud()) {
			return;
		}
		renderAll(graphics, -1, -1);
	}

	/** Draws all pop-out panels (used by HUD and by {@link DiscordOverlayRenderer}). */
	public static void renderAll(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		PopOutChatManager.restoreIfNeeded();
		List<PopOutPanel> panels = PopOutChatManager.panelsSnapshot();
		if (panels.isEmpty()) {
			return;
		}
		Minecraft client = Minecraft.getInstance();
		Font font = client.font;
		Screen screen = client.gui.screen();
		// Interactive chrome shows on the dedicated interaction screen, and on any ordinary
		// menu (free cursor) when the direct-mouse-interaction toggle is enabled.
		boolean interactive = screen instanceof PopOutChatScreen
				|| (screen != null
						&& BlobcraftConfig.get().popOutDirectMouseInteraction
						&& !DiscordOverlayRenderer.isBlobcraftInteractionScreen(screen));
		double mx = mouseX;
		double my = mouseY;
		if (interactive && (mx < 0 || my < 0)) {
			mx = client.mouseHandler.xpos() * graphics.guiWidth()
					/ Math.max(1.0, client.getWindow().getWidth());
			my = client.mouseHandler.ypos() * graphics.guiHeight()
					/ Math.max(1.0, client.getWindow().getHeight());
		}
		// The color popup floats above the panels; hovering it must not light up panels
		// or their buttons underneath.
		if (screen instanceof PopOutChatScreen popScreen && popScreen.blocksPanelHover(mx, my)) {
			mx = -10000;
			my = -10000;
		}
		ReplyTarget focused = null;
		if (client.gui.screen() instanceof PopOutChatScreen pop) {
			focused = pop.focusedTarget();
		}

		for (PopOutPanel panel : panels) {
			PanelGeometry geo = PopOutChatManager.geometry(panel, graphics.guiWidth(), graphics.guiHeight());
			if (geo == null) {
				continue;
			}
			boolean hover = interactive
					&& mx >= geo.x()
					&& mx < geo.x() + geo.width()
					&& my >= geo.y()
					&& my < geo.y() + geo.totalHeight();
			boolean isFocused = focused != null
					&& focused.kind() == panel.target.kind()
					&& focused.id() == panel.target.id();
			drawPanel(graphics, font, panel, geo, hover || isFocused, interactive, mx, my);
		}
	}

	static void drawPanel(
			GuiGraphicsExtractor graphics,
			Font font,
			PopOutPanel panel,
			PanelGeometry geo,
			boolean hover,
			boolean showControls,
			double mouseX,
			double mouseY
	) {
		int rgb = ConversationColors.color(panel.target, ConversationColors.Slot.POP_OUT)
				.orElse(MessagePopupLayout.parseRgb(BlobcraftConfig.get().messagePopupColor));
		MessagePopupLayout.drawHolographicBox(
				graphics, geo.x(), geo.y(), geo.width(), geo.totalHeight(), hover, 1f, rgb);

		int avatarX = geo.x() + MessagePopupLayout.PADDING;
		int avatarY = geo.y() + MessagePopupLayout.PADDING;
		drawAvatar(graphics, panel.avatarUserId, panel.title, avatarX, avatarY, MessagePopupLayout.AVATAR_SIZE);

		int controlsRight = geo.x() + geo.width() - MessagePopupLayout.PADDING;
		int buttonY = geo.y() + 4;
		boolean dmCall = VoiceCallActions.showCallButton(panel.target);
		if (showControls) {
			boolean hoverClose = hitClose(geo, mouseX, mouseY);
			boolean hoverReset = hitReset(geo, mouseX, mouseY);
			boolean hoverSettings = hitSettings(geo, mouseX, mouseY);
			boolean hoverCall = dmCall && hitCall(geo, mouseX, mouseY);
			graphics.text(font, "×", controlsRight - font.width("×"), buttonY,
					hoverClose ? BUTTON_HOVER_ARGB : BUTTON_ARGB, true);
			graphics.text(font, "↺", controlsRight - font.width("×") - 4 - font.width("↺"), buttonY,
					hoverReset ? BUTTON_HOVER_ARGB : BUTTON_ARGB, true);
			graphics.text(font, "⚙", controlsRight - 38 + (12 - font.width("⚙")) / 2, buttonY,
					hoverSettings ? BUTTON_HOVER_ARGB : BUTTON_ARGB, true);
			if (dmCall) {
				String callGlyph = VoiceCallActions.callGlyph(panel.target);
				graphics.text(font, callGlyph,
						controlsRight - 52 + (12 - font.width(callGlyph)) / 2, buttonY,
						VoiceCallActions.callColor(panel.target, hoverCall), true);
			}
		} else {
			graphics.text(font, "×", controlsRight - font.width("×"), buttonY, 0xFFCCCCCC, true);
		}

		int textX = avatarX + MessagePopupLayout.AVATAR_SIZE + 4;
		int titleMax = Math.max(8, controlsRight - (showControls ? (dmCall ? 56 : 42) : 12) - textX);
		graphics.text(font, ellipsize(font, panel.title, titleMax), textX, geo.y() + 6, TITLE_ARGB, true);

		int contentTop = geo.y() + MessagePopupLayout.PADDING + MessagePopupLayout.HEADER_HEIGHT
				+ MessagePopupLayout.CONTENT_GAP;
		int contentBottom = geo.y() + geo.totalHeight() - MessagePopupLayout.PADDING;
		graphics.enableScissor(geo.x() + 1, contentTop, geo.x() + geo.width() - 1, contentBottom);
		drawMessages(graphics, font, panel, geo, textX, MessagePopupLayout.messageWrapWidth(geo.width()),
				contentTop, contentBottom);
		graphics.disableScissor();
	}

	private static void drawMessages(
			GuiGraphicsExtractor graphics,
			Font font,
			PopOutPanel panel,
			PanelGeometry geo,
			int textX,
			int wrapWidth,
			int contentTop,
			int contentBottom
	) {
		List<ChatMessage> messages = panel.messagesView();
		int total = messages.size();
		int visible = Math.min(total, Math.max(0, geo.visibleMessages()));
		int hidden = Math.max(geo.hiddenMessages(), total - visible);
		int start = total - visible;
		int y = contentTop;
		if (hidden > 0) {
			graphics.text(font, MessagePopupLayout.overflowLabel(hidden), textX, y, OVERFLOW_ARGB, true);
			y += MessagePopupLayout.OVERFLOW_ROW_HEIGHT;
		}
		long previousAuthor = Long.MIN_VALUE;
		for (int i = start; i < total; i++) {
			ChatMessage message = messages.get(i);
			if (message.authorId() != previousAuthor) {
				drawAuthor(graphics, font, message, textX, wrapWidth, y);
				y += MessagePopupLayout.AUTHOR_ROW_HEIGHT;
				previousAuthor = message.authorId();
			}
			int color = messageColor(message);
			boolean media = message.mediaNotice();
			for (String line : MessagePopupLayout.wrapMessage(font, message.content(), wrapWidth)) {
				if (media) {
					graphics.text(
							font,
							Component.literal(line).withStyle(Style.EMPTY.withItalic(true)),
							textX,
							y,
							MEDIA_ARGB,
							true
					);
				} else {
					graphics.text(font, line, textX, y, color, true);
				}
				y += MessagePopupLayout.MESSAGE_ROW_HEIGHT;
				if (y > contentBottom + MessagePopupLayout.MESSAGE_ROW_HEIGHT) {
					return;
				}
			}
		}
	}

	private static int messageColor(ChatMessage message) {
		return switch (message.sendState()) {
			case PENDING -> 0xFF888888;
			case FAILED -> 0xFFFF5555;
			case SENT -> message.self() ? SELF_MESSAGE_ARGB : MESSAGE_ARGB;
		};
	}

	private static void drawAuthor(
			GuiGraphicsExtractor graphics,
			Font font,
			ChatMessage message,
			int textX,
			int wrapWidth,
			int y
	) {
		int size = MessagePopupLayout.AUTHOR_AVATAR_SIZE;
		drawAvatar(graphics, message.authorId(), message.authorName(), textX, y + 1, size);
		int nameX = textX + size + 3;
		int nameMax = Math.max(0, wrapWidth - size - 3);
		String name = ellipsize(font, "§l" + message.authorName(), nameMax);
		graphics.text(font, name, nameX, y + 1,
				message.self() ? SELF_AUTHOR_ARGB : AUTHOR_ARGB, true);
	}

	private static void drawAvatar(
			GuiGraphicsExtractor graphics,
			long userId,
			String name,
			int x,
			int y,
			int size
	) {
		var texture = DiscordAvatarCache.get(userId);
		if (texture.isPresent()) {
			DiscordAvatarCache.AvatarTexture avatar = texture.get();
			graphics.blit(
					RenderPipelines.GUI_TEXTURED,
					avatar.id(),
					x,
					y,
					0f,
					0f,
					size,
					size,
					avatar.width(),
					avatar.height(),
					avatar.width(),
					avatar.height(),
					0xFFFFFFFF
			);
		} else if (size >= MessagePopupLayout.AVATAR_SIZE) {
			MessagePopupLayout.drawPlaceholderAvatar(graphics, x, y, userId, name);
		} else {
			int fill = 0xFF334455 ^ (int) (userId * 0x9E3779B9L);
			graphics.fill(x, y, x + size, y + size, fill | 0xFF000000);
		}
	}

	static boolean hitClose(PanelGeometry geo, double mouseX, double mouseY) {
		int right = geo.x() + geo.width() - MessagePopupLayout.PADDING;
		int left = right - 10;
		int top = geo.y() + 2;
		return mouseX >= left && mouseX < right + 2 && mouseY >= top && mouseY < top + 12;
	}

	static boolean hitReset(PanelGeometry geo, double mouseX, double mouseY) {
		int right = geo.x() + geo.width() - MessagePopupLayout.PADDING - 14;
		int left = right - 10;
		int top = geo.y() + 2;
		return mouseX >= left && mouseX < right + 2 && mouseY >= top && mouseY < top + 12;
	}

	static boolean hitSettings(PanelGeometry geo, double mouseX, double mouseY) {
		int right = geo.x() + geo.width() - MessagePopupLayout.PADDING - 28;
		int left = right - 10;
		int top = geo.y() + 2;
		return mouseX >= left && mouseX < right + 2 && mouseY >= top && mouseY < top + 12;
	}

	static boolean hitCall(PanelGeometry geo, double mouseX, double mouseY) {
		int right = geo.x() + geo.width() - MessagePopupLayout.PADDING - 42;
		int left = right - 10;
		int top = geo.y() + 2;
		return mouseX >= left && mouseX < right + 2 && mouseY >= top && mouseY < top + 12;
	}

	static ResizeEdge hitResizeEdge(PanelGeometry geo, double mouseX, double mouseY) {
		int slop = MessagePopupLayout.RESIZE_EDGE;
		boolean left = mouseX >= geo.x() - slop && mouseX < geo.x() + slop;
		boolean right = mouseX >= geo.x() + geo.width() - slop && mouseX < geo.x() + geo.width() + slop;
		boolean top = mouseY >= geo.y() - slop && mouseY < geo.y() + slop;
		boolean bottom = mouseY >= geo.y() + geo.totalHeight() - slop
				&& mouseY < geo.y() + geo.totalHeight() + slop;
		boolean inX = mouseX >= geo.x() - slop && mouseX < geo.x() + geo.width() + slop;
		boolean inY = mouseY >= geo.y() - slop && mouseY < geo.y() + geo.totalHeight() + slop;
		if (!inX || !inY) {
			return ResizeEdge.NONE;
		}
		if (top && left) {
			return ResizeEdge.TOP_LEFT;
		}
		if (top && right) {
			return ResizeEdge.TOP_RIGHT;
		}
		if (bottom && left) {
			return ResizeEdge.BOTTOM_LEFT;
		}
		if (bottom && right) {
			return ResizeEdge.BOTTOM_RIGHT;
		}
		if (left) {
			return ResizeEdge.LEFT;
		}
		if (right) {
			return ResizeEdge.RIGHT;
		}
		if (top) {
			return ResizeEdge.TOP;
		}
		if (bottom) {
			return ResizeEdge.BOTTOM;
		}
		return ResizeEdge.NONE;
	}

	private static String ellipsize(Font font, String text, int maxWidth) {
		if (text == null) {
			return "";
		}
		if (font.width(text) <= maxWidth) {
			return text;
		}
		String trimmed = font.plainSubstrByWidth(text, Math.max(0, maxWidth - font.width("…")));
		return trimmed + "…";
	}

	enum ResizeEdge {
		NONE,
		LEFT,
		RIGHT,
		TOP,
		BOTTOM,
		TOP_LEFT,
		TOP_RIGHT,
		BOTTOM_LEFT,
		BOTTOM_RIGHT
	}
}
