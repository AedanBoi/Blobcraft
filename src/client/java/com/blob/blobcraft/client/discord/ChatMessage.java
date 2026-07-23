package com.blob.blobcraft.client.discord;

/**
 * A single Discord chat message for the in-game chat hub.
 */
public record ChatMessage(
		long id,
		long authorId,
		String authorName,
		String avatarUrl,
		String content,
		long timestampMillis,
		boolean self,
		SendState sendState,
		boolean mediaNotice
) {
	public enum SendState {
		/** Confirmed by Discord (history or live event). */
		SENT,
		/** Shown immediately after the player presses Enter, awaiting ack. */
		PENDING,
		/** Send failed. */
		FAILED
	}

	public ChatMessage(
			long id,
			long authorId,
			String authorName,
			String avatarUrl,
			String content,
			long timestampMillis,
			boolean self
	) {
		this(id, authorId, authorName, avatarUrl, content, timestampMillis, self, SendState.SENT, false);
	}

	public ChatMessage(
			long id,
			long authorId,
			String authorName,
			String avatarUrl,
			String content,
			long timestampMillis,
			boolean self,
			SendState sendState
	) {
		this(id, authorId, authorName, avatarUrl, content, timestampMillis, self, sendState, false);
	}

	public ChatMessage withId(long newId) {
		return new ChatMessage(
				newId, authorId, authorName, avatarUrl, content, timestampMillis, self, sendState, mediaNotice);
	}

	public ChatMessage withSendState(SendState state) {
		return new ChatMessage(
				id, authorId, authorName, avatarUrl, content, timestampMillis, self, state, mediaNotice);
	}
}
