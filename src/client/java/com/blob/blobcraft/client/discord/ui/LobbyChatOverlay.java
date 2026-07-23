package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.config.BlobcraftConfig;
import com.blob.blobcraft.client.discord.ChatMessage;
import com.blob.blobcraft.client.presence.ProvisionalLobbySession;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * HUD / screen overlay for provisional lobby text chat.
 */
public final class LobbyChatOverlay {
	private static final int MAX_MESSAGES = 40;
	private static final ArrayDeque<ChatMessage> MESSAGES = new ArrayDeque<>();
	private static boolean hidden = true;
	private static boolean composing;

	private LobbyChatOverlay() {
	}

	public static void onLobbyJoined() {
		clear();
		hidden = false;
	}

	public static void register() {
		HudElementRegistry.addLast(
				Identifier.fromNamespaceAndPath("blobcraft", "lobby_chat"),
				(graphics, delta) -> {
					if (DiscordOverlayRenderer.shouldDeferHud()) {
						return;
					}
					renderAll(graphics, -1, -1);
				}
		);
	}

	public static void clear() {
		synchronized (MESSAGES) {
			MESSAGES.clear();
		}
		composing = false;
	}

	public static void append(ChatMessage message) {
		if (message == null) {
			return;
		}
		synchronized (MESSAGES) {
			MESSAGES.addLast(message);
			while (MESSAGES.size() > MAX_MESSAGES) {
				MESSAGES.removeFirst();
			}
		}
		if (hidden) {
			hidden = false;
		}
	}

	public static void setHidden(boolean value) {
		hidden = value;
		if (value) {
			composing = false;
		}
	}

	public static boolean isHidden() {
		return hidden;
	}

	public static void toggleHidden() {
		if (!ProvisionalLobbySession.isInLobby()) {
			return;
		}
		hidden = !hidden;
		if (hidden) {
			composing = false;
		}
	}

	public static void setComposing(boolean value) {
		composing = value;
		if (value) {
			hidden = false;
		}
	}

	public static boolean isComposing() {
		return composing;
	}

	public static List<ChatMessage> snapshot() {
		synchronized (MESSAGES) {
			return new ArrayList<>(MESSAGES);
		}
	}

	/** Current on-screen box: [x, y, width, height]. */
	public static int[] geometry(int guiWidth, int guiHeight) {
		BlobcraftConfig config = BlobcraftConfig.get();
		LobbyChatLayout.applyDefaults(config);
		float scale = LobbyChatLayout.clampScale(config.lobbyChatScale);
		int boxW = LobbyChatLayout.scaledW(scale, config.lobbyChatWidth);
		int boxH = LobbyChatLayout.scaledH(scale, config.lobbyChatHeight);
		int x = LobbyChatLayout.pixelX(guiWidth, config.lobbyChatX, boxW);
		int y = LobbyChatLayout.pixelY(guiHeight, config.lobbyChatY, boxH);
		return new int[]{x, y, boxW, boxH};
	}

	/** Height in pixels reserved at the bottom of the box for the compose field. */
	public static final int COMPOSE_AREA_H = 20;

	public static void renderAll(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		if (!ProvisionalLobbySession.isInLobby() || hidden) {
			return;
		}
		BlobcraftConfig config = BlobcraftConfig.get();
		Minecraft client = Minecraft.getInstance();
		Font font = client.font;
		int[] geo = geometry(graphics.guiWidth(), graphics.guiHeight());
		int x = geo[0];
		int y = geo[1];
		int boxW = geo[2];
		int boxH = geo[3];
		float scale = LobbyChatLayout.clampScale(config.lobbyChatScale);
		float opacity = composing
				? LobbyChatLayout.clampOpacity(config.lobbyChatOpenOpacity)
				: LobbyChatLayout.clampOpacity(config.lobbyChatClosedOpacity);
		int bg = MessagePopupLayout.withAlpha(0x101018, opacity);
		int border = MessagePopupLayout.withAlpha(0x55FFAA, Math.min(1f, opacity + 0.2f));
		graphics.fill(x, y, x + boxW, y + boxH, bg);
		graphics.fill(x, y, x + boxW, y + 1, border);
		graphics.fill(x, y + boxH - 1, x + boxW, y + boxH, border);

		String title = "Lobby Chat";
		int titleColor = MessagePopupLayout.withAlpha(0xAAFFCC, Math.min(1f, opacity + 0.25f));
		graphics.text(font, Component.literal(title), x + 4, y + 3, titleColor, true);

		List<ChatMessage> messages = snapshot();
		int lineH = Math.max(9, Math.round(10 * scale));
		int textTop = y + 14;
		// While composing, the input field sits inside the box bottom and pushes messages up.
		int textBottom = y + boxH - (composing ? COMPOSE_AREA_H + 2 : 4);
		int maxLines = Math.max(1, (textBottom - textTop) / lineH);
		int start = Math.max(0, messages.size() - maxLines);
		int drawY = textTop;
		int textColor = MessagePopupLayout.withAlpha(0xFFFFFF, Math.min(1f, opacity + 0.35f));
		int selfColor = MessagePopupLayout.withAlpha(0xAADDFF, Math.min(1f, opacity + 0.35f));
		for (int i = start; i < messages.size(); i++) {
			ChatMessage m = messages.get(i);
			String line = (m.self() ? "You" : m.authorName()) + ": " + m.content();
			String clipped = font.plainSubstrByWidth(line, boxW - 8);
			graphics.text(font, clipped, x + 4, drawY, m.self() ? selfColor : textColor, false);
			drawY += lineH;
		}
	}
}
