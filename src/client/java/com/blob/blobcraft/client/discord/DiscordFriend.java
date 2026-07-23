package com.blob.blobcraft.client.discord;

import com.blob.blobcraft.client.discord.jna.CDiscord;

/**
 * A Discord friend usable for autocomplete, {@code /send}, and the chat hub.
 */
public record DiscordFriend(
		long userId,
		String username,
		String displayName,
		int status,
		String avatarUrl
) {
	public DiscordFriend(long userId, String username, String displayName) {
		this(userId, username, displayName, CDiscord.STATUS_TYPE_OFFLINE, "");
	}

	public String suggestion() {
		return username == null || username.isBlank() ? displayName : username;
	}

	public String label() {
		if (displayName != null && !displayName.isBlank()) {
			return displayName;
		}
		return username == null || username.isBlank() ? "Friend" : username;
	}

	public boolean matches(String input) {
		if (input == null || input.isBlank()) {
			return true;
		}
		String needle = input.toLowerCase();
		return (username != null && username.toLowerCase().startsWith(needle))
				|| (displayName != null && displayName.toLowerCase().startsWith(needle));
	}

	/** Sort key: online-ish first, then display name. */
	public int presenceRank() {
		return switch (status) {
			case CDiscord.STATUS_TYPE_ONLINE, CDiscord.STATUS_TYPE_STREAMING -> 0;
			case CDiscord.STATUS_TYPE_IDLE -> 1;
			case CDiscord.STATUS_TYPE_DND -> 2;
			default -> 3;
		};
	}
}
