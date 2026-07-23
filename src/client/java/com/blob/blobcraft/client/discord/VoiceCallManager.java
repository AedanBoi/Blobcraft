package com.blob.blobcraft.client.discord;

import com.blob.blobcraft.Blobcraft;
import com.blob.blobcraft.client.discord.jna.CDiscord;
import com.blob.blobcraft.client.discord.jna.DiscordCallbacks;
import com.blob.blobcraft.client.discord.jna.DiscordHandles;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks the active Discord voice call (most recently active when several exist),
 * participant mute/deafen/speaking state, and DM channel IDs needed to start friend calls.
 */
public final class VoiceCallManager {
	private static final long RECONCILE_MILLIS = 250L;

	private final CDiscord lib;
	private final DiscordHandles.DiscordClient client;
	private final DiscordSession session;
	private final List<Object> callbackPins = new ArrayList<>();

	/** friendUserId -> DM channelId */
	private final Map<Long, Long> dmChannelByUser = new ConcurrentHashMap<>();
	/** channelId -> friendUserId (for 1:1 DMs) */
	private final Map<Long, Long> dmUserByChannel = new ConcurrentHashMap<>();

	private final Object lock = new Object();
	private DiscordHandles.DiscordCall ownedCall;
	private long activeChannelId;
	private int callStatus = CDiscord.CALL_STATUS_DISCONNECTED;
	private final Map<Long, ParticipantState> participants = new LinkedHashMap<>();
	private final Set<Long> speaking = new HashSet<>();
	private boolean selfMute;
	private boolean selfDeaf;
	private long nextReconcileAt;
	private boolean ending;

	/** Channels we have intentionally started and are still ringing/joining. */
	private final Set<Long> outboundCallingChannels = ConcurrentHashMap.newKeySet();

	public VoiceCallManager(CDiscord lib, DiscordHandles.DiscordClient client, DiscordSession session) {
		this.lib = lib;
		this.client = client;
		this.session = session;
	}

	public void onDiscordReady() {
		reconcileNow();
	}

	public void tick() {
		long now = System.currentTimeMillis();
		if (now >= nextReconcileAt) {
			reconcileNow();
		}
	}

	public void rememberDmChannel(long friendUserId, long channelId) {
		if (friendUserId == 0L || channelId == 0L) {
			return;
		}
		dmChannelByUser.put(friendUserId, channelId);
		dmUserByChannel.put(channelId, friendUserId);
	}

	public OptionalLong dmChannelForFriend(long friendUserId) {
		Long channelId = dmChannelByUser.get(friendUserId);
		return channelId == null || channelId == 0L ? OptionalLong.empty() : OptionalLong.of(channelId);
	}

	public boolean hasActiveCall() {
		synchronized (lock) {
			return ownedCall != null && callStatus != CDiscord.CALL_STATUS_DISCONNECTED
					&& callStatus != CDiscord.CALL_STATUS_DISCONNECTING;
		}
	}

	public CallSnapshot snapshot() {
		synchronized (lock) {
			if (ownedCall == null) {
				return CallSnapshot.empty();
			}
			List<ParticipantSnapshot> rows = new ArrayList<>();
			long selfId = session.getSelfUserId();
			ParticipantState self = participants.get(selfId);
			if (self != null) {
				rows.add(toSnapshot(self, speaking.contains(selfId), true));
			} else if (selfId != 0L) {
				rows.add(new ParticipantSnapshot(
						selfId,
						session.getSelfDisplayName(),
						session.getSelfAvatarUrl(),
						selfMute,
						selfDeaf,
						speaking.contains(selfId),
						true
				));
			}
			for (ParticipantState state : participants.values()) {
				if (state.userId == selfId) {
					continue;
				}
				rows.add(toSnapshot(state, speaking.contains(state.userId), false));
			}
			boolean calling = outboundCallingChannels.contains(activeChannelId)
					&& callStatus != CDiscord.CALL_STATUS_CONNECTED
					&& callStatus != CDiscord.CALL_STATUS_RECONNECTING;
			return new CallSnapshot(
					activeChannelId,
					callStatus,
					calling,
					selfMute,
					selfDeaf,
					List.copyOf(rows),
					dmUserByChannel.getOrDefault(activeChannelId, 0L)
			);
		}
	}

	public boolean isCallingFriend(long friendUserId) {
		OptionalLong channel = dmChannelForFriend(friendUserId);
		if (channel.isEmpty()) {
			return false;
		}
		synchronized (lock) {
			return activeChannelId == channel.getAsLong()
					&& outboundCallingChannels.contains(activeChannelId)
					&& callStatus != CDiscord.CALL_STATUS_CONNECTED
					&& callStatus != CDiscord.CALL_STATUS_RECONNECTING
					&& callStatus != CDiscord.CALL_STATUS_DISCONNECTED;
		}
	}

	public boolean isInCallWithFriend(long friendUserId) {
		OptionalLong channel = dmChannelForFriend(friendUserId);
		if (channel.isEmpty()) {
			return false;
		}
		synchronized (lock) {
			return activeChannelId == channel.getAsLong() && hasActiveCallUnlocked();
		}
	}

	public boolean isInCallOnChannel(long channelId) {
		synchronized (lock) {
			return activeChannelId == channelId && hasActiveCallUnlocked();
		}
	}

	/**
	 * Starts a DM voice call once a channel ID is known. Returns false when the channel is
	 * unknown or StartCall fails.
	 */
	public boolean startFriendCall(long friendUserId) {
		OptionalLong channel = dmChannelForFriend(friendUserId);
		if (channel.isEmpty()) {
			return false;
		}
		return startCallOnChannel(channel.getAsLong(), true);
	}

	/** Lobby / unlocked channel call using the audio-callback overload (pass-through). */
	public boolean startLobbyCall(long lobbyId) {
		if (!session.isReady() || lobbyId == 0L) {
			return false;
		}
		DiscordCallbacks.UserAudioReceivedCallback received = (userId, data, samples, rate, channels, mute, ud) -> {
		};
		DiscordCallbacks.UserAudioCapturedCallback captured = (data, samples, rate, channels, ud) -> {
			if (data == null || samples <= 0) {
				return;
			}
			int n = (int) Math.min(samples * Math.max(1L, channels), Integer.MAX_VALUE);
			short[] buf = data.getShortArray(0, n);
			com.blob.blobcraft.client.presence.ProvisionalLobbySession.noteCapturedAudio(buf);
		};
		pin(received);
		pin(captured);
		DiscordHandles.DiscordCall call = new DiscordHandles.DiscordCall();
		boolean ok = lib.Discord_Client_StartCallWithAudioCallbacks(
				client, lobbyId, received, null, null, captured, null, null, call);
		if (!ok) {
			return false;
		}
		outboundCallingChannels.add(lobbyId);
		adoptCall(call, lobbyId, true);
		return true;
	}

	public boolean startCallOnChannel(long channelId, boolean outbound) {
		if (!session.isReady() || channelId == 0L) {
			return false;
		}
		synchronized (lock) {
			if (ownedCall != null && activeChannelId == channelId && hasActiveCallUnlocked()) {
				return true;
			}
		}
		DiscordHandles.DiscordCall call = new DiscordHandles.DiscordCall();
		boolean ok = lib.Discord_Client_StartCall(client, channelId, call);
		if (!ok) {
			// Already in that channel — reconcile to pick it up.
			reconcileNow();
			return isInCallOnChannel(channelId);
		}
		if (outbound) {
			outboundCallingChannels.add(channelId);
		}
		adoptCall(call, channelId, true);
		return true;
	}

	public void endActiveCall() {
		long channelId;
		synchronized (lock) {
			channelId = activeChannelId;
			if (channelId == 0L || ending) {
				return;
			}
			ending = true;
		}
		endCall(channelId);
	}

	public void endCall(long channelId) {
		if (!session.isReady() || channelId == 0L) {
			return;
		}
		DiscordCallbacks.EndCallCallback cb = userData -> Minecraft.getInstance().execute(() -> {
			outboundCallingChannels.remove(channelId);
			synchronized (lock) {
				ending = false;
			}
			reconcileNow();
		});
		pin(cb);
		lib.Discord_Client_EndCall(client, channelId, cb, null, null);
	}

	/** Deafened always implies muted; unmuting while deafened also undeafens. */
	public void toggleSelfMute() {
		synchronized (lock) {
			if (ownedCall == null) {
				return;
			}
			boolean next = !lib.Discord_Call_GetSelfMute(ownedCall);
			lib.Discord_Call_SetSelfMute(ownedCall, next);
			selfMute = next;
			if (!next && selfDeaf) {
				lib.Discord_Call_SetSelfDeaf(ownedCall, false);
				selfDeaf = false;
			}
		}
	}

	/** Deafening also mutes; undeafening also unmutes. */
	public void toggleSelfDeaf() {
		synchronized (lock) {
			if (ownedCall == null) {
				return;
			}
			boolean next = !lib.Discord_Call_GetSelfDeaf(ownedCall);
			lib.Discord_Call_SetSelfDeaf(ownedCall, next);
			selfDeaf = next;
			lib.Discord_Call_SetSelfMute(ownedCall, next);
			selfMute = next;
		}
	}

	public void setSelfMute(boolean mute) {
		synchronized (lock) {
			if (ownedCall == null) {
				return;
			}
			lib.Discord_Call_SetSelfMute(ownedCall, mute);
			selfMute = mute;
		}
	}

	public void setSelfDeaf(boolean deaf) {
		synchronized (lock) {
			if (ownedCall == null) {
				return;
			}
			lib.Discord_Call_SetSelfDeaf(ownedCall, deaf);
			selfDeaf = deaf;
			if (deaf) {
				selfMute = true;
			}
		}
	}

	private boolean hasActiveCallUnlocked() {
		return ownedCall != null && callStatus != CDiscord.CALL_STATUS_DISCONNECTED
				&& callStatus != CDiscord.CALL_STATUS_DISCONNECTING;
	}

	private void reconcileNow() {
		nextReconcileAt = System.currentTimeMillis() + RECONCILE_MILLIS;
		if (!session.isReady()) {
			return;
		}
		DiscordHandles.DiscordCallSpan span = new DiscordHandles.DiscordCallSpan();
		span.ptr = null;
		span.size = 0;
		span.write();
		lib.Discord_Client_GetCalls(client, span);
		span.read();

		List<Adopted> found = new ArrayList<>();
		try {
			if (span.ptr != null && span.size > 0) {
				int count = (int) Math.min(span.size, Integer.MAX_VALUE);
				int stride = new DiscordHandles.DiscordCall().size();
				for (int i = 0; i < count; i++) {
					DiscordHandles.DiscordCall element =
							new DiscordHandles.DiscordCall(span.ptr.share((long) i * stride));
					DiscordHandles.DiscordCall owned = new DiscordHandles.DiscordCall();
					lib.Discord_Call_Clone(owned, element);
					long channelId = lib.Discord_Call_GetChannelId(owned);
					int status = lib.Discord_Call_GetStatus(owned);
					found.add(new Adopted(owned, channelId, status));
					lib.Discord_Call_Drop(element);
				}
			}
		} finally {
			if (span.ptr != null) {
				lib.Discord_Free(span.ptr);
			}
		}

		if (found.isEmpty()) {
			clearOwnedCall();
			return;
		}

		// Prefer the currently tracked channel if still present; otherwise newest in list.
		Adopted chosen = null;
		synchronized (lock) {
			for (Adopted candidate : found) {
				if (candidate.channelId == activeChannelId) {
					chosen = candidate;
					break;
				}
			}
		}
		if (chosen == null) {
			chosen = found.getLast();
		}
		for (Adopted candidate : found) {
			if (candidate != chosen) {
				lib.Discord_Call_Drop(candidate.call);
			}
		}
		adoptCall(chosen.call, chosen.channelId, false);
		refreshParticipantsFromNative();
	}

	private void adoptCall(DiscordHandles.DiscordCall call, long channelId, boolean freshStart) {
		synchronized (lock) {
			if (ownedCall != null) {
				long previous = activeChannelId;
				if (previous == channelId && ownedCall != call) {
					// Same channel — drop the new clone and keep the existing handle/callbacks.
					lib.Discord_Call_Drop(call);
					callStatus = lib.Discord_Call_GetStatus(ownedCall);
					selfMute = lib.Discord_Call_GetSelfMute(ownedCall);
					selfDeaf = lib.Discord_Call_GetSelfDeaf(ownedCall);
					return;
				}
				dropOwnedUnlocked();
			}
			ownedCall = call;
			activeChannelId = channelId;
			callStatus = lib.Discord_Call_GetStatus(call);
			selfMute = lib.Discord_Call_GetSelfMute(call);
			selfDeaf = lib.Discord_Call_GetSelfDeaf(call);
			if (freshStart) {
				participants.clear();
				speaking.clear();
			}
			ending = false;
		}
		installCallCallbacks(call, channelId);
		refreshParticipantsFromNative();
	}

	private void installCallCallbacks(DiscordHandles.DiscordCall call, long channelId) {
		DiscordCallbacks.CallOnSpeakingStatusChanged speakingCb = (userId, isPlayingSound, userData) ->
				Minecraft.getInstance().execute(() -> {
					synchronized (lock) {
						if (activeChannelId != channelId) {
							return;
						}
						if (isPlayingSound) {
							speaking.add(userId);
						} else {
							speaking.remove(userId);
						}
					}
				});
		DiscordCallbacks.CallOnParticipantChanged participantCb = (userId, added, userData) ->
				Minecraft.getInstance().execute(() -> {
					synchronized (lock) {
						if (activeChannelId != channelId) {
							return;
						}
						if (!added) {
							participants.remove(userId);
							speaking.remove(userId);
						}
					}
					refreshParticipantsFromNative();
				});
		DiscordCallbacks.CallOnVoiceStateChanged voiceCb = (userId, userData) ->
				Minecraft.getInstance().execute(this::refreshParticipantsFromNative);
		DiscordCallbacks.CallOnStatusChanged statusCb = (status, error, errorDetail, userData) ->
				Minecraft.getInstance().execute(() -> {
					synchronized (lock) {
						if (activeChannelId != channelId) {
							return;
						}
						callStatus = status;
						if (status == CDiscord.CALL_STATUS_CONNECTED
								|| status == CDiscord.CALL_STATUS_RECONNECTING) {
							outboundCallingChannels.remove(channelId);
						}
						if (status == CDiscord.CALL_STATUS_DISCONNECTED
								|| status == CDiscord.CALL_STATUS_DISCONNECTING) {
							outboundCallingChannels.remove(channelId);
						}
					}
					if (status == CDiscord.CALL_STATUS_DISCONNECTED) {
						reconcileNow();
					} else {
						refreshParticipantsFromNative();
					}
				});
		pin(speakingCb);
		pin(participantCb);
		pin(voiceCb);
		pin(statusCb);
		lib.Discord_Call_SetSpeakingStatusChangedCallback(call, speakingCb, null, null);
		lib.Discord_Call_SetParticipantChangedCallback(call, participantCb, null, null);
		lib.Discord_Call_SetOnVoiceStateChangedCallback(call, voiceCb, null, null);
		lib.Discord_Call_SetStatusChangedCallback(call, statusCb, null, null);
	}

	private void refreshParticipantsFromNative() {
		DiscordHandles.DiscordCall call;
		long channelId;
		synchronized (lock) {
			call = ownedCall;
			channelId = activeChannelId;
			if (call == null) {
				return;
			}
			callStatus = lib.Discord_Call_GetStatus(call);
			selfMute = lib.Discord_Call_GetSelfMute(call);
			selfDeaf = lib.Discord_Call_GetSelfDeaf(call);
		}

		DiscordHandles.DiscordUInt64Span span = new DiscordHandles.DiscordUInt64Span();
		span.ptr = null;
		span.size = 0;
		span.write();
		lib.Discord_Call_GetParticipants(call, span);
		span.read();

		List<Long> ids = new ArrayList<>();
		try {
			if (span.ptr != null && span.size > 0) {
				int count = (int) Math.min(span.size, Integer.MAX_VALUE);
				for (int i = 0; i < count; i++) {
					ids.add(span.ptr.getLong((long) i * 8L));
				}
			}
		} finally {
			if (span.ptr != null) {
				lib.Discord_Free(span.ptr);
			}
		}

		Map<Long, ParticipantState> next = new LinkedHashMap<>();
		long selfId = session.getSelfUserId();
		for (long userId : ids) {
			String name;
			String avatar;
			if (userId == selfId) {
				name = session.getSelfDisplayName();
				avatar = session.getSelfAvatarUrl();
			} else {
				ResolvedUser resolved = resolveUser(userId);
				name = resolved.name();
				avatar = resolved.avatarUrl();
				DiscordAvatarCache.request(userId, avatar);
			}
			boolean mute = false;
			boolean deaf = false;
			DiscordHandles.DiscordVoiceStateHandle voice = new DiscordHandles.DiscordVoiceStateHandle();
			if (lib.Discord_Call_GetVoiceStateHandle(call, userId, voice)) {
				try {
					mute = lib.Discord_VoiceStateHandle_SelfMute(voice);
					deaf = lib.Discord_VoiceStateHandle_SelfDeaf(voice);
				} finally {
					lib.Discord_VoiceStateHandle_Drop(voice);
				}
			}
			if (userId == selfId) {
				mute = selfMute;
				deaf = selfDeaf;
			}
			next.put(userId, new ParticipantState(userId, name, avatar, mute, deaf));
		}

		synchronized (lock) {
			if (activeChannelId != channelId || ownedCall != call) {
				return;
			}
			participants.clear();
			participants.putAll(next);
			speaking.retainAll(next.keySet());
		}
	}

	private ResolvedUser resolveUser(long userId) {
		DiscordHandles.DiscordUserHandle user = new DiscordHandles.DiscordUserHandle();
		if (!lib.Discord_Client_GetUser(client, userId, user)) {
			return new ResolvedUser("User " + Long.toUnsignedString(userId), "");
		}
		try {
			String display = session.readDisplayNamePublic(user);
			String username = session.readUsernamePublic(user);
			String name = (display == null || display.isBlank())
					? (username == null || username.isBlank() ? "User" : username)
					: display;
			String avatar = session.readAvatarUrlPublic(user);
			return new ResolvedUser(name, avatar == null ? "" : avatar);
		} finally {
			lib.Discord_UserHandle_Drop(user);
		}
	}

	private void clearOwnedCall() {
		synchronized (lock) {
			dropOwnedUnlocked();
			outboundCallingChannels.clear();
		}
	}

	private void dropOwnedUnlocked() {
		if (ownedCall != null) {
			try {
				lib.Discord_Call_Drop(ownedCall);
			} catch (Throwable t) {
				Blobcraft.LOGGER.warn("Failed to drop Discord call handle", t);
			}
		}
		ownedCall = null;
		activeChannelId = 0L;
		callStatus = CDiscord.CALL_STATUS_DISCONNECTED;
		participants.clear();
		speaking.clear();
		selfMute = false;
		selfDeaf = false;
		ending = false;
	}

	private void pin(Object callback) {
		callbackPins.add(callback);
	}

	private static ParticipantSnapshot toSnapshot(ParticipantState state, boolean talking, boolean self) {
		return new ParticipantSnapshot(
				state.userId,
				state.name,
				state.avatarUrl,
				state.muted,
				state.deafened,
				talking,
				self
		);
	}

	private record Adopted(DiscordHandles.DiscordCall call, long channelId, int status) {
	}

	private record ParticipantState(long userId, String name, String avatarUrl, boolean muted, boolean deafened) {
	}

	private record ResolvedUser(String name, String avatarUrl) {
	}

	public record ParticipantSnapshot(
			long userId,
			String name,
			String avatarUrl,
			boolean muted,
			boolean deafened,
			boolean speaking,
			boolean self
	) {
	}

	public record CallSnapshot(
			long channelId,
			int status,
			boolean calling,
			boolean selfMute,
			boolean selfDeaf,
			List<ParticipantSnapshot> participants,
			long friendUserId
	) {
		static CallSnapshot empty() {
			return new CallSnapshot(0L, CDiscord.CALL_STATUS_DISCONNECTED, false, false, false, List.of(), 0L);
		}

		public boolean active() {
			return channelId != 0L
					&& status != CDiscord.CALL_STATUS_DISCONNECTED
					&& status != CDiscord.CALL_STATUS_DISCONNECTING;
		}
	}
}
