package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.presence.PresenceBootstrap;
import com.blob.blobcraft.client.presence.PresenceMember;
import com.blob.blobcraft.client.presence.ProvisionalLobbySession;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * Nearby presence players + Invite actions, and current provisional lobby members.
 */
public class LobbyListScreen extends Screen {
	private final Screen parent;

	public LobbyListScreen(Screen parent) {
		super(Component.literal("Nearby Players"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		rebuildRows();
		this.addRenderableWidget(Button.builder(Component.literal("Refresh"), b -> {
			clearWidgets();
			init();
		}).bounds(this.width / 2 - 154, this.height - 28, 100, 20).build());

		if (ProvisionalLobbySession.isInLobby()) {
			this.addRenderableWidget(Button.builder(Component.literal("Leave Lobby"), b -> {
				ProvisionalLobbySession.leaveLobby("manual from lobby list");
				clearWidgets();
				init();
			}).bounds(this.width / 2 - 50, this.height - 28, 100, 20).build());
		}

		this.addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
				.bounds(this.width / 2 + 54, this.height - 28, 100, 20).build());
	}

	private void rebuildRows() {
		int y = 48;
		int cx = this.width / 2;

		if (ProvisionalLobbySession.isInLobby()) {
			this.addRenderableWidget(Button.builder(Component.literal("— Lobby members —"), b -> {
			}).bounds(cx - 160, y, 320, 18).build()).active = false;
			y += 22;
			for (ProvisionalLobbySession.LobbyMemberView m : ProvisionalLobbySession.membersSnapshot()) {
				String label = m.label() + (m.isSelf() ? " (you)" : "");
				this.addRenderableWidget(Button.builder(Component.literal(label), b -> {
				}).bounds(cx - 160, y, 320, 18).build()).active = false;
				y += 20;
				if (y > this.height - 60) {
					return;
				}
			}
			y += 6;
			this.addRenderableWidget(Button.builder(Component.literal("— Nearby (invite) —"), b -> {
			}).bounds(cx - 160, y, 320, 18).build()).active = false;
			y += 22;
		}

		List<PresenceMember> nearby = ProvisionalLobbySession.nearbyForInvite(PresenceBootstrap.roster());
		if (nearby.isEmpty()) {
			this.addRenderableWidget(Button.builder(Component.literal("No nearby BlobCraft players"), b -> {
			}).bounds(cx - 160, y, 320, 18).build()).active = false;
			return;
		}
		for (PresenceMember m : nearby) {
			String label = m.minecraftUsername() != null && !m.minecraftUsername().isBlank()
					? m.minecraftUsername() + "  ·  " + m.displayName()
					: m.displayName();
			this.addRenderableWidget(Button.builder(Component.literal(label), b -> {
			}).bounds(cx - 160, y, 250, 18).build()).active = false;

			boolean canInvite = true;
			Button invite = this.addRenderableWidget(Button.builder(Component.literal("Invite"), b -> {
				ProvisionalLobbySession.invitePlayer(m, PresenceBootstrap.client());
				clearWidgets();
				init();
			}).bounds(cx + 100, y, 60, 18).build());
			invite.active = canInvite;
			y += 22;
			if (y > this.height - 60) {
				break;
			}
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		super.extractRenderState(graphics, mouseX, mouseY, delta);
		graphics.text(this.font, this.title, this.width / 2 - this.font.width(this.title) / 2, 12, 0xFFFFFFFF, true);
		String status = ProvisionalLobbySession.isInLobby()
				? "In provisional lobby"
				: (PresenceBootstrap.roster().isConnected() ? "Presence connected" : "Presence offline");
		graphics.text(this.font, Component.literal(status),
				this.width / 2 - this.font.width(status) / 2, 28, 0xFFAAAAAA, true);
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(this.parent);
	}
}
