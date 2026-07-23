package com.blob.blobcraft.client.discord.jna;

import com.sun.jna.Pointer;
import com.sun.jna.Structure;

/**
 * Opaque handle structs from {@code cdiscord.h}.
 */
public final class DiscordHandles {
	private DiscordHandles() {
	}

	@Structure.FieldOrder({"opaque"})
	public static class DiscordClient extends Structure implements Structure.ByReference {
		public Pointer opaque;

		public DiscordClient() {
			super();
		}
	}

	@Structure.FieldOrder({"opaque"})
	public static class DiscordClientResult extends Structure implements Structure.ByReference {
		public Pointer opaque;

		public DiscordClientResult() {
			super();
		}
	}

	@Structure.FieldOrder({"opaque"})
	public static class DiscordAuthorizationArgs extends Structure implements Structure.ByReference {
		public Pointer opaque;

		public DiscordAuthorizationArgs() {
			super();
		}
	}

	@Structure.FieldOrder({"opaque"})
	public static class DiscordAuthorizationCodeChallenge extends Structure implements Structure.ByReference {
		public Pointer opaque;

		public DiscordAuthorizationCodeChallenge() {
			super();
		}
	}

	@Structure.FieldOrder({"opaque"})
	public static class DiscordAuthorizationCodeVerifier extends Structure implements Structure.ByReference {
		public Pointer opaque;

		public DiscordAuthorizationCodeVerifier() {
			super();
		}
	}

	@Structure.FieldOrder({"opaque"})
	public static class DiscordActivity extends Structure implements Structure.ByReference {
		public Pointer opaque;

		public DiscordActivity() {
			super();
		}
	}

	@Structure.FieldOrder({"opaque"})
	public static class DiscordActivityParty extends Structure implements Structure.ByReference {
		public Pointer opaque;

		public DiscordActivityParty() {
			super();
		}
	}

	@Structure.FieldOrder({"opaque"})
	public static class DiscordActivitySecrets extends Structure implements Structure.ByReference {
		public Pointer opaque;

		public DiscordActivitySecrets() {
			super();
		}
	}

	@Structure.FieldOrder({"opaque"})
	public static class DiscordActivityInvite extends Structure implements Structure.ByReference {
		public Pointer opaque;

		public DiscordActivityInvite() {
			super();
		}

		public DiscordActivityInvite(Pointer pointer) {
			super(pointer);
			read();
		}
	}

	@Structure.FieldOrder({"opaque"})
	public static class DiscordUserHandle extends Structure implements Structure.ByReference {
		public Pointer opaque;

		public DiscordUserHandle() {
			super();
		}

		public DiscordUserHandle(Pointer pointer) {
			super(pointer);
			read();
		}
	}

	@Structure.FieldOrder({"opaque"})
	public static class DiscordRelationshipHandle extends Structure implements Structure.ByReference {
		public Pointer opaque;

		public DiscordRelationshipHandle() {
			super();
		}

		public DiscordRelationshipHandle(Pointer pointer) {
			super(pointer);
			read();
		}
	}

	@Structure.FieldOrder({"opaque"})
	public static class DiscordMessageHandle extends Structure implements Structure.ByReference {
		public Pointer opaque;

		public DiscordMessageHandle() {
			super();
		}

		public DiscordMessageHandle(Pointer pointer) {
			super(pointer);
			read();
		}
	}

	@Structure.FieldOrder({"opaque"})
	public static class DiscordAdditionalContent extends Structure implements Structure.ByReference {
		public Pointer opaque;

		public DiscordAdditionalContent() {
			super();
		}
	}

	@Structure.FieldOrder({"opaque"})
	public static class DiscordLobbyHandle extends Structure implements Structure.ByReference {
		public Pointer opaque;

		public DiscordLobbyHandle() {
			super();
		}
	}

	@Structure.FieldOrder({"opaque"})
	public static class DiscordGuildMinimal extends Structure implements Structure.ByReference {
		public Pointer opaque;

		public DiscordGuildMinimal() {
			super();
		}

		public DiscordGuildMinimal(Pointer pointer) {
			super(pointer);
			read();
		}
	}

	@Structure.FieldOrder({"opaque"})
	public static class DiscordGuildChannel extends Structure implements Structure.ByReference {
		public Pointer opaque;

		public DiscordGuildChannel() {
			super();
		}

		public DiscordGuildChannel(Pointer pointer) {
			super(pointer);
			read();
		}
	}

	@Structure.FieldOrder({"opaque"})
	public static class DiscordLinkedLobby extends Structure implements Structure.ByReference {
		public Pointer opaque;

		public DiscordLinkedLobby() {
			super();
		}
	}

	@Structure.FieldOrder({"ptr", "size"})
	public static class DiscordRelationshipHandleSpan extends Structure implements Structure.ByReference {
		public Pointer ptr;
		public long size;

		public DiscordRelationshipHandleSpan() {
			super();
		}
	}

	@Structure.FieldOrder({"ptr", "size"})
	public static class DiscordGuildMinimalSpan extends Structure {
		public Pointer ptr;
		public long size;

		public DiscordGuildMinimalSpan() {
			super();
		}

		public static class ByValue extends DiscordGuildMinimalSpan implements Structure.ByValue {
		}
	}

	@Structure.FieldOrder({"ptr", "size"})
	public static class DiscordGuildChannelSpan extends Structure {
		public Pointer ptr;
		public long size;

		public DiscordGuildChannelSpan() {
			super();
		}

		public static class ByValue extends DiscordGuildChannelSpan implements Structure.ByValue {
		}
	}

	@Structure.FieldOrder({"ptr", "size"})
	public static class DiscordMessageHandleSpan extends Structure {
		public Pointer ptr;
		public long size;

		public DiscordMessageHandleSpan() {
			super();
		}

		public static class ByValue extends DiscordMessageHandleSpan implements Structure.ByValue {
		}
	}

	/** {@code Discord_Call} is three pointers ({@code void* opaque[3]}), unlike one-pointer handles. */
	@Structure.FieldOrder({"opaque0", "opaque1", "opaque2"})
	public static class DiscordCall extends Structure implements Structure.ByReference {
		public Pointer opaque0;
		public Pointer opaque1;
		public Pointer opaque2;

		public DiscordCall() {
			super();
		}

		public DiscordCall(Pointer pointer) {
			super(pointer);
			read();
		}
	}

	@Structure.FieldOrder({"ptr", "size"})
	public static class DiscordCallSpan extends Structure implements Structure.ByReference {
		public Pointer ptr;
		public long size;

		public DiscordCallSpan() {
			super();
		}
	}

	@Structure.FieldOrder({"ptr", "size"})
	public static class DiscordUInt64Span extends Structure implements Structure.ByReference {
		public Pointer ptr;
		public long size;

		public DiscordUInt64Span() {
			super();
		}
	}

	@Structure.FieldOrder({"opaque"})
	public static class DiscordVoiceStateHandle extends Structure implements Structure.ByReference {
		public Pointer opaque;

		public DiscordVoiceStateHandle() {
			super();
		}
	}

	@Structure.FieldOrder({"opaque"})
	public static class DiscordChannelHandle extends Structure implements Structure.ByReference {
		public Pointer opaque;

		public DiscordChannelHandle() {
			super();
		}
	}

	@Structure.FieldOrder({"opaque"})
	public static class DiscordAudioDevice extends Structure implements Structure.ByReference {
		public Pointer opaque;

		public DiscordAudioDevice() {
			super();
		}

		public DiscordAudioDevice(Pointer pointer) {
			super(pointer);
			read();
		}
	}

	@Structure.FieldOrder({"ptr", "size"})
	public static class DiscordAudioDeviceSpan extends Structure {
		public Pointer ptr;
		public long size;

		public DiscordAudioDeviceSpan() {
			super();
		}

		public static class ByValue extends DiscordAudioDeviceSpan implements Structure.ByValue {
		}
	}

	@Structure.FieldOrder({"opaque"})
	public static class DiscordLobbyMemberHandle extends Structure implements Structure.ByReference {
		public Pointer opaque;

		public DiscordLobbyMemberHandle() {
			super();
		}

		public DiscordLobbyMemberHandle(Pointer pointer) {
			super(pointer);
			read();
		}
	}

	@Structure.FieldOrder({"ptr", "size"})
	public static class DiscordLobbyMemberHandleSpan extends Structure implements Structure.ByReference {
		public Pointer ptr;
		public long size;

		public DiscordLobbyMemberHandleSpan() {
			super();
		}
	}
}
