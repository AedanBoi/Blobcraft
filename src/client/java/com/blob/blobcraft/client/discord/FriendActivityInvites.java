package com.blob.blobcraft.client.discord;

import com.blob.blobcraft.Blobcraft;
import com.blob.blobcraft.client.discord.jna.CDiscord;
import com.blob.blobcraft.client.discord.jna.DiscordHandles;
import com.blob.blobcraft.client.discord.ui.DiscordOverlayRenderer;
import com.blob.blobcraft.client.discord.ui.FriendInviteOverlay;
import com.blob.blobcraft.client.discord.ui.LobbyChatOverlay;
import com.blob.blobcraft.client.presence.PresenceBootstrap;
import com.blob.blobcraft.client.presence.ProvisionalLobbySession;
import net.minecraft.client.Minecraft;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Discord-native friend-to-friend lobby invites via {@code SendActivityInvite} /
 * {@code AcceptActivityInvite}. This is a separate, parallel path from the
 * Cloudflare-relayed invites used for nearby (presence-detected) strangers —
 * no relay or backend is involved here at all.
 * <p>
 * Flow: ensure we are in a provisional lobby, publish its join secret through rich
 * presence (Discord requires party + join secret before an activity invite works),
 * then send the invite. The receiver accepts and gets the join secret back, joining
 * the same lobby via {@code CreateOrJoinLobby}.
 * <p>
 * SDK limitation: activity invites require both users to be online — there is no
 * offline delivery, which is why the UI disables the button for offline friends.
 */
public final class FriendActivityInvites {
	private static final long SECRET_PUBLISH_TIMEOUT_MILLIS = 10_000L;
	private static final String INVITE_MESSAGE = "Come play BlobCraft with me!";

	private FriendActivityInvites() {
	}

	/** True when the friend's Discord status allows receiving an activity invite. */
	public static boolean isInvitableStatus(int status) {
		return status == CDiscord.STATUS_TYPE_ONLINE
				|| status == CDiscord.STATUS_TYPE_IDLE
				|| status == CDiscord.STATUS_TYPE_DND
				|| status == CDiscord.STATUS_TYPE_STREAMING;
	}

	/** Sends a lobby invite to a Discord friend, creating the lobby first if needed. */
	public static void inviteFriend(DiscordFriend friend) {
		DiscordSession session = DiscordBootstrap.getSession();
		if (friend == null || friend.userId() == 0L) {
			return;
		}
		if (session == null || !session.isReady()) {
			DiscordOverlayRenderer.showNotice("Cannot invite — Discord not ready");
			return;
		}
		if (!isInvitableStatus(friend.status())) {
			DiscordOverlayRenderer.showNotice(friend.label() + " is not online right now");
			return;
		}

		String existingSecret = ProvisionalLobbySession.currentSecret();
		if (!existingSecret.isBlank()) {
			sendOncePublished(session, friend, existingSecret);
			return;
		}

		String newSecret = PresenceBootstrap.newLobbySecret();
		session.createOrJoinLobby(newSecret, (ok, lobbyId) -> Minecraft.getInstance().execute(() -> {
			if (!ok || lobbyId == 0L) {
				DiscordOverlayRenderer.showNotice("Invite failed — could not create lobby");
				return;
			}
			ProvisionalLobbySession.enterExternalLobby(lobbyId, newSecret, true);
			sendOncePublished(session, friend, newSecret);
		}));
	}

	/**
	 * Discord embeds the sender's current activity in the invite, so the join secret
	 * must be live on Discord's side before SendActivityInvite fires.
	 */
	private static void sendOncePublished(DiscordSession session, DiscordFriend friend, String secret) {
		AtomicBoolean settled = new AtomicBoolean();
		session.richPresence().whenSecretPublished(secret, () -> {
			if (!settled.compareAndSet(false, true)) {
				return;
			}
			session.sendActivityInvite(friend.userId(), INVITE_MESSAGE, ok ->
					Minecraft.getInstance().execute(() -> DiscordOverlayRenderer.showNotice(ok
							? "Invited " + friend.label() + " to your lobby"
							: "Invite failed — Discord rejected the invite")));
		});
		CompletableFuture.delayedExecutor(SECRET_PUBLISH_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS, Minecraft.getInstance())
				.execute(() -> {
					if (settled.compareAndSet(false, true)) {
						DiscordOverlayRenderer.showNotice("Invite failed — could not publish lobby to Discord");
						Blobcraft.LOGGER.warn("Activity invite aborted: presence join secret not published in time");
					}
				});
	}

	/** Entry point from the SDK callback (invite already cloned/owned). */
	public static void onInviteReceived(
			DiscordSession session,
			DiscordHandles.DiscordActivityInvite ownedInvite,
			long senderId,
			String senderName
	) {
		Minecraft.getInstance().execute(() ->
				FriendInviteOverlay.offer(session, ownedInvite, senderId, senderName));
	}

	public static void accept(
			DiscordSession session,
			DiscordHandles.DiscordActivityInvite invite,
			String senderName
	) {
		if (session == null || !session.isReady()) {
			DiscordOverlayRenderer.showNotice("Cannot accept — Discord not ready");
			if (session != null) {
				session.discardActivityInvite(invite);
			}
			return;
		}
		if (ProvisionalLobbySession.isInLobby()) {
			DiscordOverlayRenderer.showNotice("Already in a lobby — leave it first");
			session.discardActivityInvite(invite);
			return;
		}
		session.acceptActivityInvite(invite, (ok, joinSecret) -> Minecraft.getInstance().execute(() -> {
			if (!ok || joinSecret.isBlank()) {
				DiscordOverlayRenderer.showNotice("Failed to accept the invite");
				return;
			}
			session.createOrJoinLobby(joinSecret, (joined, lobbyId) -> Minecraft.getInstance().execute(() -> {
				if (!joined || lobbyId == 0L) {
					DiscordOverlayRenderer.showNotice("Failed to join the lobby");
					return;
				}
				ProvisionalLobbySession.enterExternalLobby(lobbyId, joinSecret, true);
				DiscordOverlayRenderer.showNotice("Joined " + senderName + "'s lobby");
				LobbyChatOverlay.setHidden(false);
			}));
		}));
	}

	/** No decline API exists for activity invites — the invite is simply discarded. */
	public static void decline(DiscordSession session, DiscordHandles.DiscordActivityInvite invite) {
		if (session != null) {
			session.discardActivityInvite(invite);
		}
	}
}
