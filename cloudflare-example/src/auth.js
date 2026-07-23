/**
 * Verifies a Discord OAuth access token against Discord's own API and confirms
 * the returned user id matches the caller's claimed identity.
 */

const DISCORD_ME = "https://discord.com/api/v10/users/@me";
const DISCORD_OAUTH_ME = "https://discord.com/api/v10/oauth2/@me";

/**
 * @param {string} accessToken
 * @param {string} claimedUserId
 * @returns {Promise<{ ok: true, userId: string, username: string } | { ok: false, status: number, reason: string }>}
 */
export async function verifyDiscordIdentity(accessToken, claimedUserId) {
	if (!accessToken || typeof accessToken !== "string") {
		return { ok: false, status: 401, reason: "missing_token" };
	}
	if (!claimedUserId || typeof claimedUserId !== "string") {
		return { ok: false, status: 400, reason: "missing_user_id" };
	}

	const primary = await fetchUser(DISCORD_ME, accessToken, (body) => body);
	// Provisional (guest) tokens are scoped to sdk.social_layer only and may be
	// rejected by /users/@me — /oauth2/@me describes the authorization instead.
	const result = primary.ok || primary.reason !== "invalid_token"
		? primary
		: await fetchUser(DISCORD_OAUTH_ME, accessToken, (body) => body?.user);

	if (!result.ok) {
		return result;
	}

	if (result.userId !== String(claimedUserId)) {
		return { ok: false, status: 401, reason: "user_id_mismatch" };
	}
	return result;
}

/**
 * @param {string} endpoint
 * @param {string} accessToken
 * @param {(body: any) => any} pickUser
 * @returns {Promise<{ ok: true, userId: string, username: string } | { ok: false, status: number, reason: string }>}
 */
async function fetchUser(endpoint, accessToken, pickUser) {
	let response;
	try {
		response = await fetch(endpoint, {
			headers: {
				Authorization: `Bearer ${accessToken}`,
				"User-Agent": "BlobCraft-Presence/1.0",
			},
		});
	} catch {
		return { ok: false, status: 502, reason: "discord_unreachable" };
	}

	if (response.status === 401 || response.status === 403) {
		return { ok: false, status: 401, reason: "invalid_token" };
	}
	if (!response.ok) {
		return { ok: false, status: 502, reason: `discord_http_${response.status}` };
	}

	let body;
	try {
		body = await response.json();
	} catch {
		return { ok: false, status: 502, reason: "discord_bad_json" };
	}

	const user = pickUser(body);
	const actualId = user && user.id != null ? String(user.id) : "";
	if (!actualId) {
		return { ok: false, status: 401, reason: "invalid_token" };
	}

	const username =
		(user.global_name && String(user.global_name)) ||
		(user.username && String(user.username)) ||
		"Player";

	return { ok: true, userId: actualId, username };
}
