package com.blob.blobcraft.client;

import com.blob.blobcraft.Blobcraft;
import com.blob.blobcraft.client.config.BlobcraftConfig;
import com.blob.blobcraft.client.discord.DiscordAccessCache;
import com.blob.blobcraft.client.discord.DiscordBootstrap;
import com.blob.blobcraft.client.discord.DiscordSession;
import com.blob.blobcraft.client.discord.DiscordTokenStore;
import com.blob.blobcraft.client.discord.ui.DiscordLinkScreen;
import com.blob.blobcraft.client.discord.ui.DiscordOverlayRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

import java.io.IOException;
import java.nio.file.Files;

/**
 * "Reset Mod" (main menu, all variants): returns BlobCraft to its first-launch state —
 * Discord account forgotten, cached Discord data dropped, and the first-launch
 * link popup shown again. UI layout preferences are intentionally kept.
 */
public final class BlobcraftReset {
	private BlobcraftReset() {
	}

	public static void resetToFirstLaunch(Minecraft client, Screen titleScreen) {
		Blobcraft.LOGGER.info("Reset Mod requested — returning to first-launch state");

		DiscordSession session = DiscordBootstrap.getSession();
		if (session != null) {
			session.unlink();
		} else {
			DiscordTokenStore.clear();
			BlobcraftConfig.get().discordAccountMode = "unset";
			BlobcraftConfig.save();
			// unlink() clears these itself when a session exists.
			com.blob.blobcraft.client.discord.ChatHubPrefs.clearAll();
			com.blob.blobcraft.client.discord.ConversationColors.clearDmEntries();
		}

		try {
			Files.deleteIfExists(DiscordAccessCache.path());
		} catch (IOException e) {
			Blobcraft.LOGGER.warn("Reset Mod: could not delete Discord access cache", e);
		}
		DiscordAccessCache.load();

		DiscordLinkScreen.resetFirstLaunchPrompt();
		DiscordLinkScreen.markFirstLaunchShown();
		DiscordOverlayRenderer.showNotice("BlobCraft reset to first-launch state");
		client.gui.setScreen(new DiscordLinkScreen(titleScreen));
	}
}
