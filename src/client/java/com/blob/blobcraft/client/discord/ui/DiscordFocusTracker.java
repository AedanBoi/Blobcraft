package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.discord.ReplyTarget;

/**
 * Remembers which Discord chat surface the player last used (notification stack vs a pop-out panel)
 * so reply keybinds can reopen the right input.
 */
public final class DiscordFocusTracker {
	public enum Kind {
		NOTIFICATION,
		PANEL
	}

	private static volatile Kind kind = Kind.NOTIFICATION;
	private static volatile ReplyTarget panelTarget;

	private DiscordFocusTracker() {
	}

	public static void rememberNotification() {
		kind = Kind.NOTIFICATION;
		panelTarget = null;
	}

	public static void rememberNotification(ReplyTarget target) {
		kind = Kind.NOTIFICATION;
		panelTarget = target;
		if (target != null) {
			MessagePopupOverlay.focusConversation(target);
		}
	}

	public static void rememberPanel(ReplyTarget target) {
		if (target == null || !target.isValid()) {
			return;
		}
		kind = Kind.PANEL;
		panelTarget = target;
	}

	public static Kind kind() {
		return kind;
	}

	public static ReplyTarget panelTarget() {
		return panelTarget;
	}

	/**
	 * Resolves the best surface to open for a reply keybind.
	 * Remembers whether the user was last in the notification stack vs a pop-out panel;
	 * falls back across surfaces when the remembered one is gone.
	 */
	public static ResolvedFocus resolveForReply() {
		if (kind == Kind.NOTIFICATION && MessagePopupOverlay.isActive()) {
			ReplyTarget remembered = panelTarget;
			if (remembered != null) {
				MessagePopupOverlay.focusConversation(remembered);
			}
			return ResolvedFocus.notification(MessagePopupOverlay.replyTarget());
		}
		if (kind == Kind.PANEL && panelTarget != null && PopOutChatManager.isOpen(panelTarget)) {
			return ResolvedFocus.panel(panelTarget);
		}
		if (PopOutChatManager.hasPanels()) {
			ReplyTarget fallback = panelTarget != null && PopOutChatManager.isOpen(panelTarget)
					? panelTarget
					: PopOutChatManager.panelsSnapshot().getLast().target;
			return ResolvedFocus.panel(fallback);
		}
		if (MessagePopupOverlay.isActive()) {
			return ResolvedFocus.notification(MessagePopupOverlay.replyTarget());
		}
		return ResolvedFocus.none();
	}

	public record ResolvedFocus(Kind kind, ReplyTarget target) {
		public static ResolvedFocus none() {
			return new ResolvedFocus(null, null);
		}

		public static ResolvedFocus panel(ReplyTarget target) {
			return new ResolvedFocus(Kind.PANEL, target);
		}

		public static ResolvedFocus notification(ReplyTarget target) {
			return new ResolvedFocus(Kind.NOTIFICATION, target);
		}

		public boolean isPresent() {
			return kind != null;
		}
	}
}
