package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.presence.PresenceBootstrap;
import com.blob.blobcraft.client.presence.PresenceWebSocketClient;
import com.blob.blobcraft.client.presence.ProvisionalLobbySession;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Accept / Decline popup for provisional lobby invites.
 */
public final class LobbyInviteOverlay {
	private static PresenceWebSocketClient.InvitePayload pending;
	private static boolean screenOpen;

	private LobbyInviteOverlay() {
	}

	public static void offer(PresenceWebSocketClient.InvitePayload invite) {
		if (invite == null) {
			return;
		}
		pending = invite;
		if (!screenOpen) {
			var client = net.minecraft.client.Minecraft.getInstance();
			client.execute(() -> {
				if (pending == null) {
					return;
				}
				screenOpen = true;
				client.gui.setScreen(new InviteScreen(client.gui.screen(), pending));
			});
		}
	}

	public static void clear() {
		pending = null;
	}

	private static class InviteScreen extends Screen {
		private final Screen parent;
		private final PresenceWebSocketClient.InvitePayload invite;

		InviteScreen(Screen parent, PresenceWebSocketClient.InvitePayload invite) {
			super(Component.literal("Lobby Invite"));
			this.parent = parent;
			this.invite = invite;
		}

		@Override
		protected void init() {
			int cx = this.width / 2;
			int y = this.height / 2 + 20;
			this.addRenderableWidget(Button.builder(Component.literal("Accept"), b -> {
				ProvisionalLobbySession.acceptInvite(invite);
				closeInvite();
			}).bounds(cx - 110, y, 100, 20).build());
			this.addRenderableWidget(Button.builder(Component.literal("Decline"), b -> {
				ProvisionalLobbySession.declineInvite(invite, PresenceBootstrap.client());
				closeInvite();
			}).bounds(cx + 10, y, 100, 20).build());
		}

		private void closeInvite() {
			screenOpen = false;
			pending = null;
			this.minecraft.gui.setScreen(this.parent);
		}

		@Override
		public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
			graphics.fill(0, 0, this.width, this.height, 0x99000000);
			super.extractRenderState(graphics, mouseX, mouseY, delta);
			String name = invite.fromDisplayName();
			String line = name + " invited you to a lobby";
			graphics.text(this.font, Component.literal(line),
					this.width / 2 - this.font.width(line) / 2,
					this.height / 2 - 10,
					0xFFFFFFFF,
					true);
		}

		@Override
		public void onClose() {
			ProvisionalLobbySession.declineInvite(invite, PresenceBootstrap.client());
			closeInvite();
		}

		@Override
		public boolean isPauseScreen() {
			return false;
		}
	}
}
