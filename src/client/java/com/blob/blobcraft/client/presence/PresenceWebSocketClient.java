package com.blob.blobcraft.client.presence;

import com.blob.blobcraft.Blobcraft;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Thin WebSocket client for the Cloudflare presence Worker.
 * Keepalive uses protocol-level {@link WebSocket#sendPing} on a dedicated daemon thread
 * that is independent of Minecraft's render/tick loop.
 */
public final class PresenceWebSocketClient implements WebSocket.Listener {
	private static final HttpClient HTTP = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(15))
			.build();
	/** Protocol ping interval — must stay well under the ~10s idle drop observed with Java HttpClient. */
	private static final long HEARTBEAT_SECONDS = 5L;
	private static final long HEARTBEAT_NANOS = TimeUnit.SECONDS.toNanos(HEARTBEAT_SECONDS);
	private static final byte[] PING_PAYLOAD = new byte[]{'b', 'c'};
	private static final long WARN_PING_GAP_MS = 7_500L;

	private final PresenceRoster roster;
	private final AtomicBoolean open = new AtomicBoolean(false);
	private final AtomicBoolean connecting = new AtomicBoolean(false);
	private final AtomicLong lastPongAtMs = new AtomicLong(0L);
	private final AtomicLong pingSeq = new AtomicLong(0L);
	private final AtomicLong lastPingAtMs = new AtomicLong(0L);
	private final AtomicLong heartbeatEpoch = new AtomicLong(0L);
	private final AtomicLong lastClientTickAtMs = new AtomicLong(0L);
	private final AtomicLong maxTickGapMs = new AtomicLong(0L);
	private final StringBuilder textBuffer = new StringBuilder();
	private volatile WebSocket socket;
	private volatile Thread heartbeatThread;
	private volatile CompletableFuture<?> pingInFlight = CompletableFuture.completedFuture(null);
	private volatile Consumer<InvitePayload> inviteHandler = invite -> {
	};
	private volatile BiConsumer<Boolean, String> statusHandler = (ok, msg) -> {
	};
	private volatile Consumer<List<PresenceMember>> membersHandler = members -> {
	};
	private volatile Consumer<PresenceMember> memberJoinedHandler = member -> {
	};
	private volatile BiConsumer<String, String> memberLeftHandler = (userId, displayName) -> {
	};
	private volatile Consumer<InviteDeclinedPayload> inviteDeclinedHandler = declined -> {
	};
	private volatile Consumer<String> inviteSentHandler = toUserId -> {
	};
	private volatile Consumer<PresenceError> errorHandler = err -> {
	};

	public PresenceWebSocketClient(PresenceRoster roster) {
		this.roster = roster;
	}

	public void setInviteHandler(Consumer<InvitePayload> inviteHandler) {
		this.inviteHandler = inviteHandler != null ? inviteHandler : invite -> {
		};
	}

	public void setInviteDeclinedHandler(Consumer<InviteDeclinedPayload> inviteDeclinedHandler) {
		this.inviteDeclinedHandler = inviteDeclinedHandler != null ? inviteDeclinedHandler : declined -> {
		};
	}

	public void setInviteSentHandler(Consumer<String> inviteSentHandler) {
		this.inviteSentHandler = inviteSentHandler != null ? inviteSentHandler : toUserId -> {
		};
	}

	public void setErrorHandler(Consumer<PresenceError> errorHandler) {
		this.errorHandler = errorHandler != null ? errorHandler : err -> {
		};
	}

	public void setStatusHandler(BiConsumer<Boolean, String> statusHandler) {
		this.statusHandler = statusHandler != null ? statusHandler : (ok, msg) -> {
		};
	}

	public void setMembersHandler(Consumer<List<PresenceMember>> membersHandler) {
		this.membersHandler = membersHandler != null ? membersHandler : members -> {
		};
	}

	public void setMemberJoinedHandler(Consumer<PresenceMember> memberJoinedHandler) {
		this.memberJoinedHandler = memberJoinedHandler != null ? memberJoinedHandler : member -> {
		};
	}

	public void setMemberLeftHandler(BiConsumer<String, String> memberLeftHandler) {
		this.memberLeftHandler = memberLeftHandler != null ? memberLeftHandler : (userId, displayName) -> {
		};
	}

	/** Called from the client tick loop so 1006 logs can correlate with tick stalls. */
	public void noteClientTick() {
		long now = System.currentTimeMillis();
		long prev = lastClientTickAtMs.getAndSet(now);
		if (prev > 0L) {
			long gap = now - prev;
			maxTickGapMs.accumulateAndGet(gap, Math::max);
			if (gap >= 500L) {
				Blobcraft.LOGGER.warn("Presence client-tick stall gap={}ms (GC totalPauseMs={})", gap, totalGcPauseMs());
			}
		}
	}

	public boolean isOpen() {
		return open.get();
	}

	public boolean isConnecting() {
		return connecting.get();
	}

	/**
	 * @param baseWsUrl e.g. {@code wss://blobcraft-presence.example.workers.dev}
	 */
	public void connect(
			String baseWsUrl,
			String roomKey,
			String userId,
			String displayName,
			String minecraftUsername,
			String accessToken
	) {
		if (connecting.get()) {
			Blobcraft.LOGGER.debug("Presence connect skipped — already in flight");
			return;
		}
		if (!connecting.compareAndSet(false, true)) {
			return;
		}

		closeSocketOnly();

		if (baseWsUrl == null || baseWsUrl.isBlank()) {
			connecting.set(false);
			return;
		}

		String root = baseWsUrl.endsWith("/") ? baseWsUrl.substring(0, baseWsUrl.length() - 1) : baseWsUrl;
		String mcName = minecraftUsername == null ? "" : minecraftUsername.trim();
		String uri = root + "/ws"
				+ "?room=" + enc(roomKey)
				+ "&userId=" + enc(userId)
				+ "&displayName=" + enc(displayName)
				+ "&minecraftUsername=" + enc(mcName)
				+ "&token=" + enc(accessToken);

		roster.setRoomKey(roomKey);
		Blobcraft.LOGGER.info("Presence connecting to room={} mcUser={}", roomKey, mcName);

		HTTP.newWebSocketBuilder()
				.connectTimeout(Duration.ofSeconds(20))
				.buildAsync(URI.create(uri), this)
				.whenComplete((ws, err) -> {
					connecting.set(false);
					if (err != null) {
						open.set(false);
						roster.setConnected(false);
						Blobcraft.LOGGER.warn("Presence WebSocket connect failed", err);
						statusHandler.accept(false, err.getMessage());
					}
				});
	}

	public void disconnect() {
		connecting.set(false);
		stopHeartbeat();
		closeSocketOnly();
		roster.setConnected(false);
		roster.replaceAll(List.of());
	}

	private void closeSocketOnly() {
		WebSocket ws = socket;
		socket = null;
		open.set(false);
		if (ws != null) {
			try {
				ws.sendClose(WebSocket.NORMAL_CLOSURE, "bye");
			} catch (Exception e) {
				try {
					ws.abort();
				} catch (Exception ignored) {
					/* ignore */
				}
			}
		}
	}

	public void sendInvite(String toUserId, String secret) {
		sendLobbyInvite(toUserId, "", secret, true);
	}

	/**
	 * @return false if the presence socket is not open (caller should fail gracefully)
	 */
	public boolean sendLobbyInvite(String toUserId, String fromDisplayName, String secret, boolean hasVoice) {
		WebSocket ws = socket;
		if (ws == null || !open.get()) {
			Blobcraft.LOGGER.warn("Presence lobby invite skipped — not connected");
			return false;
		}
		JsonObject json = new JsonObject();
		json.addProperty("type", "lobby_invite");
		json.addProperty("toUserId", toUserId);
		json.addProperty("secret", secret);
		json.addProperty("fromDisplayName", fromDisplayName == null ? "" : fromDisplayName);
		json.addProperty("hasVoice", hasVoice);
		ws.sendText(json.toString(), true);
		return true;
	}

	public boolean sendLobbyInviteDeclined(String toUserId) {
		WebSocket ws = socket;
		if (ws == null || !open.get()) {
			Blobcraft.LOGGER.warn("Presence lobby decline skipped — not connected");
			return false;
		}
		JsonObject json = new JsonObject();
		json.addProperty("type", "lobby_invite_declined");
		json.addProperty("toUserId", toUserId);
		ws.sendText(json.toString(), true);
		return true;
	}

	@Override
	public void onOpen(WebSocket webSocket) {
		socket = webSocket;
		open.set(true);
		connecting.set(false);
		roster.setConnected(true);
		lastPongAtMs.set(System.currentTimeMillis());
		lastPingAtMs.set(0L);
		maxTickGapMs.set(0L);
		startHeartbeat(webSocket);
		Blobcraft.LOGGER.info(
				"Presence WebSocket open (dedicated heartbeat thread, protocol ping every {}s)",
				HEARTBEAT_SECONDS
		);
		statusHandler.accept(true, "open");
		webSocket.request(1);
	}

	@Override
	public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
		if (socket != webSocket) {
			webSocket.request(1);
			return CompletableFuture.completedFuture(null);
		}
		textBuffer.append(data);
		if (last) {
			String message = textBuffer.toString();
			textBuffer.setLength(0);
			handleMessage(message);
		}
		webSocket.request(1);
		return CompletableFuture.completedFuture(null);
	}

	@Override
	public CompletionStage<?> onPong(WebSocket webSocket, ByteBuffer message) {
		if (socket != webSocket) {
			webSocket.request(1);
			return CompletableFuture.completedFuture(null);
		}
		lastPongAtMs.set(System.currentTimeMillis());
		long n = pingSeq.get();
		if (n <= 3 || n % 12 == 0) {
			Blobcraft.LOGGER.info("Presence protocol pong #{}", n);
		} else {
			Blobcraft.LOGGER.debug("Presence protocol pong #{}", n);
		}
		webSocket.request(1);
		return CompletableFuture.completedFuture(null);
	}

	@Override
	public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
		// DO closes the prior socket with 4000 when the same Discord user reconnects.
		// That close often arrives before/around the new onOpen — never treat it as a real drop.
		if (statusCode == 4000) {
			Blobcraft.LOGGER.info("Presence WebSocket replaced (4000) — ignoring for heartbeat/reconnect");
			if (socket == webSocket) {
				// Only detach this socket reference; do not stop a newer heartbeat epoch.
				socket = null;
				open.set(false);
			}
			return CompletableFuture.completedFuture(null);
		}

		// Stale close from a replaced socket must NOT stop the new connection's heartbeat.
		// In-game symptom: first socket OK, every reconnect dies at ~10s with no further pings.
		if (socket != webSocket) {
			Blobcraft.LOGGER.info(
					"Presence ignoring stale WebSocket close ({} {}) — not current socket",
					statusCode,
					reason
			);
			return CompletableFuture.completedFuture(null);
		}

		if (connecting.get()) {
			Blobcraft.LOGGER.info(
					"Presence ignoring close ({} {}) during reconnect in flight",
					statusCode,
					reason
			);
			if (socket == webSocket) {
				socket = null;
			}
			return CompletableFuture.completedFuture(null);
		}

		open.set(false);
		connecting.set(false);
		roster.setConnected(false);
		stopHeartbeat();
		socket = null;
		logCloseDiagnostics(statusCode, reason);
		statusHandler.accept(false, "closed:" + statusCode);
		return CompletableFuture.completedFuture(null);
	}

	@Override
	public void onError(WebSocket webSocket, Throwable error) {
		if (socket != webSocket) {
			Blobcraft.LOGGER.debug("Presence ignoring stale WebSocket error", error);
			return;
		}
		open.set(false);
		connecting.set(false);
		roster.setConnected(false);
		stopHeartbeat();
		Blobcraft.LOGGER.warn(
				"Presence WebSocket error (GC pauseMs={}, maxTickGapMs={})",
				totalGcPauseMs(),
				maxTickGapMs.get(),
				error
		);
		statusHandler.accept(false, error.getMessage());
	}

	private void logCloseDiagnostics(int statusCode, String reason) {
		long now = System.currentTimeMillis();
		long sincePing = lastPingAtMs.get() > 0L ? now - lastPingAtMs.get() : -1L;
		long sincePong = lastPongAtMs.get() > 0L ? now - lastPongAtMs.get() : -1L;
		long sinceTick = lastClientTickAtMs.get() > 0L ? now - lastClientTickAtMs.get() : -1L;
		Blobcraft.LOGGER.info(
				"Presence WebSocket closed ({} {}) sincePingMs={} sincePongMs={} sinceClientTickMs={} maxTickGapMs={} gcPauseMs={}",
				statusCode,
				reason,
				sincePing,
				sincePong,
				sinceTick,
				maxTickGapMs.get(),
				totalGcPauseMs()
		);
	}

	/**
	 * Dedicated daemon thread — park/nanos sleep loop, not Minecraft ticks and not a shared
	 * ScheduledExecutorService that can be cancelled by a stale socket's onClose racing a reconnect.
	 */
	private void startHeartbeat(WebSocket webSocket) {
		stopHeartbeat();
		pingInFlight = CompletableFuture.completedFuture(null);
		long epoch = heartbeatEpoch.incrementAndGet();
		Thread thread = new Thread(() -> heartbeatLoop(webSocket, epoch), "blobcraft-presence-heartbeat");
		thread.setDaemon(true);
		heartbeatThread = thread;
		thread.start();
		Blobcraft.LOGGER.info("Presence heartbeat thread started (epoch={})", epoch);
	}

	private void heartbeatLoop(WebSocket webSocket, long epoch) {
		Blobcraft.LOGGER.info("Presence heartbeat loop running on thread={}", Thread.currentThread().getName());
		while (heartbeatEpoch.get() == epoch && !Thread.currentThread().isInterrupted()) {
			try {
				if (!open.get() || socket != webSocket) {
					LockSupport.parkNanos(HEARTBEAT_NANOS);
					continue;
				}
				CompletableFuture<?> prior = pingInFlight;
				if (prior != null && !prior.isDone()) {
					Blobcraft.LOGGER.warn("Presence protocol ping skipped — previous still in flight");
				} else {
					sendProtocolPing(webSocket);
				}
			} catch (Throwable t) {
				Blobcraft.LOGGER.warn("Presence heartbeat tick failed", t);
			}
			LockSupport.parkNanos(HEARTBEAT_NANOS);
		}
		Blobcraft.LOGGER.info("Presence heartbeat loop exit (epoch={} current={})", epoch, heartbeatEpoch.get());
	}

	private void sendProtocolPing(WebSocket webSocket) {
		long now = System.currentTimeMillis();
		long prev = lastPingAtMs.getAndSet(now);
		long gap = prev > 0L ? now - prev : 0L;
		long n = pingSeq.incrementAndGet();
		ByteBuffer payload = ByteBuffer.wrap(PING_PAYLOAD.clone());
		pingInFlight = webSocket.sendPing(payload).whenComplete((v, err) -> {
			if (err != null) {
				Blobcraft.LOGGER.warn("Presence protocol ping #{} send failed (gapMs={})", n, gap, err);
			} else if (gap >= WARN_PING_GAP_MS) {
				Blobcraft.LOGGER.warn("Presence protocol ping #{} sent gapMs={} (expected ~{}000)", n, gap, HEARTBEAT_SECONDS);
			} else {
				Blobcraft.LOGGER.info("Presence protocol ping #{} sent gapMs={}", n, gap);
			}
		});
	}

	private void stopHeartbeat() {
		heartbeatEpoch.incrementAndGet();
		Thread thread = heartbeatThread;
		heartbeatThread = null;
		if (thread != null) {
			thread.interrupt();
			LockSupport.unpark(thread);
		}
	}

	private static long totalGcPauseMs() {
		long total = 0L;
		for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
			long t = bean.getCollectionTime();
			if (t > 0L) {
				total += t;
			}
		}
		return total;
	}

	private void handleMessage(String raw) {
		try {
			JsonObject json = JsonParser.parseString(raw).getAsJsonObject();
			String type = json.has("type") ? json.get("type").getAsString() : "";
			switch (type) {
				case "pong" -> {
					// Legacy app-level pong (no longer sent by this client).
				}
				case "members" -> {
					List<PresenceMember> list = parseMemberList(json.getAsJsonArray("members"));
					roster.replaceAll(list);
					membersHandler.accept(list);
				}
				case "member_joined" -> {
					PresenceMember m = parseMember(json.getAsJsonObject("member"));
					if (m != null) {
						roster.memberJoined(m);
						memberJoinedHandler.accept(m);
					}
				}
				case "member_left" -> {
					if (json.has("userId")) {
						String id = json.get("userId").getAsString();
						String name = roster.displayNameOf(id);
						roster.memberLeft(id);
						memberLeftHandler.accept(id, name);
					}
				}
				case "invite", "lobby_invite" -> {
					String from = json.has("fromUserId") ? json.get("fromUserId").getAsString() : "";
					String to = json.has("toUserId") ? json.get("toUserId").getAsString() : "";
					String secret = json.has("secret") ? json.get("secret").getAsString() : "";
					String fromName = json.has("fromDisplayName") ? json.get("fromDisplayName").getAsString() : "";
					boolean hasVoice = !json.has("hasVoice") || json.get("hasVoice").getAsBoolean();
					if (!secret.isBlank()) {
						inviteHandler.accept(new InvitePayload(from, to, secret, fromName, hasVoice));
					}
				}
				case "lobby_invite_declined" -> {
					String from = json.has("fromUserId") ? json.get("fromUserId").getAsString() : "";
					String fromName = json.has("fromDisplayName") ? json.get("fromDisplayName").getAsString() : "";
					String to = json.has("toUserId") ? json.get("toUserId").getAsString() : "";
					inviteDeclinedHandler.accept(new InviteDeclinedPayload(from, fromName, to));
				}
				case "lobby_invite_sent" -> {
					String to = json.has("toUserId") ? json.get("toUserId").getAsString() : "";
					inviteSentHandler.accept(to);
				}
				case "error" -> {
					String msg = json.has("message") ? json.get("message").getAsString() : raw;
					String code = json.has("code") ? json.get("code").getAsString() : msg;
					String to = json.has("toUserId") ? json.get("toUserId").getAsString() : "";
					Blobcraft.LOGGER.warn("Presence server error: {}", msg);
					errorHandler.accept(new PresenceError(code, msg, to));
				}
				default -> Blobcraft.LOGGER.debug("Presence unknown message type: {}", type);
			}
		} catch (Exception e) {
			Blobcraft.LOGGER.warn("Presence failed to parse message: {}", raw, e);
		}
	}

	private static List<PresenceMember> parseMemberList(JsonArray arr) {
		List<PresenceMember> list = new ArrayList<>();
		if (arr == null) {
			return list;
		}
		for (JsonElement el : arr) {
			PresenceMember m = parseMember(el.getAsJsonObject());
			if (m != null) {
				list.add(m);
			}
		}
		return list;
	}

	private static PresenceMember parseMember(JsonObject obj) {
		if (obj == null) {
			return null;
		}
		String id = obj.has("userId") ? obj.get("userId").getAsString() : "";
		String name = obj.has("displayName") ? obj.get("displayName").getAsString() : "Player";
		String mcUser = obj.has("minecraftUsername") ? obj.get("minecraftUsername").getAsString() : "";
		if (id.isBlank()) {
			return null;
		}
		return new PresenceMember(id, name, mcUser);
	}

	private static String enc(String value) {
		return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
	}

	public record InvitePayload(
			String fromUserId,
			String toUserId,
			String secret,
			String fromDisplayName,
			boolean hasVoice
	) {
		public InvitePayload {
			fromDisplayName = fromDisplayName == null || fromDisplayName.isBlank() ? "Player" : fromDisplayName;
		}
	}

	public record InviteDeclinedPayload(String fromUserId, String fromDisplayName, String toUserId) {
	}

	public record PresenceError(String code, String message, String toUserId) {
	}
}
