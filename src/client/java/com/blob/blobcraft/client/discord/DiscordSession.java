package com.blob.blobcraft.client.discord;

import com.blob.blobcraft.Blobcraft;
import com.blob.blobcraft.client.config.BlobcraftConfig;
import com.blob.blobcraft.client.discord.jna.CDiscord;
import com.blob.blobcraft.client.discord.jna.DiscordCallbacks;
import com.blob.blobcraft.client.discord.jna.DiscordHandles;
import com.blob.blobcraft.client.discord.jna.DiscordString;
import com.blob.blobcraft.client.discord.ui.ChatHubScreen;
import com.blob.blobcraft.client.discord.ui.MessagePopupOverlay;
import com.blob.blobcraft.client.discord.ui.PopOutChatManager;
import com.blob.blobcraft.client.discord.variant.DiscordDevFeatures;
import com.sun.jna.Native;
import com.sun.jna.Pointer;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Owns the live Discord Social SDK client: auth, presence, friends, and DMs.
 */
public final class DiscordSession {
	private final CDiscord lib;
	private final DiscordHandles.DiscordClient client = new DiscordHandles.DiscordClient();

	/** Strong refs so JNA callbacks are not GC'd while native code still holds them. */
	private final List<Object> callbackPins = new ArrayList<>();

	private DiscordHandles.DiscordAuthorizationCodeVerifier pendingVerifier;
	private DiscordHandles.DiscordAuthorizationArgs pendingArgs;
	private DiscordHandles.DiscordAuthorizationCodeChallenge pendingChallenge;
	private boolean started;
	private boolean ready;
	private boolean hasConnectedOnce;
	private long reconnectAtMillis;
	private int reconnectAttempts;
	private long selfUserId;
	private String selfDisplayName = "";
	private String selfAvatarUrl = "";
	private final VoiceCallManager voiceCalls;

	// --- account linking / auth state ---

	/** How the player is (or is not) signed in to Discord. */
	public enum AccountMode { NONE, LINKED, PROVISIONAL }

	/** Lifecycle of the current sign-in attempt. */
	public enum AuthPhase { IDLE, WORKING, READY, FAILED }

	private enum AuthAttempt { NONE, LINK, PROVISIONAL }

	/** How long a browser OAuth round-trip may take before we surface a timeout. */
	private static final long LINK_TIMEOUT_MILLIS = 180_000L;
	/** Refresh the short-lived guest token this long before it expires. */
	private static final long PROVISIONAL_REFRESH_MARGIN_MILLIS = 600_000L;

	private volatile AccountMode accountMode = AccountMode.NONE;
	private volatile AuthPhase authPhase = AuthPhase.IDLE;
	private volatile String authError = "";
	private AuthAttempt lastAttempt = AuthAttempt.NONE;
	/** Bumped per auth attempt so stale SDK callbacks from abandoned attempts are ignored. */
	private int authSeq;
	private long authStartedAtMillis;
	private volatile String currentAccessToken = "";
	/** Bot-issued provisional access token; doubles as the merge credential when linking later. */
	private String provisionalAuthToken = "";
	private long provisionalExpiresAtMillis;
	private boolean provisionalRefreshInFlight;

	private final RichPresenceManager richPresence;

	public DiscordSession(CDiscord lib) {
		this.lib = lib;
		this.voiceCalls = new VoiceCallManager(lib, client, this);
		this.richPresence = new RichPresenceManager(lib, client);
	}

	public VoiceCallManager voiceCalls() {
		return voiceCalls;
	}

	public RichPresenceManager richPresence() {
		return richPresence;
	}

	public void start() {
		if (started) {
			return;
		}
		started = true;

		lib.Discord_Client_Init(client);
		lib.Discord_Client_SetApplicationId(client, DiscordClientId.CLIENT_ID);

		DiscordCallbacks.LogCallback logCb = (message, severity, userData) ->
				Blobcraft.LOGGER.info("[DiscordSDK] {}", DiscordStrings.toJava(message));
		pin(logCb);
		lib.Discord_Client_AddLogCallback(client, logCb, null, null, CDiscord.LOG_INFO);

		DiscordCallbacks.StatusChangedCallback statusCb = (status, error, errorDetail, userData) -> {
			Blobcraft.LOGGER.info("Discord status -> {} (error={}, detail={})", statusName(status), error, errorDetail);
			if (status == CDiscord.STATUS_READY) {
				reconnectAttempts = 0;
				reconnectAtMillis = 0L;
				onReady();
				return;
			}
			if (error != CDiscord.ERROR_NONE) {
				Blobcraft.LOGGER.error("Discord connection error {} detail={}", error, errorDetail);
			}
			if (status == CDiscord.STATUS_DISCONNECTED) {
				ready = false;
				if (hasConnectedOnce && reconnectAtMillis == 0L) {
					long delay = Math.min(30_000L, 2_000L * (1L << Math.min(reconnectAttempts, 4)));
					reconnectAtMillis = System.currentTimeMillis() + delay;
					Blobcraft.LOGGER.info("Discord disconnected — reconnecting in {} ms", delay);
				} else if (!hasConnectedOnce && authPhase == AuthPhase.WORKING && error != CDiscord.ERROR_NONE) {
					setAuthFailure("Could not connect to Discord (error " + error + ", detail " + errorDetail + ")");
				}
			}
		};
		pin(statusCb);
		lib.Discord_Client_SetStatusChangedCallback(client, statusCb, null, null);

		DiscordCallbacks.MessageCreatedCallback messageCb = (messageId, userData) -> onMessageCreated(messageId);
		pin(messageCb);
		lib.Discord_Client_SetMessageCreatedCallback(client, messageCb, null, null);

		DiscordCallbacks.ActivityInviteCallback inviteCb = (invite, userData) -> onActivityInviteCreated(invite);
		pin(inviteCb);
		lib.Discord_Client_SetActivityInviteCreatedCallback(client, inviteCb, null, null);

		DiscordCallbacks.LobbyMemberAddedCallback memberAddedCb = (lobbyId, userId, userData) ->
				com.blob.blobcraft.client.presence.ProvisionalLobbySession.onLobbyMemberAdded(lobbyId, userId);
		pin(memberAddedCb);
		lib.Discord_Client_SetLobbyMemberAddedCallback(client, memberAddedCb, null, null);

		DiscordCallbacks.LobbyMemberRemovedCallback memberRemovedCb = (lobbyId, userId, userData) ->
				com.blob.blobcraft.client.presence.ProvisionalLobbySession.onLobbyMemberRemoved(lobbyId, userId);
		pin(memberRemovedCb);
		lib.Discord_Client_SetLobbyMemberRemovedCallback(client, memberRemovedCb, null, null);

		DiscordCallbacks.NoAudioInputCallback noAudioCb = (inputDetected, userData) ->
				com.blob.blobcraft.client.presence.ProvisionalLobbySession.noteNoAudioInput(inputDetected);
		pin(noAudioCb);
		lib.Discord_Client_SetNoAudioInputCallback(client, noAudioCb, null, null);

		Optional<DiscordTokenStore.Tokens> saved = DiscordTokenStore.load();
		String savedMode = BlobcraftConfig.get().discordAccountMode;
		if (saved.isPresent()) {
			Blobcraft.LOGGER.info("Found saved Discord refresh token — refreshing session silently");
			authPhase = AuthPhase.WORKING;
			lastAttempt = AuthAttempt.LINK;
			authSeq++;
			authStartedAtMillis = System.currentTimeMillis();
			refreshAndConnect(saved.get().refreshToken());
		} else if ("provisional".equals(savedMode)) {
			Blobcraft.LOGGER.info("Guest (provisional) account mode — fetching fresh guest token");
			beginProvisional();
		} else {
			if ("linked".equals(savedMode)) {
				// Token file removed externally; drop back to the unlinked state.
				BlobcraftConfig.get().discordAccountMode = "unset";
				BlobcraftConfig.save();
			}
			Blobcraft.LOGGER.info("No Discord account configured — waiting for the player to link (no auto-auth)");
		}
	}

	public void runCallbacks() {
		if (started) {
			lib.Discord_RunCallbacks();
			maintainAuth();
			if (ready) {
				richPresence.tick();
				voiceCalls.tick();
				com.blob.blobcraft.client.presence.ProvisionalLobbySession.tick();
			} else if (reconnectAtMillis != 0L && System.currentTimeMillis() >= reconnectAtMillis) {
				reconnectAtMillis = 0L;
				reconnectAttempts++;
				Blobcraft.LOGGER.info("Discord reconnect attempt {}", reconnectAttempts);
				lib.Discord_Client_Connect(client);
			}
		}
	}

	public boolean isReady() {
		return ready;
	}

	public long getSelfUserId() {
		return selfUserId;
	}

	public String getSelfDisplayName() {
		return selfDisplayName == null || selfDisplayName.isBlank() ? "You" : selfDisplayName;
	}

	public String getSelfAvatarUrl() {
		return selfAvatarUrl == null ? "" : selfAvatarUrl;
	}

	/**
	 * Sends a reply to the popup's conversation target (DM recipient or linked lobby).
	 */
	public void sendReply(ReplyTarget target, String content, Consumer<Boolean> onDone) {
		sendReply(target, content, (ok, messageId) -> onDone.accept(ok));
	}

	/**
	 * Sends a reply and reports both success and the Discord message id (0 on failure).
	 */
	public void sendReply(ReplyTarget target, String content, BiConsumer<Boolean, Long> onDone) {
		if (target == null || !target.isValid() || content == null || content.isBlank()) {
			onDone.accept(false, 0L);
			return;
		}
		switch (target.kind()) {
			case DM -> sendDirectMessage(target.id(), content, onDone);
			case LOBBY -> sendLobbyMessage(target.id(), content, onDone);
		}
	}

	public List<DiscordFriend> listFriends() {
		return listRelationships(CDiscord.RELATIONSHIP_FRIEND);
	}

	/** Users the current account has blocked (for the unblock UI). */
	public List<DiscordFriend> listBlockedUsers() {
		return listRelationships(CDiscord.RELATIONSHIP_BLOCKED);
	}

	private List<DiscordFriend> listRelationships(int relationshipType) {
		List<DiscordFriend> friends = new ArrayList<>();
		if (!ready) {
			return friends;
		}

		DiscordHandles.DiscordRelationshipHandleSpan span = new DiscordHandles.DiscordRelationshipHandleSpan();
		span.ptr = null;
		span.size = 0;
		span.write();
		lib.Discord_Client_GetRelationships(client, span);
		span.read();

		if (span.ptr == null || span.size <= 0) {
			return friends;
		}

		int count = (int) Math.min(span.size, Integer.MAX_VALUE);
		int stride = Native.POINTER_SIZE;
		for (int i = 0; i < count; i++) {
			Pointer element = span.ptr.share((long) i * stride);
			DiscordHandles.DiscordRelationshipHandle rel = new DiscordHandles.DiscordRelationshipHandle(element);
			try {
				if (lib.Discord_RelationshipHandle_DiscordRelationshipType(rel) != relationshipType) {
					continue;
				}
				DiscordHandles.DiscordUserHandle user = new DiscordHandles.DiscordUserHandle();
				if (!lib.Discord_RelationshipHandle_User(rel, user)) {
					continue;
				}
				try {
					long id = lib.Discord_UserHandle_Id(user);
					String username = readUsername(user);
					String display = readDisplayName(user);
					int status = lib.Discord_UserHandle_Status(user);
					String avatarUrl = readAvatarUrl(user);
					DiscordAvatarCache.request(id, avatarUrl);
					friends.add(new DiscordFriend(id, username, display, status, avatarUrl));
				} finally {
					lib.Discord_UserHandle_Drop(user);
				}
			} finally {
				lib.Discord_RelationshipHandle_Drop(rel);
			}
		}
		return friends;
	}

	public Optional<DiscordFriend> findFriend(String name) {
		if (name == null || name.isBlank()) {
			return Optional.empty();
		}
		String needle = name.toLowerCase();
		List<DiscordFriend> friends = listFriends();
		Optional<DiscordFriend> exactUser = friends.stream()
				.filter(f -> f.username() != null && f.username().equalsIgnoreCase(needle))
				.findFirst();
		if (exactUser.isPresent()) {
			return exactUser;
		}
		Optional<DiscordFriend> exactDisplay = friends.stream()
				.filter(f -> f.displayName() != null && f.displayName().equalsIgnoreCase(name))
				.findFirst();
		if (exactDisplay.isPresent()) {
			return exactDisplay;
		}
		List<DiscordFriend> prefix = friends.stream().filter(f -> f.matches(name)).toList();
		return prefix.size() == 1 ? Optional.of(prefix.getFirst()) : Optional.empty();
	}

	// --- relationship management ---

	/** Blocks the user on the Discord level; they vanish from the friends relationship list. */
	public void blockUser(long userId, Consumer<Boolean> onDone) {
		relationshipAction("BlockUser", userId, onDone,
				cb -> lib.Discord_Client_BlockUser(client, userId, cb, null, null));
	}

	public void unblockUser(long userId, Consumer<Boolean> onDone) {
		relationshipAction("UnblockUser", userId, onDone,
				cb -> lib.Discord_Client_UnblockUser(client, userId, cb, null, null));
	}

	/**
	 * Removes the friendship with the target user. The hub's friends list shows Discord
	 * friendships (GetRelationships type FRIEND), so this uses RemoveDiscordAndGameFriend —
	 * RemoveGameFriend would only drop a game-scoped friendship and leave the entry visible.
	 */
	public void removeFriend(long userId, Consumer<Boolean> onDone) {
		relationshipAction("RemoveDiscordAndGameFriend", userId, onDone,
				cb -> lib.Discord_Client_RemoveDiscordAndGameFriend(client, userId, cb, null, null));
	}

	private void relationshipAction(
			String label,
			long userId,
			Consumer<Boolean> onDone,
			Consumer<DiscordCallbacks.UpdateRelationshipCallback> invoke
	) {
		if (!ready || userId == 0L) {
			onDone.accept(false);
			return;
		}
		DiscordCallbacks.UpdateRelationshipCallback cb = (result, userData) -> {
			boolean ok = lib.Discord_ClientResult_Successful(result);
			if (!ok) {
				Blobcraft.LOGGER.error("{} failed for user {}: {}", label, userId, resultError(result));
			}
			onDone.accept(ok);
		};
		pin(cb);
		invoke.accept(cb);
	}

	// --- Discord-native activity invites (friend-to-friend, no relay) ---

	/**
	 * Sends a Discord activity invite. Requires the current rich presence to carry a
	 * party + join secret (see {@link RichPresenceManager}); the invitee must be online.
	 */
	public void sendActivityInvite(long userId, String content, Consumer<Boolean> onDone) {
		if (!ready || userId == 0L) {
			onDone.accept(false);
			return;
		}
		DiscordCallbacks.SendActivityInviteCallback cb = (result, userData) -> {
			boolean ok = lib.Discord_ClientResult_Successful(result);
			if (!ok) {
				Blobcraft.LOGGER.error("SendActivityInvite to {} failed: {}", userId, resultError(result));
			}
			onDone.accept(ok);
		};
		pin(cb);
		lib.Discord_Client_SendActivityInvite(client, userId, DiscordStrings.fromJava(content), cb, null, null);
	}

	/** Accepts a (cloned, owned) activity invite; delivers the lobby join secret on success. */
	public void acceptActivityInvite(
			DiscordHandles.DiscordActivityInvite invite,
			BiConsumer<Boolean, String> onDone
	) {
		if (!ready || invite == null) {
			onDone.accept(false, "");
			return;
		}
		DiscordCallbacks.AcceptActivityInviteCallback cb = (result, joinSecret, userData) -> {
			boolean ok = lib.Discord_ClientResult_Successful(result);
			String secret = ok ? DiscordStrings.toJava(joinSecret) : "";
			if (!ok) {
				Blobcraft.LOGGER.error("AcceptActivityInvite failed: {}", resultError(result));
			}
			lib.Discord_ActivityInvite_Drop(invite);
			onDone.accept(ok, secret);
		};
		pin(cb);
		lib.Discord_Client_AcceptActivityInvite(client, invite, cb, null, null);
	}

	/** Releases an owned activity invite that will not be accepted. */
	public void discardActivityInvite(DiscordHandles.DiscordActivityInvite invite) {
		if (invite != null) {
			lib.Discord_ActivityInvite_Drop(invite);
		}
	}

	public void sendDirectMessage(long recipientId, String content, Consumer<Boolean> onDone) {
		sendDirectMessage(recipientId, content, (ok, messageId) -> onDone.accept(ok));
	}

	public void sendDirectMessage(long recipientId, String content, BiConsumer<Boolean, Long> onDone) {
		if (!ready) {
			onDone.accept(false, 0L);
			return;
		}
		DiscordCallbacks.SendUserMessageCallback cb = (result, messageId, userData) -> {
			boolean ok = lib.Discord_ClientResult_Successful(result);
			if (!ok) {
				Blobcraft.LOGGER.error("SendUserMessage failed: {}", resultError(result));
				onDone.accept(false, 0L);
				return;
			}
			ChatHubPrefs.touchCommunication(recipientId, System.currentTimeMillis());
			rememberDmChannelFromMessageId(recipientId, messageId);
			onDone.accept(true, messageId);
		};
		pin(cb);
		lib.Discord_Client_SendUserMessage(client, recipientId, DiscordStrings.fromJava(content), cb, null, null);
	}

	/**
	 * Fetches the most recent {@code limit} DM messages with {@code recipientId}.
	 * Oldest-first order for chat rendering.
	 * Empty list means no game-scoped DM channel yet (Discord 404) or no messages.
	 */
	public CompletableFuture<List<ChatMessage>> fetchDmHistory(long recipientId, int limit) {
		CompletableFuture<List<ChatMessage>> future = new CompletableFuture<>();
		if (!ready) {
			future.complete(List.of());
			return future;
		}
		int clamped = Math.clamp(limit, 1, 200);
		DiscordCallbacks.UserMessagesWithLimitCallback cb = (result, messages, userData) -> {
			if (!lib.Discord_ClientResult_Successful(result)) {
				String error = resultError(result);
				// 404 "Unknown Channel" is expected when no game DM has been started yet.
				if (error != null && error.toLowerCase().contains("unknown channel")) {
					Blobcraft.LOGGER.debug("GetUserMessagesWithLimit: no game DM channel yet for {}", recipientId);
				} else {
					Blobcraft.LOGGER.warn("GetUserMessagesWithLimit failed: {}", error);
				}
				future.complete(List.of());
				return;
			}
			rememberDmChannelsFromSpan(recipientId, messages);
			List<ChatMessage> list = copyMessages(messages);
			if (!list.isEmpty()) {
				ChatMessage newest = list.getLast();
				ChatHubPrefs.touchCommunication(recipientId, newest.timestampMillis());
			}
			future.complete(list);
		};
		pin(cb);
		lib.Discord_Client_GetUserMessagesWithLimit(client, recipientId, clamped, cb, null, null);
		return future;
	}

	/**
	 * Fetches the most recent {@code limit} lobby/channel messages for {@code lobbyId}.
	 * Oldest-first order for chat rendering.
	 */
	public CompletableFuture<List<ChatMessage>> fetchLobbyHistory(long lobbyId, int limit) {
		CompletableFuture<List<ChatMessage>> future = new CompletableFuture<>();
		if (!ready) {
			future.complete(List.of());
			return future;
		}
		int clamped = Math.clamp(limit, 1, 200);
		DiscordCallbacks.GetLobbyMessagesCallback cb = (result, messages, userData) -> {
			if (!lib.Discord_ClientResult_Successful(result)) {
				Blobcraft.LOGGER.warn("GetLobbyMessagesWithLimit failed: {}", resultError(result));
				future.complete(List.of());
				return;
			}
			future.complete(copyMessages(messages));
		};
		pin(cb);
		lib.Discord_Client_GetLobbyMessagesWithLimit(client, lobbyId, clamped, cb, null, null);
		return future;
	}

	/**
	 * Outcome of an SDK fetch, including the SDK's retry hints from {@code ClientResult}.
	 * {@code retryAfterSeconds} is only meaningful when {@code retryable} is true.
	 */
	public record FetchResult<T>(boolean success, boolean retryable, float retryAfterSeconds, String error, T value) {
		static <T> FetchResult<T> ok(T value) {
			return new FetchResult<>(true, false, 0f, null, value);
		}

		static <T> FetchResult<T> failed(String error, boolean retryable, float retryAfterSeconds, T emptyValue) {
			return new FetchResult<>(false, retryable, retryAfterSeconds, error, emptyValue);
		}
	}

	private static final int HTTP_TOO_MANY_REQUESTS = 429;
	private static final Pattern RETRY_AFTER_PATTERN = Pattern.compile("\"retry_after\"\\s*:\\s*([0-9.]+)");

	/**
	 * Builds a failed {@link FetchResult} from a ClientResult. The SDK reports HTTP 429s with
	 * {@code Retryable=false} and no {@code RetryAfter}, so both are recovered from the HTTP
	 * status and the {@code retry_after} field of the response body.
	 */
	private <T> FetchResult<T> failedResult(String operation, DiscordHandles.DiscordClientResult result, T emptyValue) {
		String error = resultError(result);
		int status = lib.Discord_ClientResult_Status(result);
		boolean retryable = lib.Discord_ClientResult_Retryable(result);
		float retryAfterSeconds = lib.Discord_ClientResult_RetryAfter(result);
		if (status == HTTP_TOO_MANY_REQUESTS && !retryable) {
			retryable = true;
		}
		if (retryable && retryAfterSeconds <= 0f) {
			retryAfterSeconds = parseRetryAfter(responseBody(result));
		}
		Blobcraft.LOGGER.error(
				"{} failed: {} (status={}, retryable={}, retryAfter={}s)",
				operation, error, status, retryable, retryAfterSeconds);
		return FetchResult.failed(error, retryable, retryAfterSeconds, emptyValue);
	}

	private String responseBody(DiscordHandles.DiscordClientResult result) {
		DiscordString.ByReference out = DiscordStrings.emptyOut();
		lib.Discord_ClientResult_ResponseBody(result, out);
		return DiscordStrings.toJava(out);
	}

	private static float parseRetryAfter(String responseBody) {
		if (responseBody == null || responseBody.isBlank()) {
			return 0f;
		}
		Matcher matcher = RETRY_AFTER_PATTERN.matcher(responseBody);
		if (matcher.find()) {
			try {
				return Float.parseFloat(matcher.group(1));
			} catch (NumberFormatException ignored) {
				// fall through to 0 — caller applies a minimum delay anyway
			}
		}
		return 0f;
	}

	/**
	 * Async fetch of servers the user is in. Completes after {@link #runCallbacks()} pumps the SDK.
	 */
	public CompletableFuture<List<DiscordGuild>> fetchGuilds() {
		return fetchGuildsDetailed().thenApply(FetchResult::value);
	}

	public CompletableFuture<FetchResult<List<DiscordGuild>>> fetchGuildsDetailed() {
		CompletableFuture<FetchResult<List<DiscordGuild>>> future = new CompletableFuture<>();
		if (!ready) {
			future.complete(FetchResult.failed("Discord is not ready.", false, 0f, List.of()));
			return future;
		}
		DiscordCallbacks.GetUserGuildsCallback cb = (result, guilds, userData) -> {
			if (!lib.Discord_ClientResult_Successful(result)) {
				future.complete(failedResult("GetUserGuilds", result, List.of()));
				return;
			}
			future.complete(FetchResult.ok(copyGuilds(guilds)));
		};
		pin(cb);
		lib.Discord_Client_GetUserGuilds(client, cb, null, null);
		return future;
	}

	/**
	 * Async fetch of channels in a guild. Prefer linkable text channels for suggestions.
	 */
	public CompletableFuture<List<DiscordChannel>> fetchChannels(long guildId) {
		return fetchChannelsDetailed(guildId).thenApply(FetchResult::value);
	}

	public CompletableFuture<FetchResult<List<DiscordChannel>>> fetchChannelsDetailed(long guildId) {
		CompletableFuture<FetchResult<List<DiscordChannel>>> future = new CompletableFuture<>();
		if (!ready) {
			future.complete(FetchResult.failed("Discord is not ready.", false, 0f, List.of()));
			return future;
		}
		DiscordCallbacks.GetGuildChannelsCallback cb = (result, channels, userData) -> {
			if (!lib.Discord_ClientResult_Successful(result)) {
				future.complete(failedResult("GetGuildChannels", result, List.of()));
				return;
			}
			future.complete(FetchResult.ok(copyChannels(channels)));
		};
		pin(cb);
		lib.Discord_Client_GetGuildChannels(client, guildId, cb, null, null);
		return future;
	}

	public CompletableFuture<Optional<DiscordGuild>> findGuild(String name) {
		return fetchGuilds().thenApply(guilds -> {
			List<DiscordGuild> matches = guilds.stream().filter(g -> g.matches(name)).toList();
			if (matches.size() == 1) {
				return Optional.of(matches.getFirst());
			}
			return guilds.stream()
					.filter(g -> g.name() != null && g.name().equalsIgnoreCase(name))
					.findFirst();
		});
	}

	public CompletableFuture<Optional<DiscordChannel>> findChannel(long guildId, String name) {
		return fetchChannels(guildId).thenApply(channels -> {
			List<DiscordChannel> matches = channels.stream().filter(c -> c.matches(name)).toList();
			if (matches.size() == 1) {
				return Optional.of(matches.getFirst());
			}
			return channels.stream()
					.filter(c -> c.name() != null && c.name().equalsIgnoreCase(name))
					.findFirst();
		});
	}

	/**
	 * Link a guild text channel to an already server-created lobby (player must have CanLinkLobby).
	 * Tries Social SDK first, then Bearer {@code PATCH /lobbies/{id}/channel-linking}.
	 *
	 * @return future completing with {@code null} on success, or an error message
	 */
	public CompletableFuture<String> linkChannelToLobbyFuture(long lobbyId, long channelId) {
		CompletableFuture<String> future = new CompletableFuture<>();
		if (!ready) {
			future.complete("Discord is not ready.");
			return future;
		}
		DiscordCallbacks.LinkOrUnlinkChannelCallback linkCb = (linkResult, ud) -> {
			if (lib.Discord_ClientResult_Successful(linkResult)) {
				future.complete(null);
				return;
			}
			String sdkError = resultError(linkResult);
			if (sdkError != null && sdkError.toLowerCase().contains("already linked")) {
				future.complete(sdkError);
				return;
			}
			Blobcraft.LOGGER.warn("LinkChannelToLobby SDK failed ({}), trying Bearer channel-linking", sdkError);
			Optional<DiscordTokenStore.Tokens> tokens = DiscordTokenStore.load();
			if (tokens.isEmpty()) {
				future.complete(sdkError);
				return;
			}
			DiscordBearerRest.linkChannel(tokens.get().accessToken(), lobbyId, channelId)
					.whenComplete((v, err) -> {
						if (err != null) {
							future.complete(sdkError + "; Bearer fallback: " + err.getMessage());
						} else {
							future.complete(null);
						}
					});
		};
		pin(linkCb);
		lib.Discord_Client_LinkChannelToLobby(client, lobbyId, channelId, linkCb, null, null);
		return future;
	}

	/** Send to the live lobby linked to this Discord channel. */
	public void sendChannelMessage(DiscordChannel channel, String content, Consumer<String> onResult) {
		if (!ready) {
			onResult.accept("Discord is not ready.");
			return;
		}

		Long lobbyId = channel.linkedLobbyId();
		if (lobbyId == null || lobbyId == 0L) {
			onResult.accept("Channel #" + channel.suggestion()
					+ " is not linked or is not available to your Discord account.");
			return;
		}

		final long targetLobby = lobbyId;
		sendLobbyMessage(targetLobby, content, ok -> {
			if (ok) {
				onResult.accept(null);
				return;
			}
			DiscordDevFeatures.tryRepairLobbyMember(
					channel.id(),
					targetLobby,
					selfUserId,
					retryDone -> sendLobbyMessage(targetLobby, content, retryDone),
					onResult
			);
		});
	}

	private void sendLobbyMessage(long lobbyId, String content, Consumer<Boolean> onDone) {
		sendLobbyMessage(lobbyId, content, (ok, messageId) -> onDone.accept(ok));
	}

	private void sendLobbyMessage(long lobbyId, String content, BiConsumer<Boolean, Long> onDone) {
		DiscordCallbacks.SendUserMessageCallback cb = (result, messageId, userData) -> {
			boolean ok = lib.Discord_ClientResult_Successful(result);
			if (!ok) {
				Blobcraft.LOGGER.error("SendLobbyMessage failed: {}", resultError(result));
				onDone.accept(false, 0L);
				return;
			}
			onDone.accept(true, messageId);
		};
		pin(cb);
		lib.Discord_Client_SendLobbyMessage(client, lobbyId, DiscordStrings.fromJava(content), cb, null, null);
	}

	/**
	 * Creates or joins a Discord Social SDK lobby by shared secret.
	 * Used by the nearby-player invite handshake (presence signaling relays the secret only).
	 */
	public void createOrJoinLobby(String secret, BiConsumer<Boolean, Long> onDone) {
		if (!ready || secret == null || secret.isBlank()) {
			onDone.accept(false, 0L);
			return;
		}
		DiscordCallbacks.CreateOrJoinLobbyCallback cb = (result, lobbyId, userData) -> {
			boolean ok = lib.Discord_ClientResult_Successful(result);
			if (!ok) {
				Blobcraft.LOGGER.error("CreateOrJoinLobby failed: {}", resultError(result));
				onDone.accept(false, 0L);
				return;
			}
			Blobcraft.LOGGER.info("CreateOrJoinLobby succeeded — lobbyId={}", lobbyId);
			onDone.accept(true, lobbyId);
		};
		pin(cb);
		lib.Discord_Client_CreateOrJoinLobby(client, DiscordStrings.fromJava(secret), cb, null, null);
	}

	public void leaveLobby(long lobbyId, Consumer<Boolean> onDone) {
		if (!ready || lobbyId == 0L) {
			if (onDone != null) {
				onDone.accept(false);
			}
			return;
		}
		DiscordCallbacks.LeaveLobbyCallback cb = (result, userData) -> {
			boolean ok = result == null || lib.Discord_ClientResult_Successful(result);
			if (!ok) {
				Blobcraft.LOGGER.warn("LeaveLobby failed: {}", resultError(result));
			}
			if (onDone != null) {
				onDone.accept(ok);
			}
		};
		pin(cb);
		lib.Discord_Client_LeaveLobby(client, lobbyId, cb, null, null);
	}

	public List<Long> listLobbyMemberIds(long lobbyId) {
		List<Long> out = new ArrayList<>();
		if (!ready || lobbyId == 0L) {
			return out;
		}
		DiscordHandles.DiscordLobbyHandle lobby = new DiscordHandles.DiscordLobbyHandle();
		if (!lib.Discord_Client_GetLobbyHandle(client, lobbyId, lobby)) {
			return out;
		}
		try {
			DiscordHandles.DiscordUInt64Span span = new DiscordHandles.DiscordUInt64Span();
			lib.Discord_LobbyHandle_LobbyMemberIds(lobby, span);
			if (span.ptr == null || span.size <= 0) {
				return out;
			}
			int count = (int) Math.min(span.size, Integer.MAX_VALUE);
			for (int i = 0; i < count; i++) {
				out.add(span.ptr.getLong(i * 8L));
			}
		} finally {
			lib.Discord_LobbyHandle_Drop(lobby);
		}
		return out;
	}

	public String resolveUserDisplayName(long userId) {
		if (userId == 0L) {
			return "Player";
		}
		if (userId == selfUserId) {
			return getSelfDisplayName();
		}
		DiscordHandles.DiscordUserHandle user = new DiscordHandles.DiscordUserHandle();
		if (!lib.Discord_Client_GetUser(client, userId, user)) {
			return "Player";
		}
		try {
			String display = readDisplayName(user);
			String username = readUsername(user);
			return (display == null || display.isBlank()) ? username : display;
		} finally {
			lib.Discord_UserHandle_Drop(user);
		}
	}

	public record AudioDeviceInfo(String id, String name, boolean isDefault) {
	}

	public void getInputDevices(Consumer<List<AudioDeviceInfo>> onDone) {
		if (!ready) {
			onDone.accept(List.of());
			return;
		}
		DiscordCallbacks.GetInputDevicesCallback cb = (devices, userData) -> {
			List<AudioDeviceInfo> list = new ArrayList<>();
			if (devices != null && devices.ptr != null && devices.size > 0) {
				int count = (int) Math.min(devices.size, Integer.MAX_VALUE);
				int stride = Native.POINTER_SIZE;
				for (int i = 0; i < count; i++) {
					DiscordHandles.DiscordAudioDevice device =
							new DiscordHandles.DiscordAudioDevice(devices.ptr.share((long) i * stride));
					try {
						DiscordString.ByReference idOut = DiscordStrings.emptyOut();
						DiscordString.ByReference nameOut = DiscordStrings.emptyOut();
						lib.Discord_AudioDevice_Id(device, idOut);
						lib.Discord_AudioDevice_Name(device, nameOut);
						boolean isDefault = lib.Discord_AudioDevice_IsDefault(device);
						list.add(new AudioDeviceInfo(
								DiscordStrings.toJava(idOut),
								DiscordStrings.toJava(nameOut),
								isDefault
						));
					} finally {
						lib.Discord_AudioDevice_Drop(device);
					}
				}
			}
			onDone.accept(list);
		};
		pin(cb);
		lib.Discord_Client_GetInputDevices(client, cb, null, null);
	}

	public void getCurrentInputDevice(Consumer<AudioDeviceInfo> onDone) {
		if (!ready) {
			onDone.accept(null);
			return;
		}
		DiscordCallbacks.GetCurrentInputDeviceCallback cb = (device, userData) -> {
			if (device == null || device.opaque == null) {
				onDone.accept(null);
				return;
			}
			try {
				DiscordString.ByReference idOut = DiscordStrings.emptyOut();
				DiscordString.ByReference nameOut = DiscordStrings.emptyOut();
				lib.Discord_AudioDevice_Id(device, idOut);
				lib.Discord_AudioDevice_Name(device, nameOut);
				boolean isDefault = lib.Discord_AudioDevice_IsDefault(device);
				onDone.accept(new AudioDeviceInfo(
						DiscordStrings.toJava(idOut),
						DiscordStrings.toJava(nameOut),
						isDefault
				));
			} finally {
				lib.Discord_AudioDevice_Drop(device);
			}
		};
		pin(cb);
		lib.Discord_Client_GetCurrentInputDevice(client, cb, null, null);
	}

	public void setInputDevice(String deviceId, Consumer<Boolean> onDone) {
		if (!ready || deviceId == null || deviceId.isBlank()) {
			if (onDone != null) {
				onDone.accept(false);
			}
			return;
		}
		DiscordCallbacks.SetInputDeviceCallback cb = (result, userData) -> {
			boolean ok = result == null || lib.Discord_ClientResult_Successful(result);
			if (!ok) {
				Blobcraft.LOGGER.warn("SetInputDevice failed: {}", resultError(result));
			}
			if (onDone != null) {
				onDone.accept(ok);
			}
		};
		pin(cb);
		lib.Discord_Client_SetInputDevice(client, DiscordStrings.fromJava(deviceId), cb, null, null);
	}

	public String getDefaultAudioDeviceId() {
		DiscordString.ByReference out = DiscordStrings.emptyOut();
		lib.Discord_Client_GetDefaultAudioDeviceId(out);
		return DiscordStrings.toJava(out);
	}

	private List<ChatMessage> copyMessages(DiscordHandles.DiscordMessageHandleSpan span) {
		List<ChatMessage> list = new ArrayList<>();
		if (span == null || span.ptr == null || span.size <= 0) {
			return list;
		}
		int count = (int) Math.min(span.size, Integer.MAX_VALUE);
		int stride = Native.POINTER_SIZE;
		for (int i = 0; i < count; i++) {
			DiscordHandles.DiscordMessageHandle message =
					new DiscordHandles.DiscordMessageHandle(span.ptr.share((long) i * stride));
			try {
				long id = lib.Discord_MessageHandle_Id(message);
				long authorId = lib.Discord_MessageHandle_AuthorId(message);
				boolean self = authorId != 0L && authorId == selfUserId;
				String authorName = self ? getSelfDisplayName() : "Discord user";
				String avatarUrl = self ? getSelfAvatarUrl() : "";
				DiscordHandles.DiscordUserHandle author = new DiscordHandles.DiscordUserHandle();
				if (lib.Discord_MessageHandle_Author(message, author)) {
					try {
						String display = readDisplayName(author);
						String username = readUsername(author);
						authorName = (display == null || display.isBlank()) ? username : display;
						avatarUrl = readAvatarUrl(author);
					} finally {
						lib.Discord_UserHandle_Drop(author);
					}
				}
				ResolvedBody body = resolveMessageBody(message);
				if (body.text().isBlank()) {
					continue;
				}
				long timestamp = lib.Discord_MessageHandle_SentTimestamp(message);
				DiscordAvatarCache.request(authorId, avatarUrl);
				list.add(new ChatMessage(
						id,
						authorId,
						authorName,
						avatarUrl,
						body.text(),
						timestamp > 0L ? timestamp : 0L,
						self,
						ChatMessage.SendState.SENT,
						body.mediaNotice()
				));
			} finally {
				lib.Discord_MessageHandle_Drop(message);
			}
		}
		// SDK order is newest-first in practice; normalize to oldest-first for the chat UI.
		list.sort((a, b) -> {
			int byTime = Long.compare(a.timestampMillis(), b.timestampMillis());
			if (byTime != 0) {
				return byTime;
			}
			return Long.compare(a.id(), b.id());
		});
		return list;
	}

	private List<DiscordGuild> copyGuilds(DiscordHandles.DiscordGuildMinimalSpan span) {
		List<DiscordGuild> list = new ArrayList<>();
		if (span == null || span.ptr == null || span.size <= 0) {
			return list;
		}
		int count = (int) Math.min(span.size, Integer.MAX_VALUE);
		int stride = Native.POINTER_SIZE;
		for (int i = 0; i < count; i++) {
			DiscordHandles.DiscordGuildMinimal guild = new DiscordHandles.DiscordGuildMinimal(span.ptr.share((long) i * stride));
			try {
				long id = lib.Discord_GuildMinimal_Id(guild);
				DiscordString.ByReference nameOut = DiscordStrings.emptyOut();
				lib.Discord_GuildMinimal_Name(guild, nameOut);
				list.add(new DiscordGuild(id, DiscordStrings.toJava(nameOut)));
			} finally {
				lib.Discord_GuildMinimal_Drop(guild);
			}
		}
		return list;
	}

	private List<DiscordChannel> copyChannels(DiscordHandles.DiscordGuildChannelSpan span) {
		List<DiscordChannel> list = new ArrayList<>();
		if (span == null || span.ptr == null || span.size <= 0) {
			return list;
		}
		int count = (int) Math.min(span.size, Integer.MAX_VALUE);
		int stride = Native.POINTER_SIZE;
		for (int i = 0; i < count; i++) {
			DiscordHandles.DiscordGuildChannel channel = new DiscordHandles.DiscordGuildChannel(span.ptr.share((long) i * stride));
			try {
				int type = lib.Discord_GuildChannel_Type(channel);
				boolean linkable = lib.Discord_GuildChannel_IsLinkable(channel);
				// Suggest text channels and anything Discord marks linkable.
				if (type != CDiscord.CHANNEL_TYPE_GUILD_TEXT && !linkable) {
					continue;
				}
				long id = lib.Discord_GuildChannel_Id(channel);
				DiscordString.ByReference nameOut = DiscordStrings.emptyOut();
				lib.Discord_GuildChannel_Name(channel, nameOut);
				Long linkedLobbyId = null;
				DiscordHandles.DiscordLinkedLobby linked = new DiscordHandles.DiscordLinkedLobby();
				if (lib.Discord_GuildChannel_LinkedLobby(channel, linked)) {
					linkedLobbyId = lib.Discord_LinkedLobby_LobbyId(linked);
					lib.Discord_LinkedLobby_Drop(linked);
				}
				list.add(new DiscordChannel(
						id,
						DiscordStrings.toJava(nameOut),
						type,
						linkable,
						lib.Discord_GuildChannel_IsViewableAndWriteableByAllMembers(channel),
						linkedLobbyId
				));
			} finally {
				lib.Discord_GuildChannel_Drop(channel);
			}
		}
		return list;
	}

	/**
	 * A Discord-native activity invite arrived. The SDK owns the handle only for the
	 * duration of this callback, so clone it before handing off to the UI flow.
	 */
	private void onActivityInviteCreated(DiscordHandles.DiscordActivityInvite invite) {
		if (invite == null) {
			return;
		}
		int type = lib.Discord_ActivityInvite_Type(invite);
		if (type != CDiscord.ACTIVITY_ACTION_TYPE_JOIN) {
			Blobcraft.LOGGER.info("Ignoring activity invite of type {} (only Join is handled)", type);
			return;
		}
		if (!lib.Discord_ActivityInvite_IsValid(invite)) {
			return;
		}
		long senderId = lib.Discord_ActivityInvite_SenderId(invite);
		DiscordHandles.DiscordActivityInvite owned = new DiscordHandles.DiscordActivityInvite();
		owned.opaque = null;
		owned.write();
		lib.Discord_ActivityInvite_Clone(owned, invite);
		String senderName = resolveUserDisplayName(senderId);
		Blobcraft.LOGGER.info("Activity invite received from {} ({})", senderName, senderId);
		FriendActivityInvites.onInviteReceived(this, owned, senderId, senderName);
	}

	private void onReady() {
		ready = true;
		hasConnectedOnce = true;
		authPhase = AuthPhase.READY;
		authError = "";
		if (accountMode == AccountMode.NONE) {
			accountMode = AccountMode.LINKED;
		}
		cacheSelfUserId();
		Blobcraft.LOGGER.info("Discord client Ready (selfUserId={})", selfUserId);
		richPresence.onReady();
		DiscordAccessCache.refresh(this);
		PopOutChatManager.onDiscordReady();
		voiceCalls.onDiscordReady();
	}

	private void cacheSelfUserId() {
		DiscordHandles.DiscordUserHandle user = new DiscordHandles.DiscordUserHandle();
		lib.Discord_Client_GetCurrentUser(client, user);
		try {
			selfUserId = lib.Discord_UserHandle_Id(user);
			String display = readDisplayName(user);
			String username = readUsername(user);
			selfDisplayName = (display == null || display.isBlank()) ? username : display;
			selfAvatarUrl = readAvatarUrl(user);
			DiscordAvatarCache.request(selfUserId, selfAvatarUrl);
		} finally {
			lib.Discord_UserHandle_Drop(user);
		}
	}

	private void onMessageCreated(long messageId) {
		DiscordHandles.DiscordMessageHandle message = new DiscordHandles.DiscordMessageHandle();
		if (!lib.Discord_Client_GetMessageHandle(client, messageId, message)) {
			return;
		}
		try {
			boolean fromLobby = false;
			long lobbyId = 0L;
			DiscordHandles.DiscordLobbyHandle lobby = new DiscordHandles.DiscordLobbyHandle();
			if (lib.Discord_MessageHandle_Lobby(message, lobby)) {
				try {
					fromLobby = true;
					lobbyId = lib.Discord_LobbyHandle_Id(lobby);
				} finally {
					lib.Discord_LobbyHandle_Drop(lobby);
				}
			}

			long authorId = lib.Discord_MessageHandle_AuthorId(message);
			boolean self = authorId != 0L && authorId == selfUserId;

			String authorName = self ? getSelfDisplayName() : "Discord user";
			String avatarUrl = self ? getSelfAvatarUrl() : "";
			DiscordHandles.DiscordUserHandle author = new DiscordHandles.DiscordUserHandle();
			if (lib.Discord_MessageHandle_Author(message, author)) {
				try {
					String display = readDisplayName(author);
					String username = readUsername(author);
					authorName = (display == null || display.isBlank()) ? username : display;
					avatarUrl = readAvatarUrl(author);
				} finally {
					lib.Discord_UserHandle_Drop(author);
				}
			}

			ResolvedBody body = resolveMessageBody(message);
			if (body.text().isBlank()) {
				return;
			}

			long timestamp = lib.Discord_MessageHandle_SentTimestamp(message);
			ChatMessage chatMessage = new ChatMessage(
					messageId,
					authorId,
					authorName,
					avatarUrl,
					body.text(),
					timestamp > 0L ? timestamp : System.currentTimeMillis(),
					self,
					ChatMessage.SendState.SENT,
					body.mediaNotice()
			);

			ReplyTarget replyTarget;
			if (fromLobby && lobbyId != 0L) {
				replyTarget = ReplyTarget.lobby(lobbyId);
			} else if (self) {
				long recipientId = lib.Discord_MessageHandle_RecipientId(message);
				if (recipientId == 0L) {
					return;
				}
				replyTarget = ReplyTarget.dm(recipientId);
			} else {
				replyTarget = ReplyTarget.dm(authorId);
			}

			if (replyTarget.kind() == ReplyTarget.Kind.DM) {
				ChatHubPrefs.touchCommunication(replyTarget.id(), chatMessage.timestampMillis());
				long channelId = lib.Discord_MessageHandle_ChannelId(message);
				if (channelId != 0L) {
					voiceCalls.rememberDmChannel(replyTarget.id(), channelId);
				}
			}

			DiscordAvatarCache.request(authorId, avatarUrl);

			// Always fan out to any matching persistent pop-out panel.
			PopOutChatManager.appendLive(replyTarget, chatMessage);

			// Provisional lobby chat lives only in the lobby chat overlay — never as a
			// DM-style notification popup or chat-hub live message.
			if (fromLobby && lobbyId != 0L
					&& lobbyId == com.blob.blobcraft.client.presence.ProvisionalLobbySession.lobbyId()) {
				com.blob.blobcraft.client.discord.ui.LobbyChatOverlay.append(chatMessage);
				return;
			}

			// While the chat hub is open, feed live messages into it and suppress the HUD popup.
			if (ChatHubScreen.isOpen()) {
				ChatHubScreen.onLiveMessage(replyTarget, chatMessage);
				return;
			}

			if (self) {
				return;
			}

			// If a pop-out already covers this conversation, skip the timed side popup.
			if (!PopOutChatManager.isOpen(replyTarget)) {
				MessagePopupOverlay.show(authorId, authorName, body.text(), replyTarget);
			}
		} finally {
			lib.Discord_MessageHandle_Drop(message);
		}
	}

	/**
	 * Text body for a message. When Discord only sent non-text content (image, sticker, etc.),
	 * returns a short human-readable notice instead of dropping the message.
	 */
	private ResolvedBody resolveMessageBody(DiscordHandles.DiscordMessageHandle message) {
		DiscordString.ByReference contentOut = DiscordStrings.emptyOut();
		lib.Discord_MessageHandle_Content(message, contentOut);
		String content = DiscordStrings.toJava(contentOut);
		if (!content.isBlank()) {
			return new ResolvedBody(content, false);
		}

		DiscordHandles.DiscordAdditionalContent extra = new DiscordHandles.DiscordAdditionalContent();
		if (!lib.Discord_MessageHandle_AdditionalContent(message, extra)) {
			return new ResolvedBody("", false);
		}
		try {
			int type = lib.Discord_AdditionalContent_Type(extra);
			int count = Byte.toUnsignedInt(lib.Discord_AdditionalContent_Count(extra));
			String notice = mediaNoticeLabel(type, Math.max(1, count));
			return new ResolvedBody(notice, true);
		} finally {
			lib.Discord_AdditionalContent_Drop(extra);
		}
	}

	private static String mediaNoticeLabel(int type, int count) {
		return switch (type) {
			case CDiscord.ADDITIONAL_CONTENT_ATTACHMENT ->
					count == 1 ? "sent an image" : "sent " + count + " images";
			case CDiscord.ADDITIONAL_CONTENT_STICKER ->
					count == 1 ? "sent a sticker" : "sent " + count + " stickers";
			case CDiscord.ADDITIONAL_CONTENT_EMBED ->
					count == 1 ? "sent an embed" : "sent " + count + " embeds";
			case CDiscord.ADDITIONAL_CONTENT_POLL -> "sent a poll";
			case CDiscord.ADDITIONAL_CONTENT_VOICE_MESSAGE -> "sent a voice message";
			case CDiscord.ADDITIONAL_CONTENT_THREAD -> "started a thread";
			default -> count == 1 ? "sent an attachment" : "sent " + count + " attachments";
		};
	}

	private record ResolvedBody(String text, boolean mediaNotice) {
	}

	public AccountMode accountMode() {
		return accountMode;
	}

	public AuthPhase authPhase() {
		return authPhase;
	}

	public String authError() {
		return authError == null ? "" : authError;
	}

	/** Live access token (linked or provisional) for Worker calls; empty until authenticated. */
	public String currentAccessToken() {
		return currentAccessToken == null ? "" : currentAccessToken;
	}

	/**
	 * Player-initiated Discord account linking (browser OAuth / PKCE). If the player is
	 * currently on a provisional (guest) account, the token exchange runs through the
	 * provisional-merge endpoint so guest friends/DMs/lobbies carry over to the linked account.
	 */
	public void beginLinkDiscord() {
		if (authPhase == AuthPhase.WORKING) {
			return;
		}
		lastAttempt = AuthAttempt.LINK;
		authPhase = AuthPhase.WORKING;
		authError = "";
		authSeq++;
		authStartedAtMillis = System.currentTimeMillis();
		beginAuthorize();
	}

	/**
	 * Player-initiated guest mode: a provisional Discord account keyed to the Minecraft UUID.
	 * Guest tokens are short-lived and never written to disk — a fresh one is fetched every
	 * launch and again shortly before expiry (see {@link #maintainAuth()}).
	 */
	public void beginProvisional() {
		if (authPhase == AuthPhase.WORKING) {
			return;
		}
		lastAttempt = AuthAttempt.PROVISIONAL;
		authPhase = AuthPhase.WORKING;
		authError = "";
		authSeq++;
		authStartedAtMillis = System.currentTimeMillis();
		BlobcraftConfig.get().discordAccountMode = "provisional";
		BlobcraftConfig.save();
		fetchProvisionalToken(true);
	}

	/** Re-runs whatever sign-in flow failed last (used by the error/retry UI). */
	public void retryLastAuth() {
		if (authPhase == AuthPhase.WORKING) {
			return;
		}
		if (lastAttempt == AuthAttempt.PROVISIONAL) {
			beginProvisional();
		} else {
			beginLinkDiscord();
		}
	}

	/**
	 * Disconnects from Discord and forgets the stored account entirely. All other mod
	 * features and normal gameplay keep working; Discord surfaces simply go inactive
	 * until the player links again.
	 */
	public void unlink() {
		Blobcraft.LOGGER.info("Unlinking Discord account (player request) — Disconnect() + clearing stored token");
		authSeq++;
		hasConnectedOnce = false;
		reconnectAtMillis = 0L;
		reconnectAttempts = 0;
		ready = false;
		selfUserId = 0L;
		selfDisplayName = "";
		selfAvatarUrl = "";
		currentAccessToken = "";
		provisionalAuthToken = "";
		provisionalExpiresAtMillis = 0L;
		provisionalRefreshInFlight = false;
		accountMode = AccountMode.NONE;
		authPhase = AuthPhase.IDLE;
		authError = "";
		lastAttempt = AuthAttempt.NONE;
		DiscordTokenStore.clear();
		BlobcraftConfig.get().discordAccountMode = "unset";
		BlobcraftConfig.save();
		// Zero friend data on disk: pins, last-communication times, and DM color keys
		// all reference friend user IDs from the account being unlinked.
		ChatHubPrefs.clearAll();
		ConversationColors.clearDmEntries();
		lib.Discord_Client_Disconnect(client);
	}

	private void setAuthFailure(String message) {
		authPhase = AuthPhase.FAILED;
		authError = message == null ? "Unknown Discord sign-in error" : message;
		Blobcraft.LOGGER.error("Discord sign-in failed: {}", authError);
		com.blob.blobcraft.client.discord.ui.DiscordOverlayRenderer.showNotice(
				"Discord sign-in failed — retry from BlobCraft settings");
	}

	/** Per-tick auth housekeeping: OAuth timeout + provisional token refresh-on-need. */
	private void maintainAuth() {
		long now = System.currentTimeMillis();
		if (authPhase == AuthPhase.WORKING
				&& lastAttempt == AuthAttempt.LINK
				&& authStartedAtMillis != 0L
				&& now - authStartedAtMillis >= LINK_TIMEOUT_MILLIS) {
			authSeq++; // ignore any late SDK callback from the abandoned attempt
			setAuthFailure("Timed out waiting for Discord authorization");
			return;
		}
		if (accountMode == AccountMode.PROVISIONAL
				&& provisionalExpiresAtMillis != 0L
				&& !provisionalRefreshInFlight
				&& now >= provisionalExpiresAtMillis - PROVISIONAL_REFRESH_MARGIN_MILLIS) {
			Blobcraft.LOGGER.info("Guest Discord token nearing expiry — refreshing in place");
			provisionalRefreshInFlight = true;
			fetchProvisionalToken(false);
		}
	}

	private void beginAuthorize() {
		final int seq = authSeq;
		// Merge path: an active guest account gets migrated into the linked account.
		final boolean mergeProvisional = accountMode == AccountMode.PROVISIONAL
				&& provisionalAuthToken != null && !provisionalAuthToken.isBlank();
		final String mergeToken = provisionalAuthToken;

		pendingVerifier = new DiscordHandles.DiscordAuthorizationCodeVerifier();
		pendingVerifier.opaque = null;
		pendingVerifier.write();
		lib.Discord_Client_CreateAuthorizationCodeVerifier(client, pendingVerifier);

		pendingChallenge = new DiscordHandles.DiscordAuthorizationCodeChallenge();
		pendingChallenge.opaque = null;
		pendingChallenge.write();
		lib.Discord_AuthorizationCodeVerifier_Challenge(pendingVerifier, pendingChallenge);

		DiscordString.ByValue scopes = DiscordStrings.fromJava(DiscordStrings.DEFAULT_COMMUNICATION_SCOPES);

		pendingArgs = new DiscordHandles.DiscordAuthorizationArgs();
		lib.Discord_AuthorizationArgs_Init(pendingArgs);
		lib.Discord_AuthorizationArgs_SetClientId(pendingArgs, DiscordClientId.CLIENT_ID);
		lib.Discord_AuthorizationArgs_SetScopes(pendingArgs, scopes);
		lib.Discord_AuthorizationArgs_SetCodeChallenge(pendingArgs, pendingChallenge);

		DiscordCallbacks.AuthorizationCallback authCb = (result, code, redirectUri, userData) -> {
			if (seq != authSeq) {
				return;
			}
			if (!lib.Discord_ClientResult_Successful(result)) {
				setAuthFailure("Authorization was declined or failed: " + resultError(result));
				return;
			}
			Blobcraft.LOGGER.info("Discord Authorize OK — exchanging code for token{}",
					mergeProvisional ? " (merging guest account)" : "");
			String codeStr = DiscordStrings.toJava(code);
			String redirectStr = DiscordStrings.toJava(redirectUri);

			DiscordString.ByReference verifierOut = DiscordStrings.emptyOut();
			lib.Discord_AuthorizationCodeVerifier_Verifier(pendingVerifier, verifierOut);
			DiscordString.ByValue verifierStr = DiscordStrings.copy(verifierOut);

			DiscordCallbacks.TokenExchangeCallback tokenCb = (tokenResult, accessToken, refreshToken, tokenType, expiresIn, scope, ud) -> {
				if (seq != authSeq) {
					return;
				}
				if (!lib.Discord_ClientResult_Successful(tokenResult)) {
					setAuthFailure("Token exchange failed: " + resultError(tokenResult));
					return;
				}
				String access = DiscordStrings.toJava(accessToken);
				String refresh = DiscordStrings.toJava(refreshToken);
				DiscordTokenStore.save(new DiscordTokenStore.Tokens(access, refresh));
				accountMode = AccountMode.LINKED;
				provisionalAuthToken = "";
				provisionalExpiresAtMillis = 0L;
				BlobcraftConfig.get().discordAccountMode = "linked";
				BlobcraftConfig.save();
				Blobcraft.LOGGER.info("Discord access token received — updating client token");
				updateTokenAndConnect(access);
			};
			pin(tokenCb);

			if (mergeProvisional) {
				lib.Discord_Client_GetTokenFromProvisionalMerge(
						client,
						DiscordClientId.CLIENT_ID,
						DiscordStrings.fromJava(codeStr),
						verifierStr,
						DiscordStrings.fromJava(redirectStr),
						CDiscord.EXTERNAL_AUTH_DISCORD_BOT_ISSUED_ACCESS_TOKEN,
						DiscordStrings.fromJava(mergeToken),
						tokenCb,
						null,
						null
				);
			} else {
				lib.Discord_Client_GetToken(
						client,
						DiscordClientId.CLIENT_ID,
						DiscordStrings.fromJava(codeStr),
						verifierStr,
						DiscordStrings.fromJava(redirectStr),
						tokenCb,
						null,
						null
				);
			}
		};
		pin(authCb);

		Blobcraft.LOGGER.info("Opening Discord authorization (Public Client / PKCE, communication scopes)…");
		lib.Discord_Client_Authorize(client, pendingArgs, authCb, null, null);
	}

	private void refreshAndConnect(String refreshToken) {
		final int seq = authSeq;
		DiscordCallbacks.TokenExchangeCallback refreshCb = (result, accessToken, newRefresh, tokenType, expiresIn, scopes, userData) -> {
			if (seq != authSeq) {
				return;
			}
			if (!lib.Discord_ClientResult_Successful(result)) {
				// No silent re-auth: clear the dead token and surface a player-facing retry state.
				DiscordTokenStore.clear();
				lastAttempt = AuthAttempt.LINK;
				setAuthFailure("Discord sign-in expired or was revoked: " + resultError(result));
				return;
			}
			String access = DiscordStrings.toJava(accessToken);
			String refresh = DiscordStrings.toJava(newRefresh);
			DiscordTokenStore.save(new DiscordTokenStore.Tokens(access, refresh));
			accountMode = AccountMode.LINKED;
			if (!"linked".equals(BlobcraftConfig.get().discordAccountMode)) {
				BlobcraftConfig.get().discordAccountMode = "linked";
				BlobcraftConfig.save();
			}
			Blobcraft.LOGGER.info("Discord token refreshed — connecting");
			updateTokenAndConnect(access);
		};
		pin(refreshCb);

		lib.Discord_Client_RefreshToken(
				client,
				DiscordClientId.CLIENT_ID,
				DiscordStrings.fromJava(refreshToken),
				refreshCb,
				null,
				null
		);
	}

	/**
	 * Fetches a provisional (guest) token from the BlobCraft Worker, keyed to the player's
	 * Minecraft UUID. {@code connectAfter} is true for initial sign-in and false for the
	 * in-place refresh, which per Discord's guidance just swaps the token without reconnecting.
	 */
	private void fetchProvisionalToken(boolean connectAfter) {
		final int seq = authSeq;
		var minecraft = net.minecraft.client.Minecraft.getInstance();
		var user = minecraft.getUser();
		if (user == null || user.getProfileId() == null) {
			provisionalRefreshInFlight = false;
			setAuthFailure("Minecraft profile unavailable — cannot create a guest account");
			return;
		}
		String baseUrl = DiscordProvisionalAuth.httpBaseFromConfig();
		if (baseUrl.isBlank()) {
			provisionalRefreshInFlight = false;
			setAuthFailure("Guest mode needs the BlobCraft service URL (presenceWsUrl) set in config/blobcraft.json");
			return;
		}
		String externalId = user.getProfileId().toString();
		String displayName = user.getName() == null ? "" : user.getName();
		DiscordProvisionalAuth.fetchToken(baseUrl, externalId, displayName).whenComplete((response, error) ->
				minecraft.execute(() -> {
					provisionalRefreshInFlight = false;
					if (connectAfter && seq != authSeq) {
						return;
					}
					if (error != null || response == null || response.accessToken().isBlank()) {
						String reason = error != null ? error.getMessage() : "empty token response";
						if (connectAfter) {
							setAuthFailure("Guest sign-in failed: " + reason);
						} else {
							// Refresh failure is retried on the next maintainAuth pass.
							Blobcraft.LOGGER.warn("Guest token refresh failed ({}) — will retry", reason);
						}
						return;
					}
					provisionalAuthToken = response.accessToken();
					provisionalExpiresAtMillis = System.currentTimeMillis() + response.expiresInSeconds() * 1000L;
					accountMode = AccountMode.PROVISIONAL;
					Blobcraft.LOGGER.info("Guest Discord token received (expires in {} s)", response.expiresInSeconds());
					if (connectAfter) {
						updateTokenAndConnect(response.accessToken());
					} else {
						updateTokenInPlace(response.accessToken());
					}
				}));
	}

	private void updateTokenAndConnect(String accessToken) {
		final int seq = authSeq;
		DiscordCallbacks.UpdateTokenCallback updateCb = (result, userData) -> {
			if (seq != authSeq) {
				return;
			}
			if (!lib.Discord_ClientResult_Successful(result)) {
				setAuthFailure("Discord rejected the access token: " + resultError(result));
				return;
			}
			Blobcraft.LOGGER.info("Discord token set — Connect()");
			currentAccessToken = accessToken;
			lib.Discord_Client_Connect(client);
		};
		pin(updateCb);

		lib.Discord_Client_UpdateToken(
				client,
				CDiscord.TOKEN_TYPE_BEARER,
				DiscordStrings.fromJava(accessToken),
				updateCb,
				null,
				null
		);
	}

	/** Token swap for a live session (guest refresh) — no reconnect needed per SDK docs. */
	private void updateTokenInPlace(String accessToken) {
		DiscordCallbacks.UpdateTokenCallback updateCb = (result, userData) -> {
			if (!lib.Discord_ClientResult_Successful(result)) {
				Blobcraft.LOGGER.warn("Guest token in-place update failed: {}", resultError(result));
				return;
			}
			currentAccessToken = accessToken;
			Blobcraft.LOGGER.info("Guest Discord token refreshed in place");
		};
		pin(updateCb);

		lib.Discord_Client_UpdateToken(
				client,
				CDiscord.TOKEN_TYPE_BEARER,
				DiscordStrings.fromJava(accessToken),
				updateCb,
				null,
				null
		);
	}

	private String readUsername(DiscordHandles.DiscordUserHandle user) {
		DiscordString.ByReference out = DiscordStrings.emptyOut();
		lib.Discord_UserHandle_Username(user, out);
		return DiscordStrings.toJava(out);
	}

	private String readDisplayName(DiscordHandles.DiscordUserHandle user) {
		DiscordString.ByReference out = DiscordStrings.emptyOut();
		lib.Discord_UserHandle_DisplayName(user, out);
		return DiscordStrings.toJava(out);
	}

	private String readAvatarUrl(DiscordHandles.DiscordUserHandle user) {
		DiscordString.ByReference out = DiscordStrings.emptyOut();
		lib.Discord_UserHandle_AvatarUrl(user, CDiscord.AVATAR_TYPE_PNG, CDiscord.AVATAR_TYPE_PNG, out);
		return DiscordStrings.toJava(out);
	}

	String readUsernamePublic(DiscordHandles.DiscordUserHandle user) {
		return readUsername(user);
	}

	String readDisplayNamePublic(DiscordHandles.DiscordUserHandle user) {
		return readDisplayName(user);
	}

	String readAvatarUrlPublic(DiscordHandles.DiscordUserHandle user) {
		return readAvatarUrl(user);
	}

	private void rememberDmChannelFromMessageId(long friendUserId, long messageId) {
		if (friendUserId == 0L || messageId == 0L) {
			return;
		}
		DiscordHandles.DiscordMessageHandle message = new DiscordHandles.DiscordMessageHandle();
		if (!lib.Discord_Client_GetMessageHandle(client, messageId, message)) {
			return;
		}
		try {
			long channelId = lib.Discord_MessageHandle_ChannelId(message);
			if (channelId != 0L) {
				voiceCalls.rememberDmChannel(friendUserId, channelId);
			}
		} finally {
			lib.Discord_MessageHandle_Drop(message);
		}
	}

	private void rememberDmChannelsFromSpan(long friendUserId, DiscordHandles.DiscordMessageHandleSpan span) {
		if (friendUserId == 0L || span == null || span.ptr == null || span.size <= 0) {
			return;
		}
		int count = (int) Math.min(span.size, Integer.MAX_VALUE);
		int stride = Native.POINTER_SIZE;
		for (int i = 0; i < count; i++) {
			DiscordHandles.DiscordMessageHandle message =
					new DiscordHandles.DiscordMessageHandle(span.ptr.share((long) i * stride));
			long channelId = lib.Discord_MessageHandle_ChannelId(message);
			if (channelId != 0L) {
				voiceCalls.rememberDmChannel(friendUserId, channelId);
				return;
			}
		}
	}

	private String resultError(DiscordHandles.DiscordClientResult result) {
		DiscordString.ByReference err = DiscordStrings.emptyOut();
		lib.Discord_ClientResult_Error(result, err);
		return DiscordStrings.toJava(err);
	}

	private String statusName(int status) {
		DiscordString.ByReference out = DiscordStrings.emptyOut();
		lib.Discord_Client_StatusToString(status, out);
		String name = DiscordStrings.toJava(out);
		return name.isEmpty() ? Integer.toString(status) : name;
	}

	private void pin(Object callback) {
		callbackPins.add(callback);
	}
}
