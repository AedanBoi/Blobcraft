package com.blob.blobcraft.client.presence;

import com.blob.blobcraft.Blobcraft;
import com.blob.blobcraft.client.discord.DiscordBootstrap;
import com.blob.blobcraft.client.discord.DiscordSession;
import com.blob.blobcraft.client.discord.ReplyTarget;
import com.blob.blobcraft.client.discord.ui.DiscordOverlayRenderer;
import com.blob.blobcraft.client.discord.ui.LobbyChatOverlay;
import com.blob.blobcraft.client.discord.ui.LobbyInviteOverlay;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Ephemeral (non-channel-linked) Discord lobby session driven by presence invites.
 */
public final class ProvisionalLobbySession {
	public static final long ALONE_AUTO_LEAVE_MS = 5L * 60L * 1000L;

	private static final Object LOCK = new Object();
	private static long lobbyId;
	private static String secret = "";
	private static boolean voiceStarted;
	private static long aloneSinceMs;
	private static int lastMemberCount = 1;
	private static String pendingInviteToUserId = "";
	private static String pendingInviteDisplayName = "";
	private static long pendingInviteAtMs;
	private static final CopyOnWriteArrayList<LobbyMemberView> members = new CopyOnWriteArrayList<>();
	private static final AtomicLong micLevelPeak = new AtomicLong(0L);

	private ProvisionalLobbySession() {
	}

	public static boolean isInLobby() {
		synchronized (LOCK) {
			return lobbyId != 0L;
		}
	}

	public static long lobbyId() {
		synchronized (LOCK) {
			return lobbyId;
		}
	}

	/** The current lobby's join secret ("" when not in a lobby). Published via rich presence. */
	public static String currentSecret() {
		synchronized (LOCK) {
			return lobbyId == 0L ? "" : secret;
		}
	}

	/**
	 * Enters a lobby created/joined outside the presence-relay flow
	 * (Discord-native friend activity invites).
	 */
	public static void enterExternalLobby(long newLobbyId, String newSecret, boolean startVoice) {
		enterLobby(newLobbyId, newSecret, startVoice);
	}

	public static ReplyTarget replyTarget() {
		long id = lobbyId();
		return id == 0L ? null : ReplyTarget.lobby(id);
	}

	public static boolean hasPendingOutgoingInvite() {
		synchronized (LOCK) {
			return !pendingInviteToUserId.isBlank();
		}
	}

	public static String pendingInviteDisplayName() {
		synchronized (LOCK) {
			return pendingInviteDisplayName;
		}
	}

	public static List<LobbyMemberView> membersSnapshot() {
		return List.copyOf(members);
	}

	/** 0..1 peak mic level from lobby voice capture callbacks. */
	public static float micLevel() {
		long bits = micLevelPeak.get();
		return Float.intBitsToFloat((int) bits);
	}

	public static void noteCapturedAudio(short[] samples) {
		if (samples == null || samples.length == 0) {
			return;
		}
		long sum = 0L;
		for (short s : samples) {
			sum += (long) s * s;
		}
		double rms = Math.sqrt(sum / (double) samples.length) / 32768.0;
		float level = (float) Math.min(1.0, rms * 4.0);
		float prev = micLevel();
		float next = Math.max(level, prev * 0.85f);
		micLevelPeak.set(Float.floatToIntBits(next));
	}

	public static void noteNoAudioInput(boolean inputDetected) {
		if (inputDetected) {
			float prev = micLevel();
			micLevelPeak.set(Float.floatToIntBits(Math.max(prev, 0.35f)));
		} else {
			float prev = micLevel();
			micLevelPeak.set(Float.floatToIntBits(prev * 0.7f));
		}
	}

	/**
	 * Create an ephemeral lobby and invite {@code target} over the open presence socket.
	 */
	public static void invitePlayer(PresenceMember target, PresenceWebSocketClient ws) {
		if (target == null || target.userId() == null || target.userId().isBlank()) {
			DiscordOverlayRenderer.showNotice("Invite failed — invalid player");
			return;
		}
		if (ws == null || !ws.isOpen()) {
			DiscordOverlayRenderer.showNotice("Invite failed — not connected to presence");
			return;
		}
		DiscordSession session = DiscordBootstrap.getSession();
		if (session == null || !session.isReady()) {
			DiscordOverlayRenderer.showNotice("Invite failed — Discord not ready");
			return;
		}

		synchronized (LOCK) {
			if (lobbyId != 0L && !secret.isBlank()) {
				String existingSecret = secret;
				String toId = target.userId();
				String label = displayLabel(target);
				pendingInviteToUserId = toId;
				pendingInviteDisplayName = label;
				pendingInviteAtMs = System.currentTimeMillis();
				boolean sent = ws.sendLobbyInvite(toId, session.getSelfDisplayName(), existingSecret, true);
				if (!sent) {
					pendingInviteToUserId = "";
					pendingInviteDisplayName = "";
					DiscordOverlayRenderer.showNotice("Invite failed — could not send over presence");
					return;
				}
				DiscordOverlayRenderer.showNotice("Invited " + label);
				return;
			}
			if (!pendingInviteToUserId.isBlank()) {
				DiscordOverlayRenderer.showNotice("Invite already pending");
				return;
			}
		}

		String newSecret = PresenceBootstrap.newLobbySecret();
		String toId = target.userId();
		String label = displayLabel(target);
		session.createOrJoinLobby(newSecret, (ok, newLobbyId) -> Minecraft.getInstance().execute(() -> {
			if (!ok || newLobbyId == 0L) {
				DiscordOverlayRenderer.showNotice("Invite failed — could not create lobby");
				return;
			}
			if (!ws.isOpen()) {
				session.leaveLobby(newLobbyId, ignored -> {
				});
				DiscordOverlayRenderer.showNotice("Invite failed — presence disconnected");
				return;
			}
			enterLobby(newLobbyId, newSecret, true);
			synchronized (LOCK) {
				pendingInviteToUserId = toId;
				pendingInviteDisplayName = label;
				pendingInviteAtMs = System.currentTimeMillis();
			}
			boolean sent = ws.sendLobbyInvite(toId, session.getSelfDisplayName(), newSecret, true);
			if (!sent) {
				clearPendingInvite();
				leaveLobby("presence send failed");
				DiscordOverlayRenderer.showNotice("Invite failed — could not send over presence");
				return;
			}
			DiscordOverlayRenderer.showNotice("Invited " + label);
		}));
	}

	public static void onLobbyInviteReceived(PresenceWebSocketClient.InvitePayload invite) {
		if (invite == null || invite.secret() == null || invite.secret().isBlank()) {
			return;
		}
		Minecraft.getInstance().execute(() -> LobbyInviteOverlay.offer(invite));
	}

	public static void acceptInvite(PresenceWebSocketClient.InvitePayload invite) {
		DiscordSession session = DiscordBootstrap.getSession();
		if (session == null || !session.isReady()) {
			DiscordOverlayRenderer.showNotice("Cannot accept — Discord not ready");
			return;
		}
		synchronized (LOCK) {
			if (lobbyId != 0L) {
				DiscordOverlayRenderer.showNotice("Already in a lobby — leave first");
				return;
			}
		}
		session.createOrJoinLobby(invite.secret(), (ok, newLobbyId) -> Minecraft.getInstance().execute(() -> {
			if (!ok || newLobbyId == 0L) {
				DiscordOverlayRenderer.showNotice("Failed to join lobby");
				return;
			}
			enterLobby(newLobbyId, invite.secret(), invite.hasVoice());
			DiscordOverlayRenderer.showNotice("Joined lobby with " + invite.fromDisplayName());
			LobbyChatOverlay.setHidden(false);
		}));
	}

	public static void declineInvite(PresenceWebSocketClient.InvitePayload invite, PresenceWebSocketClient ws) {
		if (ws != null && ws.isOpen() && invite != null) {
			ws.sendLobbyInviteDeclined(invite.fromUserId());
		}
		DiscordOverlayRenderer.showNotice("Declined lobby invite");
	}

	public static void onInviteDeclined(String fromUserId, String fromDisplayName) {
		synchronized (LOCK) {
			if (pendingInviteToUserId.isBlank()) {
				return;
			}
			if (!pendingInviteToUserId.equals(fromUserId)) {
				return;
			}
		}
		clearPendingInvite();
		String name = fromDisplayName == null || fromDisplayName.isBlank() ? "Player" : fromDisplayName;
		DiscordOverlayRenderer.showNotice(name + " declined your invite");
		// Stay in lobby alone — auto-leave timer will clean up if nobody joins.
	}

	public static void onInviteSentAck(String toUserId) {
		Blobcraft.LOGGER.info("Presence lobby invite delivered to {}", toUserId);
	}

	public static void onPresenceError(String code, String message, String toUserId) {
		if (code == null) {
			code = "";
		}
		boolean pending;
		synchronized (LOCK) {
			pending = !pendingInviteToUserId.isBlank()
					&& (toUserId == null || toUserId.isBlank() || pendingInviteToUserId.equals(toUserId));
		}
		if (!pending && !"target_not_in_room".equals(code) && !"invite_self".equals(code)
				&& !"invalid_invite".equals(code)) {
			return;
		}
		if ("target_not_in_room".equals(code)) {
			clearPendingInvite();
			leaveLobby("invite target offline");
			DiscordOverlayRenderer.showNotice("Invite failed — player is not on presence");
		} else if ("invite_self".equals(code)) {
			clearPendingInvite();
			leaveLobby("invite self");
			DiscordOverlayRenderer.showNotice("Invite failed — cannot invite yourself");
		} else if ("invalid_invite".equals(code)) {
			clearPendingInvite();
			leaveLobby("invalid invite");
			DiscordOverlayRenderer.showNotice("Invite failed — invalid invite");
		} else if (pending) {
			clearPendingInvite();
			DiscordOverlayRenderer.showNotice("Invite failed — " + (message == null ? code : message));
		}
	}

	public static void leaveLobby(String reason) {
		long id;
		synchronized (LOCK) {
			id = lobbyId;
			lobbyId = 0L;
			secret = "";
			voiceStarted = false;
			aloneSinceMs = 0L;
			lastMemberCount = 1;
			pendingInviteToUserId = "";
			pendingInviteDisplayName = "";
			pendingInviteAtMs = 0L;
		}
		members.clear();
		LobbyChatOverlay.clear();
		LobbyInviteOverlay.clear();
		if (id == 0L) {
			return;
		}
		DiscordSession session = DiscordBootstrap.getSession();
		if (session != null) {
			session.voiceCalls().endCall(id);
			session.leaveLobby(id, ok -> Blobcraft.LOGGER.info(
					"Left provisional lobby {} ({}) ok={}", id, reason, ok));
		}
		DiscordOverlayRenderer.showNotice("Left lobby");
	}

	public static void onLobbyMemberAdded(long changedLobbyId, long userId) {
		synchronized (LOCK) {
			if (lobbyId == 0L || changedLobbyId != lobbyId) {
				return;
			}
		}
		refreshMembersFromSdk();
		clearPendingInvite();
		ensureVoice();
	}

	public static void onLobbyMemberRemoved(long changedLobbyId, long userId) {
		synchronized (LOCK) {
			if (lobbyId == 0L || changedLobbyId != lobbyId) {
				return;
			}
		}
		refreshMembersFromSdk();
	}

	/** Called each client tick while Discord is ready. */
	public static void tick() {
		decayMicLevel();
		long id;
		synchronized (LOCK) {
			id = lobbyId;
			if (id == 0L) {
				return;
			}
			// Expire stale pending invite marker (delivery may have succeeded with no decline).
			if (!pendingInviteToUserId.isBlank() && System.currentTimeMillis() - pendingInviteAtMs > 120_000L) {
				pendingInviteToUserId = "";
				pendingInviteDisplayName = "";
				pendingInviteAtMs = 0L;
			}
		}
		refreshMembersFromSdk();
		int count;
		synchronized (LOCK) {
			count = lastMemberCount;
			if (count <= 1) {
				if (aloneSinceMs == 0L) {
					aloneSinceMs = System.currentTimeMillis();
				} else if (System.currentTimeMillis() - aloneSinceMs >= ALONE_AUTO_LEAVE_MS) {
					Minecraft.getInstance().execute(() -> leaveLobby("alone timeout"));
				}
			} else {
				aloneSinceMs = 0L;
			}
		}
		ensureVoice();
	}

	private static void enterLobby(long newLobbyId, String newSecret, boolean startVoice) {
		synchronized (LOCK) {
			lobbyId = newLobbyId;
			secret = newSecret == null ? "" : newSecret;
			voiceStarted = false;
			aloneSinceMs = System.currentTimeMillis();
			lastMemberCount = 1;
		}
		members.clear();
		members.add(new LobbyMemberView(
				Long.toString(DiscordBootstrap.getSession() != null
						? DiscordBootstrap.getSession().getSelfUserId() : 0L),
				DiscordBootstrap.getSession() != null
						? DiscordBootstrap.getSession().getSelfDisplayName() : "You",
				""
		));
		LobbyChatOverlay.onLobbyJoined();
		if (startVoice) {
			ensureVoice();
		}
		refreshMembersFromSdk();
	}

	private static void ensureVoice() {
		long id;
		boolean already;
		synchronized (LOCK) {
			id = lobbyId;
			already = voiceStarted;
		}
		if (id == 0L || already) {
			return;
		}
		DiscordSession session = DiscordBootstrap.getSession();
		if (session == null || !session.isReady()) {
			return;
		}
		if (session.voiceCalls().isInCallOnChannel(id)) {
			synchronized (LOCK) {
				voiceStarted = true;
			}
			return;
		}
		boolean ok = session.voiceCalls().startLobbyCall(id);
		synchronized (LOCK) {
			voiceStarted = ok;
		}
		if (ok) {
			Blobcraft.LOGGER.info("Provisional lobby voice started for lobbyId={}", id);
		} else {
			Blobcraft.LOGGER.warn("Provisional lobby voice start failed for lobbyId={}", id);
		}
	}

	private static void refreshMembersFromSdk() {
		DiscordSession session = DiscordBootstrap.getSession();
		long id = lobbyId();
		if (session == null || id == 0L) {
			return;
		}
		List<Long> ids = session.listLobbyMemberIds(id);
		List<LobbyMemberView> views = new ArrayList<>();
		for (Long memberId : ids) {
			if (memberId == null || memberId == 0L) {
				continue;
			}
			String name = session.resolveUserDisplayName(memberId);
			views.add(new LobbyMemberView(Long.toString(memberId), name, ""));
		}
		if (views.isEmpty() && session.getSelfUserId() != 0L) {
			views.add(new LobbyMemberView(
					Long.toString(session.getSelfUserId()),
					session.getSelfDisplayName(),
					""
			));
		}
		members.clear();
		members.addAll(views);
		synchronized (LOCK) {
			lastMemberCount = Math.max(1, views.size());
			if (lastMemberCount > 1) {
				aloneSinceMs = 0L;
				pendingInviteToUserId = "";
				pendingInviteDisplayName = "";
			}
		}
	}

	private static void clearPendingInvite() {
		synchronized (LOCK) {
			pendingInviteToUserId = "";
			pendingInviteDisplayName = "";
			pendingInviteAtMs = 0L;
		}
	}

	private static void decayMicLevel() {
		float prev = micLevel();
		if (prev > 0.01f) {
			micLevelPeak.set(Float.floatToIntBits(prev * 0.92f));
		}
	}

	private static String displayLabel(PresenceMember m) {
		if (m.minecraftUsername() != null && !m.minecraftUsername().isBlank()) {
			return m.minecraftUsername();
		}
		return m.displayName() == null || m.displayName().isBlank() ? "Player" : m.displayName();
	}

	public record LobbyMemberView(String userId, String displayName, String minecraftUsername) {
		public String label() {
			if (minecraftUsername != null && !minecraftUsername.isBlank()) {
				return minecraftUsername;
			}
			return displayName == null || displayName.isBlank() ? "Player" : displayName;
		}

		public boolean matchesMinecraft(String username) {
			if (username == null || username.isBlank() || minecraftUsername == null) {
				return false;
			}
			return minecraftUsername.equalsIgnoreCase(username.trim());
		}

		public boolean isSelf() {
			DiscordSession session = DiscordBootstrap.getSession();
			if (session == null) {
				return false;
			}
			return Long.toString(session.getSelfUserId()).equals(userId);
		}
	}

	/** Presence peers excluding self, for the lobby list invite UI. */
	public static List<PresenceMember> nearbyForInvite(PresenceRoster roster) {
		List<PresenceMember> out = new ArrayList<>();
		if (roster == null) {
			return out;
		}
		DiscordSession session = DiscordBootstrap.getSession();
		String selfId = session == null ? "" : Long.toString(session.getSelfUserId());
		for (PresenceMember m : roster.getMembers()) {
			if (m == null || m.userId() == null) {
				continue;
			}
			if (!selfId.isBlank() && selfId.equals(m.userId())) {
				continue;
			}
			out.add(m);
		}
		out.sort((a, b) -> displayLabel(a).toLowerCase(Locale.ROOT)
				.compareTo(displayLabel(b).toLowerCase(Locale.ROOT)));
		return out;
	}
}
