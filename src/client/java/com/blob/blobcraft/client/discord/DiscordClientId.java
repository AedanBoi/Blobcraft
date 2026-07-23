package com.blob.blobcraft.client.discord;

/**
 * Discord Application (Client) ID for Public Client / PKCE auth.
 * <p>
 * This is a numeric snowflake ({@code uint64_t} / Java {@code long}), not a String —
 * matching {@code Discord_AuthorizationArgs_SetClientId} in {@code cdiscord.h}.
 * <p>
 * Never embed a Client Secret — this app uses Public Client mode.
 * <p>
 * Portal checklist:
 * <ol>
 *   <li>Discord Developer Portal → your application</li>
 *   <li>Enable Discord Social SDK access</li>
 *   <li>OAuth2 → enable <b>Public Client</b></li>
 *   <li>Paste the Application (Client) ID below as a {@code long} literal (suffix {@code L})</li>
 * </ol>
 */
public final class DiscordClientId {
	/** Application ID from the Discord Developer Portal (snowflake). */
	public static final long CLIENT_ID = 1527420989737271346L;

	public static boolean isConfigured() {
		return CLIENT_ID != 0L;
	}

	private DiscordClientId() {
	}
}
