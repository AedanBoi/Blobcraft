package com.blob.blobcraft.client.discord;

/**
 * A Discord guild channel (for autocomplete / linked-channel messaging).
 */
public record DiscordChannel(
		long id,
		String name,
		int type,
		boolean linkable,
		boolean publicWritable,
		Long linkedLobbyId
) {
	public String suggestion() {
		return name == null ? Long.toString(id) : name;
	}

	public boolean matches(String input) {
		if (input == null || input.isBlank()) {
			return true;
		}
		String needle = DiscordGuild.normalize(input);
		return DiscordGuild.normalize(name).startsWith(needle) || Long.toString(id).equals(input.trim());
	}
}
