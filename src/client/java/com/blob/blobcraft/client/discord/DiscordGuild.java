package com.blob.blobcraft.client.discord;

/**
 * A Discord server (guild) the logged-in user is in.
 */
public record DiscordGuild(long id, String name) {
	public String suggestion() {
		return name == null ? Long.toString(id) : name;
	}

	public boolean matches(String input) {
		if (input == null || input.isBlank()) {
			return true;
		}
		String needle = normalize(input);
		return normalize(name).startsWith(needle) || Long.toString(id).equals(input.trim());
	}

	public static String normalize(String value) {
		return value == null ? "" : value.toLowerCase().replace(' ', '_');
	}
}
