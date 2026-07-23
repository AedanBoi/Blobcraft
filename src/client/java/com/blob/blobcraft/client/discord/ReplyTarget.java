package com.blob.blobcraft.client.discord;

/**
 * Where a popup reply should be sent: a DM recipient or a linked lobby.
 */
public record ReplyTarget(Kind kind, long id) {
	public enum Kind {
		DM,
		LOBBY
	}

	public static ReplyTarget dm(long userId) {
		return new ReplyTarget(Kind.DM, userId);
	}

	public static ReplyTarget lobby(long lobbyId) {
		return new ReplyTarget(Kind.LOBBY, lobbyId);
	}

	public boolean isValid() {
		return id != 0L;
	}
}
