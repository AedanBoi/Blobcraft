package com.blob.blobcraft.client.discord.variant;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

import java.util.function.Consumer;

/**
 * Shared facade for developer-only features. The implementation class only exists in the dev
 * classpath, so the public artifact cannot provision channels or use a bot token.
 */
public final class DiscordDevFeatures {
	private static final Provider PROVIDER = loadProvider();

	private DiscordDevFeatures() {
	}

	public static boolean isAvailable() {
		return PROVIDER != null;
	}

	public static void openUnlockChannels(Minecraft minecraft, Screen parent) {
		if (PROVIDER != null) {
			PROVIDER.openUnlockChannels(minecraft, parent);
		}
	}

	public static void tryRepairLobbyMember(
			long channelId,
			long lobbyId,
			long selfUserId,
			Consumer<Consumer<Boolean>> retrySend,
			Consumer<String> onResult
	) {
		if (PROVIDER == null) {
			onResult.accept("Failed to send to the linked Discord channel. "
					+ "Your account may not be an allow-listed lobby member.");
			return;
		}
		PROVIDER.tryRepairLobbyMember(channelId, lobbyId, selfUserId, retrySend, onResult);
	}

	private static Provider loadProvider() {
		try {
			Class<?> type = Class.forName(
					"com.blob.blobcraft.client.discord.variant.DiscordDevFeatureProvider");
			return (Provider) type.getDeclaredConstructor().newInstance();
		} catch (ClassNotFoundException ignored) {
			return null;
		} catch (ReflectiveOperationException | LinkageError error) {
			throw new IllegalStateException("Failed to initialize BlobCraft developer features", error);
		}
	}

	public interface Provider {
		void openUnlockChannels(Minecraft minecraft, Screen parent);

		void tryRepairLobbyMember(
				long channelId,
				long lobbyId,
				long selfUserId,
				Consumer<Consumer<Boolean>> retrySend,
				Consumer<String> onResult
		);
	}
}
