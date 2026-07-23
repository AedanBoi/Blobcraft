package com.blob.blobcraft.client;

import com.blob.blobcraft.client.config.BlobcraftConfig;
import com.blob.blobcraft.client.discord.ChatHubPrefs;
import com.blob.blobcraft.client.discord.ConversationColors;
import com.blob.blobcraft.client.discord.DiscordBootstrap;
import com.blob.blobcraft.client.discord.DiscordAccessCache;
import com.blob.blobcraft.client.discord.command.DiscordSendCommand;
import com.blob.blobcraft.client.discord.ui.DiscordOverlayRenderer;
import com.blob.blobcraft.client.discord.ui.DiscordRefreshHud;
import com.blob.blobcraft.client.discord.ui.LobbyChatOverlay;
import com.blob.blobcraft.client.discord.ui.MessagePopupOverlay;
import com.blob.blobcraft.client.discord.ui.PopOutChatManager;
import com.blob.blobcraft.client.discord.ui.PopOutChatOverlay;
import com.blob.blobcraft.client.discord.ui.VoiceOverlayRenderer;
import com.blob.blobcraft.client.discord.variant.DiscordDevFeatures;
import com.blob.blobcraft.client.presence.PresenceBootstrap;
import com.blob.blobcraft.client.presence.PresenceVersionGate;
import net.fabricmc.api.ClientModInitializer;

public class BlobcraftClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		BlobcraftConfig.load();
		DiscordAccessCache.load();
		ChatHubPrefs.load();
		ConversationColors.load();
		PopOutChatManager.loadPersisted();
		DiscordBootstrap.init();
		PresenceVersionGate.startFetch();
		PresenceBootstrap.init();
		if (DiscordDevFeatures.isAvailable()) {
			DiscordSendCommand.register();
		}
		DiscordRefreshHud.register();
		MessagePopupOverlay.register();
		PopOutChatOverlay.register();
		VoiceOverlayRenderer.register();
		LobbyChatOverlay.register();
		DiscordOverlayRenderer.register();
		BlobcraftKeybinds.register();
	}
}
