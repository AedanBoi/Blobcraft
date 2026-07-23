package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.discord.DiscordSession;
import com.blob.blobcraft.client.discord.FriendActivityInvites;
import com.blob.blobcraft.client.discord.jna.DiscordHandles;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Accept / Decline popup for Discord-native friend activity invites
 * (parallel to {@link LobbyInviteOverlay}, which handles presence-relay invites).
 */
public final class FriendInviteOverlay {
	private FriendInviteOverlay() {
	}

	public static void offer(
			DiscordSession session,
			DiscordHandles.DiscordActivityInvite invite,
			long senderId,
			String senderName
	) {
		if (session == null || invite == null) {
			return;
		}
		Minecraft client = Minecraft.getInstance();
		if (client.gui.screen() instanceof InviteScreen) {
			// One invite prompt at a time; drop the newcomer rather than stacking screens.
			session.discardActivityInvite(invite);
			return;
		}
		client.gui.setScreen(new InviteScreen(client.gui.screen(), session, invite, senderName));
	}

	private static class InviteScreen extends Screen {
		private final Screen parent;
		private final DiscordSession session;
		private final DiscordHandles.DiscordActivityInvite invite;
		private final String senderName;
		private boolean settled;

		InviteScreen(
				Screen parent,
				DiscordSession session,
				DiscordHandles.DiscordActivityInvite invite,
				String senderName
		) {
			super(Component.literal("Lobby Invite"));
			this.parent = parent;
			this.session = session;
			this.invite = invite;
			this.senderName = senderName == null || senderName.isBlank() ? "A friend" : senderName;
		}

		@Override
		protected void init() {
			int cx = this.width / 2;
			int y = this.height / 2 + 20;
			this.addRenderableWidget(Button.builder(Component.literal("Accept"), b -> {
				settled = true;
				FriendActivityInvites.accept(session, invite, senderName);
				close();
			}).bounds(cx - 110, y, 100, 20).build());
			this.addRenderableWidget(Button.builder(Component.literal("Decline"), b -> {
				settled = true;
				FriendActivityInvites.decline(session, invite);
				close();
			}).bounds(cx + 10, y, 100, 20).build());
		}

		private void close() {
			this.minecraft.gui.setScreen(this.parent);
		}

		@Override
		public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
			graphics.fill(0, 0, this.width, this.height, 0x99000000);
			super.extractRenderState(graphics, mouseX, mouseY, delta);
			String line = senderName + " invited you to their BlobCraft lobby";
			graphics.text(this.font, Component.literal(line),
					this.width / 2 - this.font.width(line) / 2,
					this.height / 2 - 10,
					0xFFFFFFFF,
					true);
		}

		@Override
		public void onClose() {
			if (!settled) {
				settled = true;
				FriendActivityInvites.decline(session, invite);
			}
			close();
		}

		@Override
		public boolean isPauseScreen() {
			return false;
		}
	}
}
