package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.discord.DiscordBootstrap;
import com.blob.blobcraft.client.discord.DiscordSession;
import com.blob.blobcraft.client.discord.ReplyTarget;
import com.blob.blobcraft.client.presence.ProvisionalLobbySession;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * Text entry for provisional lobby chat. The input field sits inside the bottom
 * of the lobby chat overlay box (which pushes messages up while composing), and
 * is focused immediately so the player can type right away (Enter sends, Esc closes).
 */
public class LobbyChatInputScreen extends Screen {
	private final Screen parent;
	private EditBox input;

	public LobbyChatInputScreen(Screen parent) {
		super(Component.literal("Lobby Chat"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		LobbyChatOverlay.setComposing(true);
		LobbyChatOverlay.setHidden(false);
		int[] geo = LobbyChatOverlay.geometry(this.width, this.height);
		input = new EditBox(this.font,
				geo[0] + 2,
				geo[1] + geo[3] - LobbyChatOverlay.COMPOSE_AREA_H + 1,
				geo[2] - 4,
				LobbyChatOverlay.COMPOSE_AREA_H - 2,
				Component.literal("Lobby message"));
		input.setMaxLength(1800);
		input.setBordered(true);
		this.addRenderableWidget(input);
		input.setFocused(true);
		this.setFocused(input);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		// Keep the field glued to the overlay box even if its layout changes.
		int[] geo = LobbyChatOverlay.geometry(this.width, this.height);
		input.setX(geo[0] + 2);
		input.setY(geo[1] + geo[3] - LobbyChatOverlay.COMPOSE_AREA_H + 1);
		input.setWidth(geo[2] - 4);
		LobbyChatOverlay.renderAll(graphics, mouseX, mouseY);
		super.extractRenderState(graphics, mouseX, mouseY, delta);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		int[] geo = LobbyChatOverlay.geometry(this.width, this.height);
		boolean inBox = event.x() >= geo[0] && event.x() < geo[0] + geo[2]
				&& event.y() >= geo[1] && event.y() < geo[1] + geo[3];
		if (!inBox) {
			onClose();
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
			onClose();
			return true;
		}
		if (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER) {
			send();
			return true;
		}
		return super.keyPressed(event);
	}

	private void send() {
		String text = input.getValue() == null ? "" : input.getValue().trim();
		if (text.isBlank()) {
			onClose();
			return;
		}
		ReplyTarget target = ProvisionalLobbySession.replyTarget();
		DiscordSession session = DiscordBootstrap.getSession();
		if (target == null || session == null || !session.isReady()) {
			DiscordOverlayRenderer.showNotice("Not in a lobby");
			onClose();
			return;
		}
		input.setValue("");
		session.sendReply(target, text, (ok, messageId) -> {
			if (!ok) {
				DiscordOverlayRenderer.showNotice("Failed to send lobby message");
			}
		});
		// After sending, the box returns to its idle state.
		onClose();
	}

	@Override
	public void onClose() {
		LobbyChatOverlay.setComposing(false);
		this.minecraft.gui.setScreen(this.parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
