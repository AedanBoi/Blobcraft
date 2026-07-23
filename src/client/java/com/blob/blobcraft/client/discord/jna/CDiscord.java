package com.blob.blobcraft.client.discord.jna;

import com.sun.jna.Library;
import com.sun.jna.Pointer;

/**
 * Incremental JNA mapping of {@code cdiscord.h} — Phase 0/1 slice.
 */
public interface CDiscord extends Library {
	int ACTIVITY_TYPE_PLAYING = 0;
	int TOKEN_TYPE_BEARER = 1;
	int STATUS_DISCONNECTED = 0;
	int STATUS_READY = 3;
	int ERROR_NONE = 0;
	int LOG_INFO = 2;
	int RELATIONSHIP_FRIEND = 1;
	int RELATIONSHIP_BLOCKED = 2;

	/** {@code Discord_ActivityActionTypes} values. */
	int ACTIVITY_ACTION_TYPE_JOIN = 1;
	int ACTIVITY_ACTION_TYPE_JOIN_REQUEST = 5;

	/** {@code Discord_ActivityPartyPrivacy} values. */
	int ACTIVITY_PARTY_PRIVACY_PRIVATE = 0;
	int ACTIVITY_PARTY_PRIVACY_PUBLIC = 1;
	int CHANNEL_TYPE_GUILD_TEXT = 0;
	int AVATAR_TYPE_GIF = 0;
	int AVATAR_TYPE_WEBP = 1;
	int AVATAR_TYPE_PNG = 2;
	int AVATAR_TYPE_JPEG = 3;

	/** {@code Discord_StatusType} values from {@code cdiscord.h}. */
	int STATUS_TYPE_ONLINE = 0;
	int STATUS_TYPE_OFFLINE = 1;
	int STATUS_TYPE_BLOCKED = 2;
	int STATUS_TYPE_IDLE = 3;
	int STATUS_TYPE_DND = 4;
	int STATUS_TYPE_INVISIBLE = 5;
	int STATUS_TYPE_STREAMING = 6;
	int STATUS_TYPE_UNKNOWN = 7;

	/** {@code Discord_AdditionalContentType} values from {@code cdiscord.h}. */
	int ADDITIONAL_CONTENT_OTHER = 0;
	int ADDITIONAL_CONTENT_ATTACHMENT = 1;
	int ADDITIONAL_CONTENT_POLL = 2;
	int ADDITIONAL_CONTENT_VOICE_MESSAGE = 3;
	int ADDITIONAL_CONTENT_THREAD = 4;
	int ADDITIONAL_CONTENT_EMBED = 5;
	int ADDITIONAL_CONTENT_STICKER = 6;

	/** {@code Discord_ChannelType} values. */
	int CHANNEL_TYPE_DM = 1;
	int CHANNEL_TYPE_GROUP_DM = 3;
	int CHANNEL_TYPE_LOBBY = 17;
	int CHANNEL_TYPE_EPHEMERAL_DM = 18;

	/** {@code Discord_AuthenticationExternalAuthType} values. */
	int EXTERNAL_AUTH_OIDC = 0;
	int EXTERNAL_AUTH_DISCORD_BOT_ISSUED_ACCESS_TOKEN = 5;

	/** {@code Discord_Call_Status} values. */
	int CALL_STATUS_DISCONNECTED = 0;
	int CALL_STATUS_JOINING = 1;
	int CALL_STATUS_CONNECTING = 2;
	int CALL_STATUS_SIGNALING_CONNECTED = 3;
	int CALL_STATUS_CONNECTED = 4;
	int CALL_STATUS_RECONNECTING = 5;
	int CALL_STATUS_DISCONNECTING = 6;

	// --- global lifecycle ---

	void Discord_SetFreeThreaded();

	void Discord_ResetCallbacks();

	void Discord_RunCallbacks();

	Pointer Discord_Alloc(long size);

	void Discord_Free(Pointer ptr);

	// --- version ---

	int Discord_Client_GetVersionMajor();

	int Discord_Client_GetVersionMinor();

	int Discord_Client_GetVersionPatch();

	void Discord_Client_GetVersionHash(DiscordString.ByReference returnValue);

	void Discord_Client_GetDefaultPresenceScopes(DiscordString.ByReference returnValue);

	void Discord_Client_GetDefaultCommunicationScopes(DiscordString.ByReference returnValue);

	// --- client lifecycle ---

	void Discord_Client_Init(DiscordHandles.DiscordClient self);

	void Discord_Client_Drop(DiscordHandles.DiscordClient self);

	void Discord_Client_SetApplicationId(DiscordHandles.DiscordClient self, long applicationId);

	void Discord_Client_AddLogCallback(
			DiscordHandles.DiscordClient self,
			DiscordCallbacks.LogCallback callback,
			DiscordCallbacks.FreeFn callbackUserDataFree,
			Pointer callbackUserData,
			int minSeverity
	);

	void Discord_Client_SetStatusChangedCallback(
			DiscordHandles.DiscordClient self,
			DiscordCallbacks.StatusChangedCallback cb,
			DiscordCallbacks.FreeFn cbUserDataFree,
			Pointer cbUserData
	);

	void Discord_Client_StatusToString(int type, DiscordString.ByReference returnValue);

	void Discord_Client_ErrorToString(int type, DiscordString.ByReference returnValue);

	int Discord_Client_GetStatus(DiscordHandles.DiscordClient self);

	void Discord_Client_Connect(DiscordHandles.DiscordClient self);

	void Discord_Client_Disconnect(DiscordHandles.DiscordClient self);

	// --- client result ---

	boolean Discord_ClientResult_Successful(DiscordHandles.DiscordClientResult self);

	void Discord_ClientResult_Error(DiscordHandles.DiscordClientResult self, DiscordString.ByReference returnValue);

	boolean Discord_ClientResult_Retryable(DiscordHandles.DiscordClientResult self);

	float Discord_ClientResult_RetryAfter(DiscordHandles.DiscordClientResult self);

	int Discord_ClientResult_Status(DiscordHandles.DiscordClientResult self);

	void Discord_ClientResult_ResponseBody(DiscordHandles.DiscordClientResult self, DiscordString.ByReference returnValue);

	// --- authorization ---

	void Discord_AuthorizationArgs_Init(DiscordHandles.DiscordAuthorizationArgs self);

	void Discord_AuthorizationArgs_Drop(DiscordHandles.DiscordAuthorizationArgs self);

	void Discord_AuthorizationArgs_SetClientId(DiscordHandles.DiscordAuthorizationArgs self, long value);

	long Discord_AuthorizationArgs_ClientId(DiscordHandles.DiscordAuthorizationArgs self);

	void Discord_AuthorizationArgs_SetScopes(DiscordHandles.DiscordAuthorizationArgs self, DiscordString.ByValue value);

	void Discord_AuthorizationArgs_SetCodeChallenge(
			DiscordHandles.DiscordAuthorizationArgs self,
			DiscordHandles.DiscordAuthorizationCodeChallenge value
	);

	void Discord_Client_CreateAuthorizationCodeVerifier(
			DiscordHandles.DiscordClient self,
			DiscordHandles.DiscordAuthorizationCodeVerifier returnValue
	);

	void Discord_AuthorizationCodeVerifier_Drop(DiscordHandles.DiscordAuthorizationCodeVerifier self);

	void Discord_AuthorizationCodeVerifier_Challenge(
			DiscordHandles.DiscordAuthorizationCodeVerifier self,
			DiscordHandles.DiscordAuthorizationCodeChallenge returnValue
	);

	void Discord_AuthorizationCodeVerifier_Verifier(
			DiscordHandles.DiscordAuthorizationCodeVerifier self,
			DiscordString.ByReference returnValue
	);

	void Discord_AuthorizationCodeChallenge_Init(DiscordHandles.DiscordAuthorizationCodeChallenge self);

	void Discord_AuthorizationCodeChallenge_Drop(DiscordHandles.DiscordAuthorizationCodeChallenge self);

	void Discord_Client_Authorize(
			DiscordHandles.DiscordClient self,
			DiscordHandles.DiscordAuthorizationArgs args,
			DiscordCallbacks.AuthorizationCallback callback,
			DiscordCallbacks.FreeFn callbackUserDataFree,
			Pointer callbackUserData
	);

	void Discord_Client_GetToken(
			DiscordHandles.DiscordClient self,
			long applicationId,
			DiscordString.ByValue code,
			DiscordString.ByValue codeVerifier,
			DiscordString.ByValue redirectUri,
			DiscordCallbacks.TokenExchangeCallback callback,
			DiscordCallbacks.FreeFn callbackUserDataFree,
			Pointer callbackUserData
	);

	void Discord_Client_RefreshToken(
			DiscordHandles.DiscordClient self,
			long applicationId,
			DiscordString.ByValue refreshToken,
			DiscordCallbacks.TokenExchangeCallback callback,
			DiscordCallbacks.FreeFn callbackUserDataFree,
			Pointer callbackUserData
	);

	void Discord_Client_UpdateToken(
			DiscordHandles.DiscordClient self,
			int tokenType,
			DiscordString.ByValue token,
			DiscordCallbacks.UpdateTokenCallback callback,
			DiscordCallbacks.FreeFn callbackUserDataFree,
			Pointer callbackUserData
	);

	void Discord_Client_GetProvisionalToken(
			DiscordHandles.DiscordClient self,
			long applicationId,
			int externalAuthType,
			DiscordString.ByValue externalAuthToken,
			DiscordCallbacks.TokenExchangeCallback callback,
			DiscordCallbacks.FreeFn callbackUserDataFree,
			Pointer callbackUserData
	);

	/**
	 * Token exchange that also merges an existing provisional account (identified by
	 * {@code externalAuthType}/{@code externalAuthToken}) into the full Discord account
	 * behind the authorization {@code code}. Friends/DMs/lobby memberships carry over.
	 */
	void Discord_Client_GetTokenFromProvisionalMerge(
			DiscordHandles.DiscordClient self,
			long applicationId,
			DiscordString.ByValue code,
			DiscordString.ByValue codeVerifier,
			DiscordString.ByValue redirectUri,
			int externalAuthType,
			DiscordString.ByValue externalAuthToken,
			DiscordCallbacks.TokenExchangeCallback callback,
			DiscordCallbacks.FreeFn callbackUserDataFree,
			Pointer callbackUserData
	);

	// --- activity / rich presence ---

	void Discord_Activity_Init(DiscordHandles.DiscordActivity self);

	void Discord_Activity_Drop(DiscordHandles.DiscordActivity self);

	void Discord_Activity_SetType(DiscordHandles.DiscordActivity self, int value);

	void Discord_Activity_SetDetails(DiscordHandles.DiscordActivity self, DiscordString.ByReference value);

	void Discord_Activity_SetState(DiscordHandles.DiscordActivity self, DiscordString.ByReference value);

	void Discord_Client_UpdateRichPresence(
			DiscordHandles.DiscordClient self,
			DiscordHandles.DiscordActivity activity,
			DiscordCallbacks.UpdateRichPresenceCallback cb,
			DiscordCallbacks.FreeFn cbUserDataFree,
			Pointer cbUserData
	);

	// --- activity party / secrets (needed for joinable presence + activity invites) ---

	void Discord_ActivityParty_Init(DiscordHandles.DiscordActivityParty self);

	void Discord_ActivityParty_Drop(DiscordHandles.DiscordActivityParty self);

	void Discord_ActivityParty_SetId(DiscordHandles.DiscordActivityParty self, DiscordString.ByValue value);

	void Discord_ActivityParty_SetCurrentSize(DiscordHandles.DiscordActivityParty self, int value);

	void Discord_ActivityParty_SetMaxSize(DiscordHandles.DiscordActivityParty self, int value);

	void Discord_ActivityParty_SetPrivacy(DiscordHandles.DiscordActivityParty self, int value);

	void Discord_ActivitySecrets_Init(DiscordHandles.DiscordActivitySecrets self);

	void Discord_ActivitySecrets_Drop(DiscordHandles.DiscordActivitySecrets self);

	void Discord_ActivitySecrets_SetJoin(DiscordHandles.DiscordActivitySecrets self, DiscordString.ByValue value);

	void Discord_Activity_SetParty(DiscordHandles.DiscordActivity self, DiscordHandles.DiscordActivityParty value);

	void Discord_Activity_SetSecrets(DiscordHandles.DiscordActivity self, DiscordHandles.DiscordActivitySecrets value);

	// --- activity invites (Discord-native friend invites, no relay involved) ---

	void Discord_ActivityInvite_Init(DiscordHandles.DiscordActivityInvite self);

	void Discord_ActivityInvite_Drop(DiscordHandles.DiscordActivityInvite self);

	void Discord_ActivityInvite_Clone(
			DiscordHandles.DiscordActivityInvite self,
			DiscordHandles.DiscordActivityInvite rhs
	);

	long Discord_ActivityInvite_SenderId(DiscordHandles.DiscordActivityInvite self);

	int Discord_ActivityInvite_Type(DiscordHandles.DiscordActivityInvite self);

	boolean Discord_ActivityInvite_IsValid(DiscordHandles.DiscordActivityInvite self);

	void Discord_Client_SendActivityInvite(
			DiscordHandles.DiscordClient self,
			long userId,
			DiscordString.ByValue content,
			DiscordCallbacks.SendActivityInviteCallback cb,
			DiscordCallbacks.FreeFn cbUserDataFree,
			Pointer cbUserData
	);

	void Discord_Client_AcceptActivityInvite(
			DiscordHandles.DiscordClient self,
			DiscordHandles.DiscordActivityInvite invite,
			DiscordCallbacks.AcceptActivityInviteCallback cb,
			DiscordCallbacks.FreeFn cbUserDataFree,
			Pointer cbUserData
	);

	void Discord_Client_SetActivityInviteCreatedCallback(
			DiscordHandles.DiscordClient self,
			DiscordCallbacks.ActivityInviteCallback cb,
			DiscordCallbacks.FreeFn cbUserDataFree,
			Pointer cbUserData
	);

	// --- relationship management (block / unblock / remove friend) ---

	void Discord_Client_BlockUser(
			DiscordHandles.DiscordClient self,
			long userId,
			DiscordCallbacks.UpdateRelationshipCallback cb,
			DiscordCallbacks.FreeFn cbUserDataFree,
			Pointer cbUserData
	);

	void Discord_Client_UnblockUser(
			DiscordHandles.DiscordClient self,
			long userId,
			DiscordCallbacks.UpdateRelationshipCallback cb,
			DiscordCallbacks.FreeFn cbUserDataFree,
			Pointer cbUserData
	);

	/** Removes both the Discord friendship and the game friendship with the target user. */
	void Discord_Client_RemoveDiscordAndGameFriend(
			DiscordHandles.DiscordClient self,
			long userId,
			DiscordCallbacks.UpdateRelationshipCallback cb,
			DiscordCallbacks.FreeFn cbUserDataFree,
			Pointer cbUserData
	);

	/** Removes only the game friendship (Discord friendship, if any, stays intact). */
	void Discord_Client_RemoveGameFriend(
			DiscordHandles.DiscordClient self,
			long userId,
			DiscordCallbacks.UpdateRelationshipCallback cb,
			DiscordCallbacks.FreeFn cbUserDataFree,
			Pointer cbUserData
	);

	// --- users / relationships / DMs ---

	void Discord_Client_GetCurrentUser(DiscordHandles.DiscordClient self, DiscordHandles.DiscordUserHandle returnValue);

	void Discord_UserHandle_Drop(DiscordHandles.DiscordUserHandle self);

	long Discord_UserHandle_Id(DiscordHandles.DiscordUserHandle self);

	void Discord_UserHandle_DisplayName(DiscordHandles.DiscordUserHandle self, DiscordString.ByReference returnValue);

	void Discord_UserHandle_Username(DiscordHandles.DiscordUserHandle self, DiscordString.ByReference returnValue);

	boolean Discord_UserHandle_Avatar(DiscordHandles.DiscordUserHandle self, DiscordString.ByReference returnValue);

	void Discord_UserHandle_AvatarUrl(
			DiscordHandles.DiscordUserHandle self,
			int animatedType,
			int staticType,
			DiscordString.ByReference returnValue
	);

	int Discord_UserHandle_Status(DiscordHandles.DiscordUserHandle self);

	void Discord_RelationshipHandle_Drop(DiscordHandles.DiscordRelationshipHandle self);

	int Discord_RelationshipHandle_DiscordRelationshipType(DiscordHandles.DiscordRelationshipHandle self);

	long Discord_RelationshipHandle_Id(DiscordHandles.DiscordRelationshipHandle self);

	boolean Discord_RelationshipHandle_User(
			DiscordHandles.DiscordRelationshipHandle self,
			DiscordHandles.DiscordUserHandle returnValue
	);

	void Discord_Client_GetRelationships(
			DiscordHandles.DiscordClient self,
			DiscordHandles.DiscordRelationshipHandleSpan returnValue
	);

	void Discord_MessageHandle_Drop(DiscordHandles.DiscordMessageHandle self);

	boolean Discord_MessageHandle_Author(
			DiscordHandles.DiscordMessageHandle self,
			DiscordHandles.DiscordUserHandle returnValue
	);

	long Discord_MessageHandle_AuthorId(DiscordHandles.DiscordMessageHandle self);

	void Discord_MessageHandle_Content(DiscordHandles.DiscordMessageHandle self, DiscordString.ByReference returnValue);

	boolean Discord_MessageHandle_AdditionalContent(
			DiscordHandles.DiscordMessageHandle self,
			DiscordHandles.DiscordAdditionalContent returnValue
	);

	void Discord_AdditionalContent_Drop(DiscordHandles.DiscordAdditionalContent self);

	int Discord_AdditionalContent_Type(DiscordHandles.DiscordAdditionalContent self);

	byte Discord_AdditionalContent_Count(DiscordHandles.DiscordAdditionalContent self);

	boolean Discord_MessageHandle_Lobby(
			DiscordHandles.DiscordMessageHandle self,
			DiscordHandles.DiscordLobbyHandle returnValue
	);

	long Discord_MessageHandle_Id(DiscordHandles.DiscordMessageHandle self);

	long Discord_MessageHandle_SentTimestamp(DiscordHandles.DiscordMessageHandle self);

	long Discord_MessageHandle_RecipientId(DiscordHandles.DiscordMessageHandle self);

	void Discord_LobbyHandle_Drop(DiscordHandles.DiscordLobbyHandle self);

	long Discord_LobbyHandle_Id(DiscordHandles.DiscordLobbyHandle self);

	boolean Discord_Client_GetMessageHandle(
			DiscordHandles.DiscordClient self,
			long messageId,
			DiscordHandles.DiscordMessageHandle returnValue
	);

	void Discord_Client_GetUserMessagesWithLimit(
			DiscordHandles.DiscordClient self,
			long recipientId,
			int limit,
			DiscordCallbacks.UserMessagesWithLimitCallback cb,
			DiscordCallbacks.FreeFn cbUserDataFree,
			Pointer cbUserData
	);

	void Discord_Client_GetLobbyMessagesWithLimit(
			DiscordHandles.DiscordClient self,
			long lobbyId,
			int limit,
			DiscordCallbacks.GetLobbyMessagesCallback cb,
			DiscordCallbacks.FreeFn cbUserDataFree,
			Pointer cbUserData
	);

	void Discord_Client_SendUserMessage(
			DiscordHandles.DiscordClient self,
			long recipientId,
			DiscordString.ByValue content,
			DiscordCallbacks.SendUserMessageCallback cb,
			DiscordCallbacks.FreeFn cbUserDataFree,
			Pointer cbUserData
	);

	void Discord_Client_SetMessageCreatedCallback(
			DiscordHandles.DiscordClient self,
			DiscordCallbacks.MessageCreatedCallback cb,
			DiscordCallbacks.FreeFn cbUserDataFree,
			Pointer cbUserData
	);

	// --- guilds / channels / lobbies ---

	void Discord_GuildMinimal_Drop(DiscordHandles.DiscordGuildMinimal self);

	long Discord_GuildMinimal_Id(DiscordHandles.DiscordGuildMinimal self);

	void Discord_GuildMinimal_Name(DiscordHandles.DiscordGuildMinimal self, DiscordString.ByReference returnValue);

	void Discord_GuildChannel_Drop(DiscordHandles.DiscordGuildChannel self);

	long Discord_GuildChannel_Id(DiscordHandles.DiscordGuildChannel self);

	void Discord_GuildChannel_Name(DiscordHandles.DiscordGuildChannel self, DiscordString.ByReference returnValue);

	int Discord_GuildChannel_Type(DiscordHandles.DiscordGuildChannel self);

	boolean Discord_GuildChannel_IsLinkable(DiscordHandles.DiscordGuildChannel self);

	boolean Discord_GuildChannel_IsViewableAndWriteableByAllMembers(DiscordHandles.DiscordGuildChannel self);

	boolean Discord_GuildChannel_LinkedLobby(
			DiscordHandles.DiscordGuildChannel self,
			DiscordHandles.DiscordLinkedLobby returnValue
	);

	void Discord_LinkedLobby_Drop(DiscordHandles.DiscordLinkedLobby self);

	long Discord_LinkedLobby_LobbyId(DiscordHandles.DiscordLinkedLobby self);

	void Discord_Client_GetUserGuilds(
			DiscordHandles.DiscordClient self,
			DiscordCallbacks.GetUserGuildsCallback cb,
			DiscordCallbacks.FreeFn cbUserDataFree,
			Pointer cbUserData
	);

	void Discord_Client_GetGuildChannels(
			DiscordHandles.DiscordClient self,
			long guildId,
			DiscordCallbacks.GetGuildChannelsCallback cb,
			DiscordCallbacks.FreeFn cbUserDataFree,
			Pointer cbUserData
	);

	void Discord_Client_CreateOrJoinLobby(
			DiscordHandles.DiscordClient self,
			DiscordString.ByValue secret,
			DiscordCallbacks.CreateOrJoinLobbyCallback callback,
			DiscordCallbacks.FreeFn callbackUserDataFree,
			Pointer callbackUserData
	);

	void Discord_Client_LeaveLobby(
			DiscordHandles.DiscordClient self,
			long lobbyId,
			DiscordCallbacks.LeaveLobbyCallback callback,
			DiscordCallbacks.FreeFn callbackUserDataFree,
			Pointer callbackUserData
	);

	boolean Discord_Client_GetLobbyHandle(
			DiscordHandles.DiscordClient self,
			long lobbyId,
			DiscordHandles.DiscordLobbyHandle returnValue
	);

	void Discord_LobbyHandle_LobbyMemberIds(
			DiscordHandles.DiscordLobbyHandle self,
			DiscordHandles.DiscordUInt64Span returnValue
	);

	void Discord_Client_SetLobbyMemberAddedCallback(
			DiscordHandles.DiscordClient self,
			DiscordCallbacks.LobbyMemberAddedCallback cb,
			DiscordCallbacks.FreeFn cbUserDataFree,
			Pointer cbUserData
	);

	void Discord_Client_SetLobbyMemberRemovedCallback(
			DiscordHandles.DiscordClient self,
			DiscordCallbacks.LobbyMemberRemovedCallback cb,
			DiscordCallbacks.FreeFn cbUserDataFree,
			Pointer cbUserData
	);

	void Discord_AudioDevice_Drop(DiscordHandles.DiscordAudioDevice self);

	void Discord_AudioDevice_Id(DiscordHandles.DiscordAudioDevice self, DiscordString.ByReference returnValue);

	void Discord_AudioDevice_Name(DiscordHandles.DiscordAudioDevice self, DiscordString.ByReference returnValue);

	boolean Discord_AudioDevice_IsDefault(DiscordHandles.DiscordAudioDevice self);

	void Discord_Client_GetDefaultAudioDeviceId(DiscordString.ByReference returnValue);

	void Discord_Client_GetInputDevices(
			DiscordHandles.DiscordClient self,
			DiscordCallbacks.GetInputDevicesCallback cb,
			DiscordCallbacks.FreeFn cbUserDataFree,
			Pointer cbUserData
	);

	void Discord_Client_GetCurrentInputDevice(
			DiscordHandles.DiscordClient self,
			DiscordCallbacks.GetCurrentInputDeviceCallback cb,
			DiscordCallbacks.FreeFn cbUserDataFree,
			Pointer cbUserData
	);

	void Discord_Client_SetInputDevice(
			DiscordHandles.DiscordClient self,
			DiscordString.ByValue deviceId,
			DiscordCallbacks.SetInputDeviceCallback cb,
			DiscordCallbacks.FreeFn cbUserDataFree,
			Pointer cbUserData
	);

	void Discord_Client_SetNoAudioInputCallback(
			DiscordHandles.DiscordClient self,
			DiscordCallbacks.NoAudioInputCallback callback,
			DiscordCallbacks.FreeFn callbackUserDataFree,
			Pointer callbackUserData
	);

	void Discord_Client_LinkChannelToLobby(
			DiscordHandles.DiscordClient self,
			long lobbyId,
			long channelId,
			DiscordCallbacks.LinkOrUnlinkChannelCallback callback,
			DiscordCallbacks.FreeFn callbackUserDataFree,
			Pointer callbackUserData
	);

	void Discord_Client_SendLobbyMessage(
			DiscordHandles.DiscordClient self,
			long lobbyId,
			DiscordString.ByValue content,
			DiscordCallbacks.SendUserMessageCallback cb,
			DiscordCallbacks.FreeFn cbUserDataFree,
			Pointer cbUserData
	);

	// --- voice / calls ---

	void Discord_Call_Drop(DiscordHandles.DiscordCall self);

	void Discord_Call_Clone(DiscordHandles.DiscordCall self, DiscordHandles.DiscordCall other);

	long Discord_Call_GetChannelId(DiscordHandles.DiscordCall self);

	long Discord_Call_GetGuildId(DiscordHandles.DiscordCall self);

	void Discord_Call_GetParticipants(DiscordHandles.DiscordCall self, DiscordHandles.DiscordUInt64Span returnValue);

	boolean Discord_Call_GetSelfDeaf(DiscordHandles.DiscordCall self);

	boolean Discord_Call_GetSelfMute(DiscordHandles.DiscordCall self);

	int Discord_Call_GetStatus(DiscordHandles.DiscordCall self);

	boolean Discord_Call_GetVoiceStateHandle(
			DiscordHandles.DiscordCall self,
			long userId,
			DiscordHandles.DiscordVoiceStateHandle returnValue
	);

	void Discord_Call_SetSelfDeaf(DiscordHandles.DiscordCall self, boolean deaf);

	void Discord_Call_SetSelfMute(DiscordHandles.DiscordCall self, boolean mute);

	void Discord_Call_SetOnVoiceStateChangedCallback(
			DiscordHandles.DiscordCall self,
			DiscordCallbacks.CallOnVoiceStateChanged cb,
			DiscordCallbacks.FreeFn cbUserDataFree,
			Pointer cbUserData
	);

	void Discord_Call_SetParticipantChangedCallback(
			DiscordHandles.DiscordCall self,
			DiscordCallbacks.CallOnParticipantChanged cb,
			DiscordCallbacks.FreeFn cbUserDataFree,
			Pointer cbUserData
	);

	void Discord_Call_SetSpeakingStatusChangedCallback(
			DiscordHandles.DiscordCall self,
			DiscordCallbacks.CallOnSpeakingStatusChanged cb,
			DiscordCallbacks.FreeFn cbUserDataFree,
			Pointer cbUserData
	);

	void Discord_Call_SetStatusChangedCallback(
			DiscordHandles.DiscordCall self,
			DiscordCallbacks.CallOnStatusChanged cb,
			DiscordCallbacks.FreeFn cbUserDataFree,
			Pointer cbUserData
	);

	void Discord_VoiceStateHandle_Drop(DiscordHandles.DiscordVoiceStateHandle self);

	boolean Discord_VoiceStateHandle_SelfDeaf(DiscordHandles.DiscordVoiceStateHandle self);

	boolean Discord_VoiceStateHandle_SelfMute(DiscordHandles.DiscordVoiceStateHandle self);

	void Discord_ChannelHandle_Drop(DiscordHandles.DiscordChannelHandle self);

	long Discord_ChannelHandle_Id(DiscordHandles.DiscordChannelHandle self);

	void Discord_ChannelHandle_Name(DiscordHandles.DiscordChannelHandle self, DiscordString.ByReference returnValue);

	void Discord_ChannelHandle_Recipients(
			DiscordHandles.DiscordChannelHandle self,
			DiscordHandles.DiscordUInt64Span returnValue
	);

	int Discord_ChannelHandle_Type(DiscordHandles.DiscordChannelHandle self);

	long Discord_MessageHandle_ChannelId(DiscordHandles.DiscordMessageHandle self);

	boolean Discord_MessageHandle_Channel(
			DiscordHandles.DiscordMessageHandle self,
			DiscordHandles.DiscordChannelHandle returnValue
	);

	boolean Discord_Client_GetUser(
			DiscordHandles.DiscordClient self,
			long userId,
			DiscordHandles.DiscordUserHandle returnValue
	);

	boolean Discord_Client_GetChannelHandle(
			DiscordHandles.DiscordClient self,
			long channelId,
			DiscordHandles.DiscordChannelHandle returnValue
	);

	boolean Discord_Client_GetCall(
			DiscordHandles.DiscordClient self,
			long channelId,
			DiscordHandles.DiscordCall returnValue
	);

	void Discord_Client_GetCalls(DiscordHandles.DiscordClient self, DiscordHandles.DiscordCallSpan returnValue);

	boolean Discord_Client_StartCall(
			DiscordHandles.DiscordClient self,
			long channelId,
			DiscordHandles.DiscordCall returnValue
	);

	boolean Discord_Client_StartCallWithAudioCallbacks(
			DiscordHandles.DiscordClient self,
			long lobbyId,
			DiscordCallbacks.UserAudioReceivedCallback receivedCb,
			DiscordCallbacks.FreeFn receivedCbUserDataFree,
			Pointer receivedCbUserData,
			DiscordCallbacks.UserAudioCapturedCallback capturedCb,
			DiscordCallbacks.FreeFn capturedCbUserDataFree,
			Pointer capturedCbUserData,
			DiscordHandles.DiscordCall returnValue
	);

	void Discord_Client_EndCall(
			DiscordHandles.DiscordClient self,
			long channelId,
			DiscordCallbacks.EndCallCallback callback,
			DiscordCallbacks.FreeFn callbackUserDataFree,
			Pointer callbackUserData
	);

	void Discord_Client_EndCalls(
			DiscordHandles.DiscordClient self,
			DiscordCallbacks.EndCallsCallback callback,
			DiscordCallbacks.FreeFn callbackUserDataFree,
			Pointer callbackUserData
	);

	boolean Discord_Client_GetSelfDeafAll(DiscordHandles.DiscordClient self);

	boolean Discord_Client_GetSelfMuteAll(DiscordHandles.DiscordClient self);

	void Discord_Client_SetSelfDeafAll(DiscordHandles.DiscordClient self, boolean deaf);

	void Discord_Client_SetSelfMuteAll(DiscordHandles.DiscordClient self, boolean mute);

	void Discord_Client_SetVoiceParticipantChangedCallback(
			DiscordHandles.DiscordClient self,
			DiscordCallbacks.VoiceParticipantChangedCallback cb,
			DiscordCallbacks.FreeFn cbUserDataFree,
			Pointer cbUserData
	);
}
