package com.blob.blobcraft.client.discord;

import com.blob.blobcraft.Blobcraft;
import com.blob.blobcraft.client.discord.jna.CDiscord;
import com.blob.blobcraft.client.discord.natives.DiscordNativeInstaller;
import com.blob.blobcraft.client.discord.natives.DiscordNativeLoader;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Path;

/**
 * Client-side Discord Social SDK bootstrap. Called once from {@link com.blob.blobcraft.client.BlobcraftClient}.
 * <p>
 * Uses {@link FabricLoader#getGameDir()} so natives land in {@code run/blobcraft/discord/} under Loom/IntelliJ
 * and in {@code .minecraft/blobcraft/discord/} for a normal installed game.
 */
public final class DiscordBootstrap {
	private static boolean initialized;
	private static Path nativeDir;
	private static CDiscord discord;
	private static DiscordSession session;

	private DiscordBootstrap() {
	}

	public static void init() {
		if (initialized) {
			return;
		}

		Path gameDir = FabricLoader.getInstance().getGameDir();
		Blobcraft.LOGGER.info(
				"Discord bootstrap: gameDir={} (dev={}), clientIdConfigured={}",
				gameDir.toAbsolutePath(),
				FabricLoader.getInstance().isDevelopmentEnvironment(),
				DiscordClientId.isConfigured()
		);

		if (!DiscordClientId.isConfigured()) {
			Blobcraft.LOGGER.error("Discord CLIENT_ID is not set — skipping Discord session");
			return;
		}

		try {
			nativeDir = DiscordNativeInstaller.verifyOrExtract();
			discord = DiscordNativeLoader.load(nativeDir);

			int major = discord.Discord_Client_GetVersionMajor();
			int minor = discord.Discord_Client_GetVersionMinor();
			int patch = discord.Discord_Client_GetVersionPatch();
			Blobcraft.LOGGER.info("Discord Social SDK version {}.{}.{}", major, minor, patch);

			session = new DiscordSession(discord);
			session.start();

			ClientTickEvents.END_CLIENT_TICK.register(client -> {
				if (session != null) {
					session.runCallbacks();
					DiscordAccessCache.refreshIfDue(session);
				}
			});

			initialized = true;
			Blobcraft.LOGGER.info("Discord bootstrap complete (auth/presence in progress via callbacks)");
		} catch (Throwable t) {
			Blobcraft.LOGGER.error("Discord bootstrap failed", t);
		}
	}

	public static boolean isInitialized() {
		return initialized;
	}

	public static Path getNativeDir() {
		return nativeDir;
	}

	public static CDiscord getLibrary() {
		if (discord == null) {
			throw new IllegalStateException("Discord library is not initialized");
		}
		return discord;
	}

	public static DiscordSession getSession() {
		return session;
	}
}
