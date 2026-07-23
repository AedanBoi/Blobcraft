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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.OptionalInt;

/**
 * Per-conversation color overrides (per friend DM / per linked channel):
 * pop-out chat box, notification popup, and hub chat panel. A missing value
 * means "use the default configured color".
 * Stored at {@code <gameDir>/blobcraft/discord/conversation-colors.json}.
 */
public final class ConversationColors {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Object LOCK = new Object();

	/** Keyed by "dm:<id>" or "lobby:<id>". */
	private static final Map<String, Entry> ENTRIES = new LinkedHashMap<>();

	private ConversationColors() {
	}

	public enum Slot {
		POP_OUT,
		NOTIFICATION,
		HUB_CHAT
	}

	public static Path path() {
		return FabricLoader.getInstance().getGameDir()
				.resolve("blobcraft")
				.resolve("discord")
				.resolve("conversation-colors.json");
	}

	public static void load() {
		Path file = path();
		if (!Files.isRegularFile(file)) {
			return;
		}
		try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			Data data = GSON.fromJson(reader, Data.class);
			if (data == null || data.colors == null) {
				return;
			}
			synchronized (LOCK) {
				ENTRIES.clear();
				for (Map.Entry<String, Entry> entry : data.colors.entrySet()) {
					if (entry.getKey() != null && entry.getValue() != null) {
						ENTRIES.put(entry.getKey(), entry.getValue());
					}
				}
			}
		} catch (IOException e) {
			Blobcraft.LOGGER.warn("Failed to load conversation-colors.json", e);
		}
	}

	public static void save() {
		Path file = path();
		try {
			Files.createDirectories(file.getParent());
			Data data = new Data();
			synchronized (LOCK) {
				data.colors = new LinkedHashMap<>(ENTRIES);
			}
			try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
				GSON.toJson(data, writer);
			}
		} catch (IOException e) {
			Blobcraft.LOGGER.warn("Failed to save conversation-colors.json", e);
		}
	}

	/** Override RGB for the slot, or empty when the default color should be used. */
	public static OptionalInt color(ReplyTarget target, Slot slot) {
		String key = key(target);
		if (key == null) {
			return OptionalInt.empty();
		}
		synchronized (LOCK) {
			Entry entry = ENTRIES.get(key);
			Integer value = entry == null ? null : entry.get(slot);
			return value == null ? OptionalInt.empty() : OptionalInt.of(value & 0xFFFFFF);
		}
	}

	/** Sets (or clears with {@code null}) the override for a slot, then persists. */
	public static void setColor(ReplyTarget target, Slot slot, Integer rgbOrNull) {
		setColorTransient(target, slot, rgbOrNull);
		save();
	}

	/**
	 * In-memory update without a disk write — used while dragging in the color picker;
	 * the owning popup calls {@link #save()} when it closes.
	 */
	public static void setColorTransient(ReplyTarget target, Slot slot, Integer rgbOrNull) {
		String key = key(target);
		if (key == null) {
			return;
		}
		synchronized (LOCK) {
			Entry entry = ENTRIES.computeIfAbsent(key, k -> new Entry());
			entry.set(slot, rgbOrNull == null ? null : rgbOrNull & 0xFFFFFF);
			if (entry.isEmpty()) {
				ENTRIES.remove(key);
			}
		}
	}

	/** Drops all DM color overrides (keys carry friend user IDs; used when unlinking Discord). */
	public static void clearDmEntries() {
		synchronized (LOCK) {
			ENTRIES.keySet().removeIf(key -> key.startsWith("dm:"));
		}
		save();
	}

	private static String key(ReplyTarget target) {
		if (target == null || !target.isValid()) {
			return null;
		}
		return target.kind().name().toLowerCase() + ":" + target.id();
	}

	private static final class Entry {
		Integer popOut;
		Integer notification;
		Integer hubChat;

		Integer get(Slot slot) {
			return switch (slot) {
				case POP_OUT -> popOut;
				case NOTIFICATION -> notification;
				case HUB_CHAT -> hubChat;
			};
		}

		void set(Slot slot, Integer value) {
			switch (slot) {
				case POP_OUT -> popOut = value;
				case NOTIFICATION -> notification = value;
				case HUB_CHAT -> hubChat = value;
			}
		}

		boolean isEmpty() {
			return popOut == null && notification == null && hubChat == null;
		}
	}

	private static final class Data {
		Map<String, Entry> colors = new LinkedHashMap<>();
	}
}
