package com.blob.blobcraft.client.discord.bot;

import com.blob.blobcraft.Blobcraft;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Persists unlocked (provisioned) guild channels under
 * {@code <gameDir>/blobcraft/discord/unlocked-channels.json}.
 */
public final class UnlockedChannelStore {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Type LIST_TYPE = new TypeToken<List<UnlockedChannel>>() {
	}.getType();
	private static final String FILE_NAME = "unlocked-channels.json";

	private static List<UnlockedChannel> CACHE = new ArrayList<>();

	private UnlockedChannelStore() {
	}

	public static Path path() {
		return FabricLoader.getInstance()
				.getGameDir()
				.resolve("blobcraft")
				.resolve("discord")
				.resolve(FILE_NAME);
	}

	public static void load() {
		Path file = path();
		if (!Files.isRegularFile(file)) {
			CACHE = new ArrayList<>();
			return;
		}
		try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			List<UnlockedChannel> loaded = GSON.fromJson(reader, LIST_TYPE);
			CACHE = loaded != null ? new ArrayList<>(loaded) : new ArrayList<>();
		} catch (IOException e) {
			Blobcraft.LOGGER.warn("Failed to load unlocked channels", e);
			CACHE = new ArrayList<>();
		}
	}

	public static void save() {
		Path file = path();
		try {
			Files.createDirectories(file.getParent());
			try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
				GSON.toJson(CACHE, LIST_TYPE, writer);
			}
		} catch (IOException e) {
			Blobcraft.LOGGER.warn("Failed to save unlocked channels", e);
		}
	}

	public static List<UnlockedChannel> all() {
		return List.copyOf(CACHE);
	}

	public static Optional<UnlockedChannel> findByChannelId(long channelId) {
		return CACHE.stream().filter(c -> c.channelId == channelId).findFirst();
	}

	public static void upsert(UnlockedChannel channel) {
		CACHE.removeIf(c -> c.channelId == channel.channelId);
		CACHE.add(channel);
		save();
	}

	public static void updateMembers(long channelId, List<AllowlistedMember> members) {
		for (int i = 0; i < CACHE.size(); i++) {
			UnlockedChannel c = CACHE.get(i);
			if (c.channelId == channelId) {
				c.members = members == null ? new ArrayList<>() : new ArrayList<>(members);
				save();
				return;
			}
		}
	}

	/** Pending allow-list before unlock (not yet provisioned). Also used after unlock for tooltips. */
	public static final class AllowlistedMember {
		public long userId;
		public String username = "";
		public String displayName = "";
		public String avatarUrl = "";

		public AllowlistedMember() {
		}

		public AllowlistedMember(long userId, String username, String displayName, String avatarUrl) {
			this.userId = userId;
			this.username = username == null ? "" : username;
			this.displayName = displayName == null ? "" : displayName;
			this.avatarUrl = avatarUrl == null ? "" : avatarUrl;
		}

		public String label() {
			if (displayName != null && !displayName.isBlank()) {
				return displayName;
			}
			if (username != null && !username.isBlank()) {
				return username;
			}
			return Long.toString(userId);
		}
	}

	public static final class UnlockedChannel {
		public long guildId;
		public String guildName = "";
		public long channelId;
		public String channelName = "";
		public long lobbyId;
		public String secret = "";
		public List<AllowlistedMember> members = new ArrayList<>();

		public UnlockedChannel() {
		}
	}
}
