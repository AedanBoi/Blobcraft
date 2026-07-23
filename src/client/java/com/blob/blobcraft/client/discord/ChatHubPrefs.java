package com.blob.blobcraft.client.discord;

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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Persisted chat-hub preferences: pinned friends and last-communication times.
 * Stored at {@code <gameDir>/blobcraft/discord/chat-hub.json}.
 */
public final class ChatHubPrefs {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Object LOCK = new Object();

	private static final Set<Long> PINNED = new LinkedHashSet<>();
	private static final Map<Long, Long> LAST_COMMUNICATION = new LinkedHashMap<>();

	private ChatHubPrefs() {
	}

	public static Path path() {
		return FabricLoader.getInstance().getGameDir()
				.resolve("blobcraft")
				.resolve("discord")
				.resolve("chat-hub.json");
	}

	public static void load() {
		Path file = path();
		if (!Files.isRegularFile(file)) {
			return;
		}
		try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			Data data = GSON.fromJson(reader, Data.class);
			if (data == null) {
				return;
			}
			synchronized (LOCK) {
				PINNED.clear();
				LAST_COMMUNICATION.clear();
				if (data.pinnedFriendIds != null) {
					for (Long id : data.pinnedFriendIds) {
						if (id != null && id != 0L) {
							PINNED.add(id);
						}
					}
				}
				if (data.lastCommunication != null) {
					for (Map.Entry<String, Long> entry : data.lastCommunication.entrySet()) {
						try {
							long userId = Long.parseLong(entry.getKey());
							Long at = entry.getValue();
							if (userId != 0L && at != null && at > 0L) {
								LAST_COMMUNICATION.put(userId, at);
							}
						} catch (NumberFormatException ignored) {
						}
					}
				}
			}
		} catch (IOException e) {
			Blobcraft.LOGGER.warn("Failed to load chat-hub.json", e);
		}
	}

	public static void save() {
		Path file = path();
		try {
			Files.createDirectories(file.getParent());
			Data data = new Data();
			synchronized (LOCK) {
				data.pinnedFriendIds = new ArrayList<>(PINNED);
				data.lastCommunication = new LinkedHashMap<>();
				for (Map.Entry<Long, Long> entry : LAST_COMMUNICATION.entrySet()) {
					data.lastCommunication.put(Long.toString(entry.getKey()), entry.getValue());
				}
			}
			try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
				GSON.toJson(data, writer);
			}
		} catch (IOException e) {
			Blobcraft.LOGGER.warn("Failed to save chat-hub.json", e);
		}
	}

	public static boolean isPinned(long userId) {
		synchronized (LOCK) {
			return PINNED.contains(userId);
		}
	}

	public static void setPinned(long userId, boolean pinned) {
		if (userId == 0L) {
			return;
		}
		synchronized (LOCK) {
			if (pinned) {
				PINNED.add(userId);
			} else {
				PINNED.remove(userId);
			}
		}
		save();
	}

	public static void togglePinned(long userId) {
		setPinned(userId, !isPinned(userId));
	}

	/** Milliseconds of last communication, or 0 if never. */
	public static long lastCommunication(long userId) {
		synchronized (LOCK) {
			return LAST_COMMUNICATION.getOrDefault(userId, 0L);
		}
	}

	/**
	 * Records a communication timestamp if newer than the stored value.
	 * Safe to call from Discord callback threads.
	 */
	public static void touchCommunication(long userId, long timestampMillis) {
		if (userId == 0L) {
			return;
		}
		long at = timestampMillis > 0L ? timestampMillis : System.currentTimeMillis();
		boolean changed;
		synchronized (LOCK) {
			long previous = LAST_COMMUNICATION.getOrDefault(userId, 0L);
			if (at <= previous) {
				return;
			}
			LAST_COMMUNICATION.put(userId, at);
			changed = true;
		}
		if (changed) {
			save();
		}
	}

	/** Wipes all pinned friends and communication history (used when unlinking Discord). */
	public static void clearAll() {
		synchronized (LOCK) {
			PINNED.clear();
			LAST_COMMUNICATION.clear();
		}
		save();
	}

	private static final class Data {
		List<Long> pinnedFriendIds = new ArrayList<>();
		Map<String, Long> lastCommunication = new LinkedHashMap<>();
	}
}
