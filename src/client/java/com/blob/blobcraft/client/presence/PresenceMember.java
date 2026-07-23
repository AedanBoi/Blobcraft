package com.blob.blobcraft.client.presence;

/**
 * A Discord-identified member currently present in the same Minecraft room.
 *
 * @param userId       Discord snowflake as string
 * @param displayName  Discord display name
 * @param minecraftUsername in-game username (may be blank for older peers)
 */
public record PresenceMember(String userId, String displayName, String minecraftUsername) {
	public PresenceMember {
		userId = userId == null ? "" : userId;
		displayName = displayName == null || displayName.isBlank() ? "Player" : displayName;
		minecraftUsername = minecraftUsername == null ? "" : minecraftUsername.trim();
	}

	/** Convenience for Discord-only construction (tests / legacy). */
	public PresenceMember(String userId, String displayName) {
		this(userId, displayName, "");
	}
}
