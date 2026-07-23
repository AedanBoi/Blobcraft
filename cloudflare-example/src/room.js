/**
 * One Durable Object instance = one Minecraft server/sub-instance "room".
 * Uses Cloudflare WebSocket Hibernation (acceptWebSocket + handler methods).
 * Membership lives in WebSocket attachments only — not persisted DO storage.
 */

const MAX_DISPLAY_NAME = 64;
const MAX_MC_USERNAME = 16;
const MAX_SECRET = 128;
const PING_JSON = JSON.stringify({ type: "ping" });
const PONG_JSON = JSON.stringify({ type: "pong" });

export class PresenceRoom {
	/** @param {DurableObjectState} state */
	constructor(state) {
		this.state = state;
		// Auto-reply to heartbeats without waking the DO from hibernation.
		this.state.setWebSocketAutoResponse(
			new WebSocketRequestResponsePair(PING_JSON, PONG_JSON),
		);
	}

	/**
	 * @param {Request} request
	 * @returns {Promise<Response>}
	 */
	async fetch(request) {
		if (request.headers.get("Upgrade") !== "websocket") {
			return new Response("Expected WebSocket", { status: 426 });
		}

		const url = new URL(request.url);
		const userId = String(url.searchParams.get("userId") || "").trim();
		let displayName = String(url.searchParams.get("displayName") || "Player").trim();
		let minecraftUsername = String(url.searchParams.get("minecraftUsername") || "").trim();
		if (!userId) {
			return new Response("Missing userId", { status: 400 });
		}
		if (displayName.length > MAX_DISPLAY_NAME) {
			displayName = displayName.slice(0, MAX_DISPLAY_NAME);
		}
		if (minecraftUsername.length > MAX_MC_USERNAME) {
			minecraftUsername = minecraftUsername.slice(0, MAX_MC_USERNAME);
		}

		// Drop any prior sockets for this Discord user (reconnect / duplicate client).
		for (const existing of this.state.getWebSockets()) {
			const meta = existing.deserializeAttachment();
			if (meta && meta.userId === userId) {
				try {
					existing.close(4000, "replaced");
				} catch {
					/* ignore */
				}
			}
		}

		const pair = new WebSocketPair();
		const client = pair[0];
		const server = pair[1];

		this.state.acceptWebSocket(server);
		server.serializeAttachment({ userId, displayName, minecraftUsername });

		const member = { userId, displayName, minecraftUsername };
		this.broadcastExcept(server, { type: "member_joined", member });
		server.send(JSON.stringify({ type: "members", members: this.listMembers() }));

		console.log(
			`PresenceRoom accept userId=${userId} mc=${minecraftUsername || "-"} members=${this.listMembers().length}`,
		);

		return new Response(null, { status: 101, webSocket: client });
	}

	/**
	 * @param {WebSocket} ws
	 * @param {string | ArrayBuffer} message
	 */
	async webSocketMessage(ws, message) {
		const text = typeof message === "string" ? message : new TextDecoder().decode(message);
		let payload;
		try {
			payload = JSON.parse(text);
		} catch {
			ws.send(JSON.stringify({ type: "error", message: "invalid_json" }));
			return;
		}

		if (!payload || !payload.type) {
			ws.send(JSON.stringify({ type: "error", message: "missing_type" }));
			return;
		}

		switch (payload.type) {
			case "ping":
				ws.send(PONG_JSON);
				return;
			case "pong":
				return;
			case "invite":
			case "lobby_invite":
				this.handleLobbyInvite(ws, payload);
				return;
			case "lobby_invite_declined":
				this.handleLobbyInviteDeclined(ws, payload);
				return;
			default:
				ws.send(JSON.stringify({ type: "error", message: "unknown_type" }));
		}
	}

	/**
	 * Targeted provisional-lobby invite relay.
	 * @param {WebSocket} ws
	 * @param {object} payload
	 */
	handleLobbyInvite(ws, payload) {
		const from = ws.deserializeAttachment();
		if (!from || !from.userId) {
			ws.close(4001, "no_identity");
			return;
		}

		const toUserId = payload.toUserId != null ? String(payload.toUserId).trim() : "";
		const secret = payload.secret != null ? String(payload.secret) : "";
		const fromDisplayName =
			payload.fromDisplayName != null && String(payload.fromDisplayName).trim()
				? String(payload.fromDisplayName).trim().slice(0, MAX_DISPLAY_NAME)
				: from.displayName || "Player";
		const hasVoice = payload.hasVoice !== false;

		if (!toUserId || !secret || secret.length > MAX_SECRET) {
			ws.send(JSON.stringify({ type: "error", message: "invalid_invite", code: "invalid_invite" }));
			return;
		}
		if (toUserId === from.userId) {
			ws.send(JSON.stringify({ type: "error", message: "invite_self", code: "invite_self" }));
			return;
		}

		const target = this.findSocketByUserId(toUserId);
		if (!target) {
			ws.send(
				JSON.stringify({
					type: "error",
					message: "target_not_in_room",
					code: "target_not_in_room",
					toUserId,
				}),
			);
			return;
		}

		target.send(
			JSON.stringify({
				type: "lobby_invite",
				fromUserId: from.userId,
				fromDisplayName,
				toUserId,
				secret,
				hasVoice: !!hasVoice,
			}),
		);
		ws.send(
			JSON.stringify({
				type: "lobby_invite_sent",
				toUserId,
			}),
		);
	}

	/**
	 * Decline notice back to the original inviter.
	 * @param {WebSocket} ws
	 * @param {object} payload
	 */
	handleLobbyInviteDeclined(ws, payload) {
		const from = ws.deserializeAttachment();
		if (!from || !from.userId) {
			ws.close(4001, "no_identity");
			return;
		}

		const toUserId = payload.toUserId != null ? String(payload.toUserId).trim() : "";
		if (!toUserId) {
			ws.send(JSON.stringify({ type: "error", message: "invalid_decline", code: "invalid_decline" }));
			return;
		}
		if (toUserId === from.userId) {
			return;
		}

		const target = this.findSocketByUserId(toUserId);
		if (!target) {
			// Inviter already left — nothing to deliver; not an error for the decliner.
			return;
		}

		target.send(
			JSON.stringify({
				type: "lobby_invite_declined",
				fromUserId: from.userId,
				fromDisplayName: from.displayName || "Player",
				toUserId,
			}),
		);
	}

	/**
	 * @param {WebSocket} ws
	 * @param {number} code
	 * @param {string} reason
	 * @param {boolean} wasClean
	 */
	async webSocketClose(ws, code, reason, wasClean) {
		const meta = ws.deserializeAttachment();
		console.log(
			`PresenceRoom close userId=${meta?.userId ?? "?"} code=${code} reason=${reason} clean=${wasClean}`,
		);
		// 4000 = replaced by a newer connection for the same Discord user.
		if (code === 4000) {
			return;
		}
		this.onLeave(ws);
	}

	/**
	 * @param {WebSocket} ws
	 * @param {unknown} error
	 */
	async webSocketError(ws, error) {
		const meta = ws.deserializeAttachment();
		console.error(`PresenceRoom error userId=${meta?.userId ?? "?"}`, error);
		this.onLeave(ws);
	}

	/** @param {WebSocket} ws */
	onLeave(ws) {
		const meta = ws.deserializeAttachment();
		if (!meta || !meta.userId) {
			return;
		}
		if (this.findSocketByUserId(meta.userId)) {
			return;
		}
		this.broadcastAll({ type: "member_left", userId: meta.userId });
	}

	/** @returns {{ userId: string, displayName: string, minecraftUsername: string }[]} */
	listMembers() {
		const out = [];
		const seen = new Set();
		for (const ws of this.state.getWebSockets()) {
			const meta = ws.deserializeAttachment();
			if (!meta || !meta.userId || seen.has(meta.userId)) {
				continue;
			}
			seen.add(meta.userId);
			out.push({
				userId: meta.userId,
				displayName: meta.displayName || "Player",
				minecraftUsername: meta.minecraftUsername || "",
			});
		}
		return out;
	}

	/**
	 * @param {string} userId
	 * @returns {WebSocket | null}
	 */
	findSocketByUserId(userId) {
		for (const ws of this.state.getWebSockets()) {
			const meta = ws.deserializeAttachment();
			if (meta && meta.userId === userId) {
				return ws;
			}
		}
		return null;
	}

	/**
	 * @param {WebSocket} except
	 * @param {object} payload
	 */
	broadcastExcept(except, payload) {
		const raw = JSON.stringify(payload);
		for (const ws of this.state.getWebSockets()) {
			if (ws !== except) {
				try {
					ws.send(raw);
				} catch {
					/* ignore broken peer */
				}
			}
		}
	}

	/** @param {object} payload */
	broadcastAll(payload) {
		const raw = JSON.stringify(payload);
		for (const ws of this.state.getWebSockets()) {
			try {
				ws.send(raw);
			} catch {
				/* ignore */
			}
		}
	}
}
