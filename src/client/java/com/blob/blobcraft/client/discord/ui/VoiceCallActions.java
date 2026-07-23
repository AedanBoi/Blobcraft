package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.discord.DiscordBootstrap;
import com.blob.blobcraft.client.discord.DiscordSession;
import com.blob.blobcraft.client.discord.ReplyTarget;
import com.blob.blobcraft.client.discord.VoiceCallManager;
import net.minecraft.client.Minecraft;

/**
 * Shared UI helpers for starting/ending DM voice calls from pop-outs, notifications, and ChatHub.
 */
public final class VoiceCallActions {
	private VoiceCallActions() {
	}

	public static boolean isDmTarget(ReplyTarget target) {
		return target != null && target.isValid() && target.kind() == ReplyTarget.Kind.DM;
	}

	/** Whether call buttons should be rendered/clickable at all for this target. */
	public static boolean showCallButton(ReplyTarget target) {
		return DM_CALLS_SUPPORTED && isDmTarget(target);
	}

	/**
	 * Discord's Social SDK only permits voice calls inside game lobbies; calling a DM channel is
	 * rejected server-side (401) and tears down the whole SDK connection. Until friend calls are
	 * rebuilt on lobbies, DM calling stays disabled.
	 */
	public static final boolean DM_CALLS_SUPPORTED = false;

	public static boolean canCall(ReplyTarget target) {
		if (!DM_CALLS_SUPPORTED || !isDmTarget(target)) {
			return false;
		}
		DiscordSession session = DiscordBootstrap.getSession();
		if (session == null || !session.isReady()) {
			return false;
		}
		return session.voiceCalls().dmChannelForFriend(target.id()).isPresent();
	}

	public static boolean isCalling(ReplyTarget target) {
		if (!isDmTarget(target)) {
			return false;
		}
		DiscordSession session = DiscordBootstrap.getSession();
		return session != null && session.voiceCalls().isCallingFriend(target.id());
	}

	public static boolean isInCall(ReplyTarget target) {
		if (!isDmTarget(target)) {
			return false;
		}
		DiscordSession session = DiscordBootstrap.getSession();
		return session != null && session.voiceCalls().isInCallWithFriend(target.id());
	}

	/**
	 * Toggle call for a friend DM. When the channel ID is unknown, tries a history fetch first.
	 * Hang-up if already in that call.
	 */
	public static void toggleFriendCall(ReplyTarget target) {
		if (!isDmTarget(target)) {
			return;
		}
		DiscordSession session = DiscordBootstrap.getSession();
		if (session == null || !session.isReady()) {
			DiscordOverlayRenderer.showNotice("Discord is not ready");
			return;
		}
		VoiceCallManager voice = session.voiceCalls();
		long friendId = target.id();
		if (voice.isInCallWithFriend(friendId) || voice.isCallingFriend(friendId)) {
			var channel = voice.dmChannelForFriend(friendId);
			if (channel.isPresent()) {
				voice.endCall(channel.getAsLong());
			} else {
				voice.endActiveCall();
			}
			return;
		}
		if (!DM_CALLS_SUPPORTED) {
			DiscordOverlayRenderer.showNotice("Discord doesn't allow DM calls from games (yet)");
			return;
		}
		if (voice.dmChannelForFriend(friendId).isPresent()) {
			boolean ok = voice.startFriendCall(friendId);
			if (!ok) {
				DiscordOverlayRenderer.showNotice("Could not start call");
			}
			return;
		}
		DiscordOverlayRenderer.showNotice("Looking up DM channel…");
		session.fetchDmHistory(friendId, 1).whenComplete((list, err) ->
				Minecraft.getInstance().execute(() -> {
					if (voice.dmChannelForFriend(friendId).isEmpty()) {
						DiscordOverlayRenderer.showNotice("Send a message first");
						return;
					}
					boolean ok = voice.startFriendCall(friendId);
					if (!ok) {
						DiscordOverlayRenderer.showNotice("Could not start call");
					}
				}));
	}

	/** Glyph for the call control: hang-up, ringing, ready, or disabled. */
	public static String callGlyph(ReplyTarget target) {
		if (!isDmTarget(target)) {
			return "";
		}
		if (isInCall(target)) {
			return "☎";
		}
		if (isCalling(target)) {
			return "☏";
		}
		return canCall(target) ? "☎" : "☎";
	}

	public static int callColor(ReplyTarget target, boolean hover) {
		if (!isDmTarget(target)) {
			return 0xFF666666;
		}
		if (isInCall(target)) {
			return hover ? 0xFFFF8888 : 0xFFFF5555;
		}
		if (isCalling(target)) {
			boolean flash = (System.currentTimeMillis() / 350L) % 2 == 0;
			return flash ? 0xFFFFFFFF : 0xFFAAAAAA;
		}
		if (!canCall(target)) {
			return 0xFF666666;
		}
		return hover ? 0xFFFFEE88 : 0xFFFFFFFF;
	}
}
