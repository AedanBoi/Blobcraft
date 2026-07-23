package com.blob.blobcraft.client.discord.bot;

import com.blob.blobcraft.Blobcraft;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Local-only bot token storage under {@code <gameDir>/blobcraft/discord/bot-credentials.json}.
 * Never bundle this in the mod JAR.
 */
public final class BotCredentialsStore {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final String FILE_NAME = "bot-credentials.json";

	private BotCredentialsStore() {
	}

	public static Path path() {
		return FabricLoader.getInstance()
				.getGameDir()
				.resolve("blobcraft")
				.resolve("discord")
				.resolve(FILE_NAME);
	}

	public static Optional<String> loadToken() {
		Path file = path();
		if (!Files.isRegularFile(file)) {
			return Optional.empty();
		}
		try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			Data data = GSON.fromJson(reader, Data.class);
			if (data == null || data.botToken == null || data.botToken.isBlank()) {
				return Optional.empty();
			}
			return Optional.of(data.botToken.trim());
		} catch (IOException e) {
			Blobcraft.LOGGER.warn("Failed to read bot credentials", e);
			return Optional.empty();
		}
	}

	public static void saveToken(String botToken) {
		Path file = path();
		try {
			Files.createDirectories(file.getParent());
			Data data = new Data();
			data.botToken = botToken == null ? "" : botToken.trim();
			try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
				GSON.toJson(data, writer);
			}
		} catch (IOException e) {
			Blobcraft.LOGGER.warn("Failed to save bot credentials", e);
		}
	}

	public static void clear() {
		try {
			Files.deleteIfExists(path());
		} catch (IOException e) {
			Blobcraft.LOGGER.warn("Failed to clear bot credentials", e);
		}
	}

	private static final class Data {
		@SuppressWarnings("unused")
		String _comment = "BlobCraft Discord bot token — DO NOT SHARE or commit";
		String botToken = "";
	}
}
