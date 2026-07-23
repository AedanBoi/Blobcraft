import { verifyDiscordIdentity } from "./auth.js";
import { checkRateLimit } from "./rateLimit.js";
import { PresenceRoom } from "./room.js";

export { PresenceRoom };

const MAX_ROOM_KEY = 200;

/**
 * Worker entry: rate-limit → Discord token verify → route WebSocket to room DO.
 *
 * Connect:
 *   wss://<host>/ws?room=<roomKey>&userId=<discordId>&displayName=<name>&minecraftUsername=<mc>&token=<oauthAccessToken>
 *
 * Or pass the token as `Authorization: Bearer <token>` instead of the query param.
 */
export default {
	/**
	 * @param {Request} request
	 * @param {{ PRESENCE_ROOM: DurableObjectNamespace }} env
	 * @returns {Promise<Response>}
	 */
	async fetch(request, env) {
		const url = new URL(request.url);

		if (request.method === "GET" && (url.pathname === "/" || url.pathname === "/health")) {
			return new Response(JSON.stringify({ ok: true, service: "blobcraft-presence" }), {
				headers: { "content-type": "application/json" },
			});
		}

		if (request.method === "POST" && url.pathname === "/provisional-token") {
			return handleProvisionalToken(request, env);
		}

		if (url.pathname !== "/ws") {
			return new Response("Not found", { status: 404 });
		}

		if (request.headers.get("Upgrade") !== "websocket") {
			return new Response("Expected WebSocket upgrade on /ws", { status: 426 });
		}

		const ip =
			request.headers.get("CF-Connecting-IP") ||
			request.headers.get("X-Forwarded-For")?.split(",")[0]?.trim() ||
			"unknown";
		const rate = checkRateLimit(ip);
		if (!rate.allowed) {
			return new Response("Rate limited", { status: 429 });
		}

		const roomKey = sanitizeRoomKey(url.searchParams.get("room"));
		if (!roomKey) {
			return new Response("Missing or invalid room", { status: 400 });
		}

		const claimedUserId = String(url.searchParams.get("userId") || "").trim();
		const displayName = String(url.searchParams.get("displayName") || "Player").trim();
		const minecraftUsername = String(url.searchParams.get("minecraftUsername") || "").trim();
		const token = extractToken(request, url);
		if (!claimedUserId || !token) {
			return new Response("Missing userId or token", { status: 401 });
		}

		const verified = await verifyDiscordIdentity(token, claimedUserId);
		if (!verified.ok) {
			return new Response(`Auth failed: ${verified.reason}`, { status: verified.status });
		}

		// Prefer Discord's display name if the client sent something empty/odd.
		const safeName = displayName || verified.username;

		const id = env.PRESENCE_ROOM.idFromName(roomKey);
		const stub = env.PRESENCE_ROOM.get(id);

		const forwardUrl = new URL(request.url);
		forwardUrl.searchParams.set("userId", verified.userId);
		forwardUrl.searchParams.set("displayName", safeName);
		forwardUrl.searchParams.set("minecraftUsername", minecraftUsername);
		// Never forward the OAuth token into the DO URL.
		forwardUrl.searchParams.delete("token");

		return stub.fetch(
			new Request(forwardUrl.toString(), {
				headers: request.headers,
			}),
		);
	},
};

/**
 * Mints a provisional (guest) Discord account token via Discord's bot-token endpoint,
 * keyed to the player's Minecraft UUID. Requires the DISCORD_BOT_TOKEN secret.
 *
 * @param {Request} request
 * @param {{ DISCORD_BOT_TOKEN?: string }} env
 * @returns {Promise<Response>}
 */
async function handleProvisionalToken(request, env) {
	const ip =
		request.headers.get("CF-Connecting-IP") ||
		request.headers.get("X-Forwarded-For")?.split(",")[0]?.trim() ||
		"unknown";
	const rate = checkRateLimit(ip);
	if (!rate.allowed) {
		return jsonError(429, "rate_limited");
	}

	if (!env.DISCORD_BOT_TOKEN) {
		return jsonError(503, "provisional_auth_not_configured");
	}

	let body;
	try {
		body = await request.json();
	} catch {
		return jsonError(400, "invalid_json");
	}

	const externalUserId = String(body?.externalUserId || "").trim().toLowerCase();
	const displayName = String(body?.displayName || "").trim().slice(0, 32);
	// Minecraft account UUID, with or without dashes.
	if (!/^[0-9a-f]{8}-?[0-9a-f]{4}-?[0-9a-f]{4}-?[0-9a-f]{4}-?[0-9a-f]{12}$/.test(externalUserId)) {
		return jsonError(400, "invalid_external_user_id");
	}

	/** @type {{ external_user_id: string, preferred_global_name?: string }} */
	const payload = { external_user_id: externalUserId };
	if (displayName) {
		payload.preferred_global_name = displayName;
	}

	let discordResponse;
	try {
		discordResponse = await fetch("https://discord.com/api/v10/partner-sdk/token/bot", {
			method: "POST",
			headers: {
				"content-type": "application/json",
				authorization: `Bot ${env.DISCORD_BOT_TOKEN}`,
			},
			body: JSON.stringify(payload),
		});
	} catch {
		return jsonError(502, "discord_unreachable");
	}

	if (!discordResponse.ok) {
		const detail = await discordResponse.text().catch(() => "");
		console.log(`provisional-token: discord returned ${discordResponse.status}: ${detail.slice(0, 300)}`);
		return jsonError(502, `discord_http_${discordResponse.status}`);
	}

	let data;
	try {
		data = await discordResponse.json();
	} catch {
		return jsonError(502, "discord_bad_json");
	}

	return new Response(
		JSON.stringify({
			access_token: data.access_token || "",
			expires_in: data.expires_in || 3600,
		}),
		{ headers: { "content-type": "application/json" } },
	);
}

/**
 * @param {number} status
 * @param {string} reason
 * @returns {Response}
 */
function jsonError(status, reason) {
	return new Response(JSON.stringify({ error: reason }), {
		status,
		headers: { "content-type": "application/json" },
	});
}

/**
 * @param {Request} request
 * @param {URL} url
 * @returns {string}
 */
function extractToken(request, url) {
	const fromQuery = url.searchParams.get("token");
	if (fromQuery) {
		return String(fromQuery).trim();
	}
	const header = request.headers.get("Authorization") || "";
	const match = /^Bearer\s+(.+)$/i.exec(header.trim());
	return match ? match[1].trim() : "";
}

/**
 * @param {string | null} raw
 * @returns {string}
 */
function sanitizeRoomKey(raw) {
	if (!raw) {
		return "";
	}
	const trimmed = String(raw).trim();
	if (!trimmed || trimmed.length > MAX_ROOM_KEY) {
		return "";
	}
	// Reject control characters / path traversal noise.
	if (/[\u0000-\u001f\u007f]/.test(trimmed)) {
		return "";
	}
	return trimmed;
}
