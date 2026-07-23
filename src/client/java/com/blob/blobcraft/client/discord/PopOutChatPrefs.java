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
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Persisted pop-out chat panel layouts.
 * Stored at {@code <gameDir>/blobcraft/discord/pop-out-chats.json}.
 * Separate from friend-list sort pins in {@link ChatHubPrefs}.
 */
public final class PopOutChatPrefs {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Object LOCK = new Object();
	private static final int SCHEMA_VERSION = 1;

	private static List<PanelRecord> PANELS = new ArrayList<>();

	private PopOutChatPrefs() {
	}

	public static Path path() {
		return FabricLoader.getInstance().getGameDir()
				.resolve("blobcraft")
				.resolve("discord")
				.resolve("pop-out-chats.json");
	}

	public static void load() {
		Path file = path();
		if (!Files.isRegularFile(file)) {
			return;
		}
		try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			Data data = GSON.fromJson(reader, Data.class);
			if (data == null || data.panels == null) {
				return;
			}
			List<PanelRecord> loaded = new ArrayList<>();
			for (PanelRecord record : data.panels) {
				PanelRecord sanitized = sanitize(record);
				if (sanitized != null) {
					loaded.add(sanitized);
				}
			}
			synchronized (LOCK) {
				PANELS = loaded;
			}
		} catch (Exception e) {
			Blobcraft.LOGGER.warn("Failed to load pop-out-chats.json", e);
		}
	}

	public static void save() {
		Path file = path();
		try {
			Files.createDirectories(file.getParent());
			Data data = new Data();
			data.version = SCHEMA_VERSION;
			synchronized (LOCK) {
				data.panels = new ArrayList<>(PANELS);
			}
			Path temp = file.resolveSibling(file.getFileName() + ".tmp");
			try (Writer writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
				GSON.toJson(data, writer);
			}
			try {
				Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (IOException atomicFailed) {
				Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException e) {
			Blobcraft.LOGGER.warn("Failed to save pop-out-chats.json", e);
		}
	}

	public static List<PanelRecord> panels() {
		synchronized (LOCK) {
			return new ArrayList<>(PANELS);
		}
	}

	public static void replaceAll(List<PanelRecord> panels) {
		List<PanelRecord> next = new ArrayList<>();
		if (panels != null) {
			for (PanelRecord record : panels) {
				PanelRecord sanitized = sanitize(record);
				if (sanitized != null) {
					next.add(sanitized);
				}
			}
		}
		synchronized (LOCK) {
			PANELS = next;
		}
		save();
	}

	public static void upsert(PanelRecord record) {
		PanelRecord sanitized = sanitize(record);
		if (sanitized == null) {
			return;
		}
		synchronized (LOCK) {
			boolean replaced = false;
			for (int i = 0; i < PANELS.size(); i++) {
				PanelRecord existing = PANELS.get(i);
				if (sameTarget(existing, sanitized)) {
					PANELS.set(i, sanitized);
					replaced = true;
					break;
				}
			}
			if (!replaced) {
				PANELS.add(sanitized);
			}
		}
		save();
	}

	public static void remove(ReplyTarget target) {
		if (target == null || !target.isValid()) {
			return;
		}
		synchronized (LOCK) {
			PANELS.removeIf(record ->
					record.kind != null
							&& record.kind.equalsIgnoreCase(target.kind().name())
							&& parseId(record.id) == target.id());
		}
		save();
	}

	public static boolean sameTarget(PanelRecord a, PanelRecord b) {
		if (a == null || b == null || a.kind == null || b.kind == null) {
			return false;
		}
		return a.kind.equalsIgnoreCase(b.kind) && parseId(a.id) == parseId(b.id);
	}

	public static ReplyTarget toTarget(PanelRecord record) {
		if (record == null || record.kind == null) {
			return null;
		}
		long id = parseId(record.id);
		if (id == 0L) {
			return null;
		}
		if ("LOBBY".equalsIgnoreCase(record.kind)) {
			return ReplyTarget.lobby(id);
		}
		return ReplyTarget.dm(id);
	}

	private static PanelRecord sanitize(PanelRecord record) {
		if (record == null || record.kind == null) {
			return null;
		}
		long id = parseId(record.id);
		if (id == 0L) {
			return null;
		}
		String kind = "LOBBY".equalsIgnoreCase(record.kind) ? "LOBBY" : "DM";
		PanelRecord out = new PanelRecord();
		out.kind = kind;
		out.id = Long.toString(id);
		out.title = record.title == null || record.title.isBlank() ? "Discord" : record.title.trim();
		out.avatarUserId = record.avatarUserId;
		out.normalizedX = clamp01(record.normalizedX);
		out.normalizedY = clamp01(record.normalizedY);
		out.width = Math.max(0, record.width);
		out.height = Math.max(0, record.height);
		out.manualSize = record.manualSize;
		out.order = Math.max(0, record.order);
		return out;
	}

	private static long parseId(String id) {
		if (id == null || id.isBlank()) {
			return 0L;
		}
		try {
			return Long.parseLong(id.trim());
		} catch (NumberFormatException e) {
			return 0L;
		}
	}

	private static float clamp01(float value) {
		if (Float.isNaN(value) || Float.isInfinite(value)) {
			return 0f;
		}
		return Math.clamp(value, 0f, 1f);
	}

	public static final class PanelRecord {
		public String kind = "DM";
		public String id = "0";
		public String title = "Discord";
		public long avatarUserId;
		public float normalizedX = 0.05f;
		public float normalizedY = 0.2f;
		/** GUI pixels; 0 means use default width. */
		public int width;
		/** GUI pixels; meaningful only when {@link #manualSize} is true. */
		public int height;
		public boolean manualSize;
		public int order;
	}

	private static final class Data {
		int version = SCHEMA_VERSION;
		List<PanelRecord> panels = new ArrayList<>();
	}
}
