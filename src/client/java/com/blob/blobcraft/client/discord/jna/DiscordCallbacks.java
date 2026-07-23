package com.blob.blobcraft.client.discord.jna;

import com.sun.jna.Callback;
import com.sun.jna.Pointer;

/**
 * JNA callback interfaces for Phase 0/1 surfaces of {@code cdiscord.h}.
 * Keep instances strongly referenced while native code may invoke them.
 */
public final class DiscordCallbacks {
	private DiscordCallbacks() {
	}

	@FunctionalInterface
	public interface FreeFn extends Callback {
		void invoke(Pointer ptr);
	}

	@FunctionalInterface
	public interface AuthorizationCallback extends Callback {
		void invoke(
				DiscordHandles.DiscordClientResult result,
				DiscordString.ByValue code,
				DiscordString.ByValue redirectUri,
				Pointer userData
		);
	}

	@FunctionalInterface
	public interface TokenExchangeCallback extends Callback {
		void invoke(
				DiscordHandles.DiscordClientResult result,
				DiscordString.ByValue accessToken,
				DiscordString.ByValue refreshToken,
				int tokenType,
				int expiresIn,
				DiscordString.ByValue scopes,
				Pointer userData
		);
	}

	@FunctionalInterface
	public interface UpdateTokenCallback extends Callback {
		void invoke(DiscordHandles.DiscordClientResult result, Pointer userData);
	}

	@FunctionalInterface
	public interface StatusChangedCallback extends Callback {
		void invoke(int status, int error, int errorDetail, Pointer userData);
	}

	@FunctionalInterface
	public interface UpdateRichPresenceCallback extends Callback {
		void invoke(DiscordHandles.DiscordClientResult result, Pointer userData);
	}

	@FunctionalInterface
	public interface LogCallback extends Callback {
		void invoke(DiscordString.ByValue message, int severity, Pointer userData);
	}

	@FunctionalInterface
	public interface MessageCreatedCallback extends Callback {
		void invoke(long messageId, Pointer userData);
	}

	/** {@code Discord_Client_UpdateRelationshipCallback}: block/unblock/remove-friend results. */
	@FunctionalInterface
	public interface UpdateRelationshipCallback extends Callback {
		void invoke(DiscordHandles.DiscordClientResult result, Pointer userData);
	}

	/** {@code Discord_Client_SendActivityInviteCallback}. */
	@FunctionalInterface
	public interface SendActivityInviteCallback extends Callback {
		void invoke(DiscordHandles.DiscordClientResult result, Pointer userData);
	}

	/** {@code Discord_Client_AcceptActivityInviteCallback}: delivers the activity join secret. */
	@FunctionalInterface
	public interface AcceptActivityInviteCallback extends Callback {
		void invoke(DiscordHandles.DiscordClientResult result, DiscordString.ByValue joinSecret, Pointer userData);
	}

	/** {@code Discord_Client_ActivityInviteCallback}: fired when an activity invite arrives. */
	@FunctionalInterface
	public interface ActivityInviteCallback extends Callback {
		void invoke(DiscordHandles.DiscordActivityInvite invite, Pointer userData);
	}

	@FunctionalInterface
	public interface SendUserMessageCallback extends Callback {
		void invoke(DiscordHandles.DiscordClientResult result, long messageId, Pointer userData);
	}

	@FunctionalInterface
	public interface GetUserGuildsCallback extends Callback {
		void invoke(
				DiscordHandles.DiscordClientResult result,
				DiscordHandles.DiscordGuildMinimalSpan.ByValue guilds,
				Pointer userData
		);
	}

	@FunctionalInterface
	public interface GetGuildChannelsCallback extends Callback {
		void invoke(
				DiscordHandles.DiscordClientResult result,
				DiscordHandles.DiscordGuildChannelSpan.ByValue channels,
				Pointer userData
		);
	}

	@FunctionalInterface
	public interface UserMessagesWithLimitCallback extends Callback {
		void invoke(
				DiscordHandles.DiscordClientResult result,
				DiscordHandles.DiscordMessageHandleSpan.ByValue messages,
				Pointer userData
		);
	}

	@FunctionalInterface
	public interface GetLobbyMessagesCallback extends Callback {
		void invoke(
				DiscordHandles.DiscordClientResult result,
				DiscordHandles.DiscordMessageHandleSpan.ByValue messages,
				Pointer userData
		);
	}

	@FunctionalInterface
	public interface CreateOrJoinLobbyCallback extends Callback {
		void invoke(DiscordHandles.DiscordClientResult result, long lobbyId, Pointer userData);
	}

	@FunctionalInterface
	public interface LinkOrUnlinkChannelCallback extends Callback {
		void invoke(DiscordHandles.DiscordClientResult result, Pointer userData);
	}

	@FunctionalInterface
	public interface CallOnVoiceStateChanged extends Callback {
		void invoke(long userId, Pointer userData);
	}

	@FunctionalInterface
	public interface CallOnParticipantChanged extends Callback {
		void invoke(long userId, boolean added, Pointer userData);
	}

	@FunctionalInterface
	public interface CallOnSpeakingStatusChanged extends Callback {
		void invoke(long userId, boolean isPlayingSound, Pointer userData);
	}

	@FunctionalInterface
	public interface CallOnStatusChanged extends Callback {
		void invoke(int status, int error, int errorDetail, Pointer userData);
	}

	@FunctionalInterface
	public interface EndCallCallback extends Callback {
		void invoke(Pointer userData);
	}

	@FunctionalInterface
	public interface EndCallsCallback extends Callback {
		void invoke(Pointer userData);
	}

	@FunctionalInterface
	public interface VoiceParticipantChangedCallback extends Callback {
		void invoke(long lobbyId, long memberId, boolean added, Pointer userData);
	}

	/**
	 * Audio receive callback for lobby calls. {@code outShouldMute} is a native {@code bool*};
	 * leave it untouched for pass-through playback.
	 */
	@FunctionalInterface
	public interface UserAudioReceivedCallback extends Callback {
		void invoke(
				long userId,
				Pointer data,
				long samplesPerChannel,
				int sampleRate,
				long channels,
				Pointer outShouldMute,
				Pointer userData
		);
	}

	@FunctionalInterface
	public interface UserAudioCapturedCallback extends Callback {
		void invoke(
				Pointer data,
				long samplesPerChannel,
				int sampleRate,
				long channels,
				Pointer userData
		);
	}

	@FunctionalInterface
	public interface LeaveLobbyCallback extends Callback {
		void invoke(DiscordHandles.DiscordClientResult result, Pointer userData);
	}

	@FunctionalInterface
	public interface GetInputDevicesCallback extends Callback {
		void invoke(DiscordHandles.DiscordAudioDeviceSpan.ByValue devices, Pointer userData);
	}

	@FunctionalInterface
	public interface GetCurrentInputDeviceCallback extends Callback {
		void invoke(DiscordHandles.DiscordAudioDevice device, Pointer userData);
	}

	@FunctionalInterface
	public interface SetInputDeviceCallback extends Callback {
		void invoke(DiscordHandles.DiscordClientResult result, Pointer userData);
	}

	@FunctionalInterface
	public interface LobbyMemberAddedCallback extends Callback {
		void invoke(long lobbyId, long userId, Pointer userData);
	}

	@FunctionalInterface
	public interface LobbyMemberRemovedCallback extends Callback {
		void invoke(long lobbyId, long userId, Pointer userData);
	}

	@FunctionalInterface
	public interface NoAudioInputCallback extends Callback {
		void invoke(boolean inputDetected, Pointer userData);
	}
}
