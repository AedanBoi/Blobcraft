package com.blob.blobcraft.client.discord.variant;

import com.blob.blobcraft.client.discord.bot.BotCredentialsStore;
import com.blob.blobcraft.client.discord.bot.DiscordBotRest;
import com.blob.blobcraft.client.discord.bot.UnlockedChannelStore;
import com.blob.blobcraft.client.discord.ui.UnlockChannelsScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

import java.util.Optional;
import java.util.function.Consumer;

/** Developer-only provider loaded reflectively by the shared facade. */
public final class DiscordDevFeatureProvider implements DiscordDevFeatures.Provider {
	@Override
	public void openUnlockChannels(Minecraft minecraft, Screen parent) {
		minecraft.gui.setScreen(new UnlockChannelsScreen(parent));
	}

	@Override
	public void tryRepairLobbyMember(
			long channelId,
			long lobbyId,
			long selfUserId,
			Consumer<Consumer<Boolean>> retrySend,
			Consumer<String> onResult
	) {
		UnlockedChannelStore.load();
		Optional<UnlockedChannelStore.UnlockedChannel> unlocked =
				UnlockedChannelStore.findByChannelId(channelId);
		Optional<String> botToken = BotCredentialsStore.loadToken();
		if (unlocked.isEmpty() || unlocked.get().secret.isBlank()
				|| botToken.isEmpty() || selfUserId == 0L) {
			onResult.accept("Failed to send to the linked Discord channel. "
					+ "The developer membership-repair credentials are unavailable.");
			return;
		}

		new DiscordBotRest(botToken.get())
				.putMember(lobbyId, selfUserId, 0)
				.whenComplete((unused, error) -> Minecraft.getInstance().execute(() -> {
					if (error != null) {
						onResult.accept("Lobby send failed; member repair failed: " + error.getMessage());
						return;
					}
					retrySend.accept(ok -> onResult.accept(
							ok ? null : "Lobby message send failed after membership repair."));
				}));
	}
}
