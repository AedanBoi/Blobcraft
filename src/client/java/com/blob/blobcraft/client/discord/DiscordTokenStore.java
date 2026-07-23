package com.blob.blobcraft.client.discord;

import com.blob.blobcraft.Blobcraft;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Properties;

/**
 * Persists Discord OAuth tokens under {@code <gameDir>/blobcraft/discord/auth.properties}.
 */
public final class DiscordTokenStore {
	private static final String FILE_NAME = "auth.properties";
	/** Bump when OAuth scopes change so old tokens force a fresh authorize. */
	private static final String SCOPES_VERSION = "communication-v1";

	private DiscordTokenStore() {
	}

	public static Path storePath() {
		return FabricLoader.getInstance()
				.getGameDir()
				.resolve("blobcraft")
				.resolve("discord")
				.resolve(FILE_NAME);
	}

	public static Optional<Tokens> load() {
		Path path = storePath();
		if (!Files.isRegularFile(path)) {
			return Optional.empty();
		}
		try {
			Properties props = new Properties();
			try (var reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
				props.load(reader);
			}
			String version = props.getProperty("scopesVersion", "");
			if (!SCOPES_VERSION.equals(version)) {
				Blobcraft.LOGGER.info("Discord token scopes outdated (have={}, need={}) — clearing for re-auth", version, SCOPES_VERSION);
				clear();
				return Optional.empty();
			}
			String access = props.getProperty("accessToken", "");
			String refresh = props.getProperty("refreshToken", "");
			if (access.isBlank() || refresh.isBlank()) {
				return Optional.empty();
			}
			return Optional.of(new Tokens(access, refresh));
		} catch (IOException e) {
			Blobcraft.LOGGER.warn("Failed to read Discord auth token store", e);
			return Optional.empty();
		}
	}

	public static void save(Tokens tokens) {
		Path path = storePath();
		try {
			Files.createDirectories(path.getParent());
			Properties props = new Properties();
			props.setProperty("scopesVersion", SCOPES_VERSION);
			props.setProperty("accessToken", tokens.accessToken());
			props.setProperty("refreshToken", tokens.refreshToken());
			try (var writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
				props.store(writer, "BlobCraft Discord Social SDK tokens — do not share");
			}
		} catch (IOException e) {
			Blobcraft.LOGGER.warn("Failed to write Discord auth token store", e);
		}
	}

	public static void clear() {
		try {
			Files.deleteIfExists(storePath());
		} catch (IOException e) {
			Blobcraft.LOGGER.warn("Failed to clear Discord auth token store", e);
		}
	}

	public record Tokens(String accessToken, String refreshToken) {
	}
}
