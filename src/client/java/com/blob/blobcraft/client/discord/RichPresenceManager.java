package com.blob.blobcraft.client.discord;

import com.blob.blobcraft.Blobcraft;
import com.blob.blobcraft.client.config.BlobcraftConfig;
import com.blob.blobcraft.client.discord.jna.CDiscord;
import com.blob.blobcraft.client.discord.jna.DiscordCallbacks;
import com.blob.blobcraft.client.discord.jna.DiscordHandles;
import com.blob.blobcraft.client.discord.jna.DiscordString;
import com.blob.blobcraft.client.presence.ProvisionalLobbySession;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.world.level.GameType;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Live Discord Rich Presence: reflects where the player actually is (main menus,
 * singleplayer game mode, or multiplayer server address) and keeps Discord in sync.
 * <p>
 * Presence is always on; the config toggles only control how much detail is shown
 * ({@link BlobcraftConfig#presenceShowGameMode}, {@link BlobcraftConfig#presenceShowServerAddress}).
 * Never says "Playing Minecraft". World names are deliberately not shown.
 * <p>
 * While the player is in a provisional lobby the activity also carries a party and the
 * lobby join secret — Discord requires both before {@code SendActivityInvite} can work.
 * <p>
 * Failed updates are retried with exponential backoff; only the latest desired state
 * is kept (intermediate states are superseded, not queued).
 */
public final class RichPresenceManager {
	private static final long CHECK_INTERVAL_MILLIS = 1_000L;
	private static final long BASE_RETRY_MILLIS = 5_000L;
	private static final long MAX_RETRY_MILLIS = 60_000L;
	private static final int PARTY_MAX_SIZE = 16;
	private static final String GENERIC_LINE = "Playing BlobCraft";

	private final CDiscord lib;
	private final DiscordHandles.DiscordClient client;
	/** Strong refs so JNA callbacks are not GC'd while native code still holds them. */
	private final List<Object> pins = new ArrayList<>();

	/** Last state Discord confirmed; null forces a resend. */
	private Desired lastSent;
	private boolean sendInFlight;
	private long nextCheckAtMillis;
	private long retryAtMillis;
	private int retryCount;
	/** Callbacks waiting for a specific join secret to be live on Discord's side. */
	private final List<SecretWaiter> secretWaiters = new ArrayList<>();

	private record Desired(String details, String joinSecret, String partyId, int partySize) {
	}

	private record SecretWaiter(String secret, Runnable action) {
	}

	RichPresenceManager(CDiscord lib, DiscordHandles.DiscordClient client) {
		this.lib = lib;
		this.client = client;
	}

	/** Called when the Discord client (re)connects: force a fresh presence push. */
	void onReady() {
		lastSent = null;
		sendInFlight = false;
		retryAtMillis = 0L;
		retryCount = 0;
		nextCheckAtMillis = 0L;
	}

	/** Re-evaluate on the next tick instead of waiting out the check interval. */
	public void pokeNow() {
		nextCheckAtMillis = 0L;
	}

	/**
	 * Runs {@code action} (on the render thread, via the presence callback) once a presence
	 * update carrying {@code secret} succeeds. Runs immediately if it is already live.
	 * The caller is responsible for its own timeout.
	 */
	public void whenSecretPublished(String secret, Runnable action) {
		if (secret == null || secret.isBlank() || action == null) {
			return;
		}
		if (lastSent != null && secret.equals(lastSent.joinSecret())) {
			action.run();
			return;
		}
		secretWaiters.add(new SecretWaiter(secret, action));
		pokeNow();
	}

	/** Ticked from the render thread while the Discord client is ready. */
	void tick() {
		long now = System.currentTimeMillis();
		if (sendInFlight || now < nextCheckAtMillis) {
			return;
		}
		nextCheckAtMillis = now + CHECK_INTERVAL_MILLIS;

		Desired desired = computeDesired();
		if (desired.equals(lastSent)) {
			return;
		}
		// After a failure, respect the backoff window before resending.
		if (retryAtMillis != 0L && now < retryAtMillis) {
			return;
		}
		send(desired);
	}

	private Desired computeDesired() {
		String details = computeDetailsLine();
		String secret = ProvisionalLobbySession.currentSecret();
		if (secret.isBlank()) {
			return new Desired(details, "", "", 0);
		}
		long lobbyId = ProvisionalLobbySession.lobbyId();
		int size = Math.max(1, ProvisionalLobbySession.membersSnapshot().size());
		return new Desired(details, secret, "blob-lobby-" + lobbyId, Math.min(size, PARTY_MAX_SIZE));
	}

	private void send(Desired desired) {
		sendInFlight = true;

		DiscordHandles.DiscordActivity activity = new DiscordHandles.DiscordActivity();
		lib.Discord_Activity_Init(activity);
		lib.Discord_Activity_SetType(activity, CDiscord.ACTIVITY_TYPE_PLAYING);
		lib.Discord_Activity_SetDetails(activity, DiscordStrings.fromJavaRef(desired.details()));
		if (!GENERIC_LINE.equals(desired.details())) {
			lib.Discord_Activity_SetState(activity, DiscordStrings.fromJavaRef("BlobCraft"));
		}
		if (!desired.joinSecret().isBlank()) {
			// Party + join secret make the activity joinable/invitable (SetParty/SetSecrets copy).
			DiscordHandles.DiscordActivityParty party = new DiscordHandles.DiscordActivityParty();
			lib.Discord_ActivityParty_Init(party);
			lib.Discord_ActivityParty_SetId(party, DiscordStrings.fromJava(desired.partyId()));
			lib.Discord_ActivityParty_SetCurrentSize(party, desired.partySize());
			lib.Discord_ActivityParty_SetMaxSize(party, PARTY_MAX_SIZE);
			lib.Discord_ActivityParty_SetPrivacy(party, CDiscord.ACTIVITY_PARTY_PRIVACY_PRIVATE);
			lib.Discord_Activity_SetParty(activity, party);
			lib.Discord_ActivityParty_Drop(party);

			DiscordHandles.DiscordActivitySecrets secrets = new DiscordHandles.DiscordActivitySecrets();
			lib.Discord_ActivitySecrets_Init(secrets);
			lib.Discord_ActivitySecrets_SetJoin(secrets, DiscordStrings.fromJava(desired.joinSecret()));
			lib.Discord_Activity_SetSecrets(activity, secrets);
			lib.Discord_ActivitySecrets_Drop(secrets);
		}

		DiscordCallbacks.UpdateRichPresenceCallback cb = (result, userData) -> {
			sendInFlight = false;
			if (lib.Discord_ClientResult_Successful(result)) {
				lastSent = desired;
				retryAtMillis = 0L;
				retryCount = 0;
				Blobcraft.LOGGER.info("Rich Presence updated: {}{}", desired.details(),
						desired.joinSecret().isBlank() ? "" : " (lobby joinable)");
				notifySecretWaiters(desired.joinSecret());
				return;
			}
			// Unknown Discord-side state after a failure: force a resend after backoff.
			lastSent = null;
			retryCount++;
			long delay = Math.min(MAX_RETRY_MILLIS, BASE_RETRY_MILLIS * (1L << Math.min(retryCount - 1, 4)));
			retryAtMillis = System.currentTimeMillis() + delay;
			Blobcraft.LOGGER.warn("Rich Presence update failed ({}) — retrying in {} ms", resultError(result), delay);
		};
		pins.add(cb);
		lib.Discord_Client_UpdateRichPresence(client, activity, cb, null, null);
	}

	private void notifySecretWaiters(String liveSecret) {
		if (liveSecret.isBlank() || secretWaiters.isEmpty()) {
			return;
		}
		Iterator<SecretWaiter> it = secretWaiters.iterator();
		while (it.hasNext()) {
			SecretWaiter waiter = it.next();
			if (waiter.secret().equals(liveSecret)) {
				it.remove();
				waiter.action().run();
			}
		}
	}

	private String resultError(DiscordHandles.DiscordClientResult result) {
		DiscordString.ByReference out = DiscordStrings.emptyOut();
		lib.Discord_ClientResult_Error(result, out);
		return DiscordStrings.toJava(out);
	}

	/**
	 * The presence line for the player's current situation. Public so the
	 * Rich Presence config screen can show a live preview.
	 */
	public static String computeDetailsLine() {
		Minecraft minecraft = Minecraft.getInstance();
		BlobcraftConfig config = BlobcraftConfig.get();
		if (minecraft == null || minecraft.level == null) {
			return "In the main menus";
		}
		if (minecraft.hasSingleplayerServer()) {
			if (config.presenceShowGameMode && minecraft.gameMode != null) {
				return "Playing in " + gameModeName(minecraft.gameMode.getPlayerMode()) + " Mode";
			}
			return GENERIC_LINE;
		}
		if (config.presenceShowServerAddress) {
			ServerData server = minecraft.getCurrentServer();
			if (server != null && server.ip != null && !server.ip.isBlank()) {
				// The address exactly as the player typed it — never the resolved IP.
				return "Playing on " + server.ip.trim();
			}
		}
		return GENERIC_LINE;
	}

	private static String gameModeName(GameType type) {
		if (type == GameType.CREATIVE) {
			return "Creative";
		}
		if (type == GameType.ADVENTURE) {
			return "Adventure";
		}
		if (type == GameType.SPECTATOR) {
			return "Spectator";
		}
		return "Survival";
	}
}
