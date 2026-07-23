package com.blob.blobcraft.client.discord;

import com.blob.blobcraft.client.discord.jna.DiscordString;
import com.sun.jna.Memory;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Helpers for {@link DiscordString} ({@code { uint8_t* ptr; size_t size; }}).
 * Keeps backing {@link Memory} reachable so native code is not left with freed pointers.
 */
public final class DiscordStrings {
	/** Documented value of {@code Discord_Client_GetDefaultPresenceScopes()}. */
	public static final String DEFAULT_PRESENCE_SCOPES = "openid sdk.social_layer_presence";

	/**
	 * Documented value of {@code Discord_Client_GetDefaultCommunicationScopes()}.
	 * Required for DMs / lobbies / voice — Phase 3+.
	 */
	public static final String DEFAULT_COMMUNICATION_SCOPES = "openid sdk.social_layer";

	private static final List<Memory> PINNED = new ArrayList<>();

	private DiscordStrings() {
	}

	public static String toJava(DiscordString string) {
		if (string == null) {
			return "";
		}
		string.read();
		if (string.ptr == null || string.size <= 0) {
			return "";
		}
		int len = (int) Math.min(string.size, Integer.MAX_VALUE);
		byte[] bytes = string.ptr.getByteArray(0, len);
		return new String(bytes, StandardCharsets.UTF_8);
	}

	public static DiscordString.ByValue fromJava(String value) {
		byte[] bytes = value == null ? new byte[0] : value.getBytes(StandardCharsets.UTF_8);
		Memory memory = new Memory(Math.max(bytes.length, 1));
		if (bytes.length > 0) {
			memory.write(0, bytes, 0, bytes.length);
		}
		synchronized (PINNED) {
			PINNED.add(memory);
		}
		return new DiscordString.ByValue(memory, bytes.length);
	}

	public static DiscordString.ByReference fromJavaRef(String value) {
		DiscordString.ByValue owned = fromJava(value);
		DiscordString.ByReference ref = new DiscordString.ByReference();
		ref.ptr = owned.ptr;
		ref.size = owned.size;
		ref.write();
		return ref;
	}

	public static DiscordString.ByValue copy(DiscordString source) {
		return fromJava(toJava(source));
	}

	/** Zero an out-param struct before passing it to the SDK. */
	public static DiscordString.ByReference emptyOut() {
		DiscordString.ByReference out = new DiscordString.ByReference();
		out.ptr = null;
		out.size = 0;
		out.write();
		return out;
	}
}
