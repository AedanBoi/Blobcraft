package com.blob.blobcraft.client.presence;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Live "who's in this room" roster for a future UI screen.
 * Thread-safe: WebSocket callbacks may update off the render thread.
 */
public final class PresenceRoster {
	private final Object lock = new Object();
	private final Map<String, PresenceMember> members = new LinkedHashMap<>();
	private String roomKey = "";
	private boolean connected;

	public void setRoomKey(String roomKey) {
		synchronized (lock) {
			this.roomKey = roomKey == null ? "" : roomKey;
		}
	}

	public String getRoomKey() {
		synchronized (lock) {
			return roomKey;
		}
	}

	public void setConnected(boolean connected) {
		synchronized (lock) {
			this.connected = connected;
			// Do not clear members on transient disconnect — wait for replaceAll / member_left / clear().
		}
	}

	/** Look up a display name for leave chat (may be absent if already removed). */
	public String displayNameOf(String userId) {
		if (userId == null || userId.isBlank()) {
			return "";
		}
		synchronized (lock) {
			PresenceMember m = members.get(userId);
			return m != null ? m.displayName() : "";
		}
	}

	public boolean isConnected() {
		synchronized (lock) {
			return connected;
		}
	}

	public void replaceAll(List<PresenceMember> next) {
		synchronized (lock) {
			members.clear();
			if (next != null) {
				for (PresenceMember m : next) {
					if (m != null && !m.userId().isBlank()) {
						members.put(m.userId(), m);
					}
				}
			}
		}
	}

	public void memberJoined(PresenceMember member) {
		if (member == null || member.userId().isBlank()) {
			return;
		}
		synchronized (lock) {
			members.put(member.userId(), member);
		}
	}

	public void memberLeft(String userId) {
		if (userId == null || userId.isBlank()) {
			return;
		}
		synchronized (lock) {
			members.remove(userId);
		}
	}

	public void clear() {
		synchronized (lock) {
			members.clear();
			connected = false;
			roomKey = "";
		}
	}

	/** Snapshot for UI consumption. */
	public List<PresenceMember> getMembers() {
		synchronized (lock) {
			return Collections.unmodifiableList(new ArrayList<>(members.values()));
		}
	}

	public int size() {
		synchronized (lock) {
			return members.size();
		}
	}

	/** Case-insensitive match against any member's Minecraft username. */
	public boolean hasMinecraftUsername(String username) {
		if (username == null || username.isBlank()) {
			return false;
		}
		String needle = username.trim().toLowerCase(Locale.ROOT);
		synchronized (lock) {
			for (PresenceMember m : members.values()) {
				if (m.minecraftUsername() != null
						&& !m.minecraftUsername().isBlank()
						&& m.minecraftUsername().toLowerCase(Locale.ROOT).equals(needle)) {
					return true;
				}
			}
			return false;
		}
	}

	/** Lowercased Minecraft usernames currently in the room (for tab-list checks). */
	public Set<String> minecraftUsernamesLower() {
		synchronized (lock) {
			java.util.HashSet<String> out = new java.util.HashSet<>();
			for (PresenceMember m : members.values()) {
				if (m.minecraftUsername() != null && !m.minecraftUsername().isBlank()) {
					out.add(m.minecraftUsername().toLowerCase(Locale.ROOT));
				}
			}
			return Collections.unmodifiableSet(out);
		}
	}
}
