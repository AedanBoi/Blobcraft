package com.blob.blobcraft.client.presence;

import com.blob.blobcraft.Blobcraft;
import com.blob.blobcraft.client.config.BlobcraftConfig;
import com.blob.blobcraft.client.discord.DiscordBootstrap;
import com.blob.blobcraft.client.discord.DiscordSession;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Wires Minecraft join/leave + Discord auth into the Cloudflare presence room,
 * and handles lobby invite create/join via the Discord Social SDK only.
 */
public final class PresenceBootstrap {
	private static final PresenceRoster ROSTER = new PresenceRoster();
	private static final PresenceWebSocketClient CLIENT = new PresenceWebSocketClient(ROSTER);
	private static final RoomKeyDebouncer ROOM_KEYS = new RoomKeyDebouncer();
	private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);

	/** Ticks to wait after join before first room connect (scoreboard often lags). */
	private static final int JOIN_GRACE_TICKS = 40;
	/** How often to re-check sub-instance / reconnect if needed. */
	private static final int ROOM_POLL_TICKS = 40;
	private static final long MAX_BACKOFF_MS = 60_000L;
	private static final long BASE_BACKOFF_MS = 2_000L;

	private static boolean inGame;
	private static int ticksSinceJoin;
	private static int pollCooldown;
	private static String activeRoomKey = "";
	private static String lastSkipReason = "";
	private static String lastCandidateLog = "";
	private static int reconnectAttempts;
	private static long nextReconnectAllowedAtMs;

	private PresenceBootstrap() {
	}

	public static PresenceRoster roster() {
		return ROSTER;
	}

	public static void init() {
		if (!REGISTERED.compareAndSet(false, true)) {
			return;
		}

		CLIENT.setInviteHandler(ProvisionalLobbySession::onLobbyInviteReceived);
		CLIENT.setInviteDeclinedHandler(declined ->
				ProvisionalLobbySession.onInviteDeclined(declined.fromUserId(), declined.fromDisplayName()));
		CLIENT.setInviteSentHandler(ProvisionalLobbySession::onInviteSentAck);
		CLIENT.setErrorHandler(err ->
				ProvisionalLobbySession.onPresenceError(err.code(), err.message(), err.toUserId()));
		CLIENT.setStatusHandler((ok, msg) -> {
			if (ok) {
				activeRoomKey = ROSTER.getRoomKey();
				reconnectAttempts = 0;
				nextReconnectAllowedAtMs = 0L;
				Blobcraft.LOGGER.info("Presence status: connected ({})", msg);
			} else {
				scheduleReconnectBackoff();
				Blobcraft.LOGGER.warn("Presence status: disconnected ({})", msg);
			}
		});

		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
			if (client.hasSingleplayerServer()) {
				inGame = false;
				return;
			}
			// Hypixel party summons / server transfers often re-fire JOIN without DISCONNECT.
			// Keep the presence socket if it is still healthy for the same logical session.
			boolean softRejoin = inGame;
			inGame = true;
			pollCooldown = 0;
			lastSkipReason = "";

			if (softRejoin) {
				ticksSinceJoin = JOIN_GRACE_TICKS;
				Blobcraft.LOGGER.info(
						"Presence: multiplayer rejoin without disconnect — preserving room state (active={}, open={})",
						activeRoomKey.isBlank() ? "(none)" : activeRoomKey,
						CLIENT.isOpen()
				);
				return;
			}

			ticksSinceJoin = 0;
			activeRoomKey = "";
			lastCandidateLog = "";
			reconnectAttempts = 0;
			nextReconnectAllowedAtMs = 0L;
			ROOM_KEYS.reset();
			Blobcraft.LOGGER.info("Presence: joined multiplayer server — waiting for Discord + room key");
		});

		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			inGame = false;
			ticksSinceJoin = 0;
			activeRoomKey = "";
			lastSkipReason = "";
			lastCandidateLog = "";
			reconnectAttempts = 0;
			nextReconnectAllowedAtMs = 0L;
			ROOM_KEYS.reset();
			CLIENT.disconnect();
			ROSTER.clear();
			if (ProvisionalLobbySession.isInLobby()) {
				ProvisionalLobbySession.leaveLobby("left minecraft server");
			}
			Blobcraft.LOGGER.info("Presence: left Minecraft server — WebSocket closed");
		});

		ClientTickEvents.END_CLIENT_TICK.register(PresenceBootstrap::onClientTick);
	}

	/**
	 * Create-lobby action for a future UI: mint a secret, CreateOrJoinLobby locally,
	 * and relay the secret to {@code targetDiscordUserId} over the presence socket.
	 */
	public static void createLobbyAndInvite(String targetDiscordUserId) {
		PresenceMember target = null;
		for (PresenceMember m : ROSTER.getMembers()) {
			if (m.userId().equals(targetDiscordUserId)) {
				target = m;
				break;
			}
		}
		if (target == null) {
			target = new PresenceMember(targetDiscordUserId, "Player", "");
		}
		ProvisionalLobbySession.invitePlayer(target, CLIENT);
	}

	public static PresenceWebSocketClient client() {
		return CLIENT;
	}

	private static void onClientTick(Minecraft client) {
		CLIENT.noteClientTick();
		if (!inGame || client == null || client.level == null || client.hasSingleplayerServer()) {
			return;
		}
		BlobcraftConfig config = BlobcraftConfig.get();
		if (!config.presenceEnabled) {
			skipOnce("presenceEnabled=false");
			if (CLIENT.isOpen() || CLIENT.isConnecting()) {
				CLIENT.disconnect();
				activeRoomKey = "";
			}
			return;
		}
		if (!PresenceVersionGate.isPresenceAllowed()) {
			skipOnce("version gate: " + PresenceVersionGate.disableReason());
			if (CLIENT.isOpen() || CLIENT.isConnecting()) {
				CLIENT.disconnect();
				activeRoomKey = "";
			}
			return;
		}
		if (config.presenceWsUrl == null || config.presenceWsUrl.isBlank()) {
			skipOnce("presenceWsUrl is empty — set it in config/blobcraft.json (e.g. wss://blobcraft-presence.example.workers.dev)");
			if (CLIENT.isOpen() || CLIENT.isConnecting()) {
				CLIENT.disconnect();
				activeRoomKey = "";
			}
			return;
		}

		ticksSinceJoin++;
		if (ticksSinceJoin < JOIN_GRACE_TICKS) {
			return;
		}

		if (pollCooldown > 0) {
			pollCooldown--;
			return;
		}
		pollCooldown = ROOM_POLL_TICKS;

		DiscordSession session = DiscordBootstrap.getSession();
		if (session == null || !session.isReady() || session.getSelfUserId() == 0L) {
			skipOnce("Discord session not ready yet");
			return;
		}
		// Live in-memory token: valid for linked accounts and short-lived guest tokens alike.
		String accessToken = session.currentAccessToken();
		if (accessToken.isBlank()) {
			skipOnce("no live Discord access token yet");
			return;
		}

		String detected = ServerInstanceDetector.detectRoomKey(client);
		if (detected.isBlank()) {
			skipOnce("no multiplayer server address detected yet");
			return;
		}

		String previousStable = ROOM_KEYS.stableKey();
		String roomKey = ROOM_KEYS.observe(detected);
		logCandidateProgress(detected, roomKey, previousStable);

		if (roomKey.isBlank()) {
			// Soft rejoin may have preserved a healthy socket — do not tear it down while debouncing.
			if (CLIENT.isOpen() && !activeRoomKey.isBlank()) {
				return;
			}
			skipOnce("waiting for room-key confirmation (" + RoomKeyDebouncer.CONFIRM_POLLS + " consistent polls)");
			return;
		}

		if (CLIENT.isConnecting()) {
			return;
		}

		if (roomKey.equals(activeRoomKey) && CLIENT.isOpen()) {
			return;
		}

		boolean roomChanged = !roomKey.equals(activeRoomKey);
		if (!roomChanged && !CLIENT.isOpen()) {
			long now = System.currentTimeMillis();
			if (now < nextReconnectAllowedAtMs) {
				return;
			}
		}

		// Same room + healthy socket: never reconnect (covers Hypixel soft rejoins).
		if (!roomChanged && CLIENT.isOpen()) {
			return;
		}

		if (roomChanged) {
			reconnectAttempts = 0;
			nextReconnectAllowedAtMs = 0L;
		}

		lastSkipReason = "";
		String mcUsername = "";
		if (client.getUser() != null && client.getUser().getName() != null) {
			mcUsername = client.getUser().getName();
		}
		Blobcraft.LOGGER.info(
				"Presence: connecting roomKey={} (detected={}) mcUser={} url={}",
				roomKey,
				detected,
				mcUsername,
				config.presenceWsUrl.trim()
		);
		CLIENT.connect(
				config.presenceWsUrl.trim(),
				roomKey,
				Long.toString(session.getSelfUserId()),
				session.getSelfDisplayName(),
				mcUsername,
				accessToken
		);
	}

	private static void logCandidateProgress(String detected, String stableAfter, String previousStable) {
		String candidate = ROOM_KEYS.candidateKey();
		int streak = ROOM_KEYS.candidateStreak();
		if (!candidate.isBlank() && streak > 0 && streak < RoomKeyDebouncer.CONFIRM_POLLS) {
			String marker = candidate + "#" + streak;
			if (!marker.equals(lastCandidateLog)) {
				lastCandidateLog = marker;
				Blobcraft.LOGGER.info(
						"Presence: room-key candidate={} ({}/{}) — not switching yet (stable={})",
						candidate,
						streak,
						RoomKeyDebouncer.CONFIRM_POLLS,
						previousStable.isBlank() ? "(none)" : previousStable
				);
			}
		} else if (!previousStable.isBlank() && !stableAfter.equals(previousStable)) {
			lastCandidateLog = "";
			Blobcraft.LOGGER.info("Presence: room key confirmed {} -> {}", previousStable, stableAfter);
		} else if (previousStable.isBlank() && !stableAfter.isBlank()) {
			lastCandidateLog = "";
			Blobcraft.LOGGER.info("Presence: room key confirmed {}", stableAfter);
		} else if (RoomKeyDebouncer.isBareAddressOf(detected, previousStable.isBlank() ? ROOM_KEYS.stableKey() : previousStable)
				|| RoomKeyDebouncer.isBareAddressOf(detected, ROOM_KEYS.stableKey())) {
			// observed sticky path; keep quiet unless debugging
		}
	}

	private static void scheduleReconnectBackoff() {
		reconnectAttempts++;
		long delay = Math.min(MAX_BACKOFF_MS, BASE_BACKOFF_MS * (1L << Math.min(reconnectAttempts - 1, 5)));
		nextReconnectAllowedAtMs = System.currentTimeMillis() + delay;
		Blobcraft.LOGGER.info("Presence: reconnect backoff {} ms (attempt {})", delay, reconnectAttempts);
	}

	private static void skipOnce(String reason) {
		if (reason.equals(lastSkipReason)) {
			return;
		}
		lastSkipReason = reason;
		Blobcraft.LOGGER.warn("Presence: not connecting — {}", reason);
	}

	public static String newLobbySecret() {
		return "blobcraft-" + UUID.randomUUID().toString().replace("-", "");
	}
}
