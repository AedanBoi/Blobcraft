package com.blob.blobcraft.client.config;

import com.blob.blobcraft.Blobcraft;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Phase 2 config/toggle infrastructure. Persisted at {@code <gameDir>/config/blobcraft.json}.
 */
public final class BlobcraftConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static BlobcraftConfig INSTANCE = new BlobcraftConfig();

	/**
	 * Rich Presence is always on; these only control the level of detail.
	 * Singleplayer: show "Playing in Survival Mode" etc. instead of the generic line.
	 */
	public boolean presenceShowGameMode = true;

	/** Multiplayer: show the server address (as typed, never the resolved IP). */
	public boolean presenceShowServerAddress = true;

	/** Show the small corner HUD indicator while the Discord access cache is refreshing. */
	public boolean refreshIndicatorEnabled = true;

	/**
	 * Ordinary message-popup width in GUI pixels (clamped to practical min/max at use sites).
	 * Default matches the historical fixed width of 160.
	 */
	public int messagePopupWidth = 160;

	/**
	 * Uniform scale factor for the message popup. Text, avatars, and the box itself
	 * all render proportionally larger or smaller (clamped 0.5–2.5 at use sites).
	 */
	public float messagePopupScale = 1f;

	/**
	 * Normalized horizontal position of the message popup within the available area
	 * (screen width minus popup width). {@code 0} = left edge, {@code 1} = right edge.
	 */
	public float messagePopupX = 0.5f;

	/**
	 * Normalized vertical position of the message popup within the available area
	 * (screen height minus popup height). {@code 0} = top edge, {@code 1} = bottom edge.
	 */
	public float messagePopupY = 0.08f;

	/** Popup fill color as RRGGBB hex (no alpha). */
	public String messagePopupColor = "22AADD";

	/** Popup fill opacity from 0 (transparent) to 1 (opaque). */
	public float messagePopupOpacity = 0.4f;

	/** Whether slide-in animation is enabled for the message popup. */
	public boolean messagePopupAnimationEnabled = true;

	/** {@code linear} or {@code smooth} (ease-out). */
	public String messagePopupAnimationStyle = "smooth";

	/** Seconds for the slide-in animation (clamped 0.1–10). */
	public float messagePopupSlideInSeconds = 1.0f;

	/** Entry edge for slide-in: {@code left}, {@code right}, {@code top}, or {@code bottom}. */
	public String messagePopupEntryEdge = "right";

	/** Position along the entry edge from 0 to 1. */
	public float messagePopupEntryFraction = 0.5f;

	/**
	 * How appended messages appear inside an active popup group:
	 * {@code fade}, {@code appear}, or {@code slide_bottom}.
	 */
	public String messagePopupMessageAppearance = "fade";

	/**
	 * Maximum number of newest messages shown in an active popup group (1–10).
	 * Older messages collapse into a “+ N more…” summary row.
	 */
	public int messagePopupVisibleMessageLimit = 3;

	/**
	 * How the full popup leaves after its timer reaches zero:
	 * {@code disappear}, {@code fade}, or {@code slide}.
	 */
	public String messagePopupDismissalStyle = "disappear";

	/** When true, opening a reply UI pauses the game (same as Escape / pause menu). */
	public boolean messagePopupPauseOnResponse = false;

	/**
	 * When true, opening the Discord chat hub via its keybind pauses the game.
	 * Opening from the pause menu always keeps the game paused regardless of this toggle.
	 */
	public boolean chatHubPauseGame = false;

	/**
	 * Seconds the popup stays visible after the player has replied at least once
	 * (clamped 1–120). Normal incoming messages still use the fixed 6-second window.
	 */
	public float messagePopupShowTimeAfterResponseSeconds = 15f;

	/**
	 * When true, a free mouse cursor in any menu (pause, inventory, …) interacts directly
	 * with pop-out chat panels (drag, resize, close). When false, panels are display-only
	 * in menus and require the unlock-mouse keybind to interact.
	 */
	public boolean popOutDirectMouseInteraction = false;

	/** Normalized horizontal position of the voice overlay (0 = left, 1 = right). */
	public float voiceOverlayX = 0.02f;

	/** Normalized vertical position of the voice overlay (0 = top, 1 = bottom). */
	public float voiceOverlayY = 0.2f;

	/** Uniform scale for voice overlay avatars/text (clamped 0.5–2.5). */
	public float voiceOverlayScale = 1f;

	/**
	 * Maximum logical height of the voice overlay in GUI pixels before overflow
	 * collapses into a “+ N more” row (clamped 48–400).
	 */
	public int voiceOverlayMaxHeight = 140;

	/** Text/avatar row alignment: {@code left}, {@code center}, or {@code right}. */
	public String voiceOverlayAlign = "left";

	/**
	 * When true, the pause screen lets the player drag/resize/scale the voice overlay
	 * with auto-save. When false the live overlay is click-through.
	 */
	public boolean voiceOverlayPauseEditing = false;

	/**
	 * Cloudflare presence Worker base URL (e.g. {@code wss://blobcraft-presence.example.workers.dev}).
	 * Empty disables presence / invite signaling.
	 */
	public String presenceWsUrl = "";

	/** Master toggle for Minecraft-server presence rooms. */
	public boolean presenceEnabled = true;

	/**
	 * GitHub raw URL (or any HTTPS URL) for the presence compatibility manifest JSON.
	 * Example: {@code https://raw.githubusercontent.com/OWNER/REPO/main/presence-manifest.json}
	 * Empty skips the remote check (feature stays enabled subject to {@link #presenceEnabled}).
	 */
	public String presenceManifestUrl = "";

	/** Normalized horizontal position of lobby chat (0 = left, 1 = right). */
	public float lobbyChatX = 0.5f;

	/** Normalized vertical position of lobby chat (0 = top, 1 = bottom). */
	public float lobbyChatY = 0.78f;

	/** Uniform scale for lobby chat overlay. */
	public float lobbyChatScale = 1f;

	/** Logical width of lobby chat before scale. */
	public int lobbyChatWidth = 220;

	/** Logical height of lobby chat before scale. */
	public int lobbyChatHeight = 120;

	/** Opacity while the lobby chat text field is open. */
	public float lobbyChatOpenOpacity = 0.72f;

	/** Opacity while lobby chat is visible but not typing. */
	public float lobbyChatClosedOpacity = 0.42f;

	/** Last selected Discord input device id (empty = default). */
	public String preferredInputDeviceId = "";

	/**
	 * How the player chose to authenticate with Discord:
	 * {@code unset} (never decided — first-launch popup shows), {@code linked}
	 * (full Discord account via OAuth), or {@code provisional} (guest account
	 * keyed to the Minecraft UUID, no Discord login).
	 */
	public String discordAccountMode = "unset";

	private BlobcraftConfig() {
	}

	public static BlobcraftConfig get() {
		return INSTANCE;
	}

	public static Path path() {
		return FabricLoader.getInstance().getConfigDir().resolve("blobcraft.json");
	}

	public static void load() {
		Path file = path();
		if (!Files.isRegularFile(file)) {
			save();
			return;
		}
		try (Reader reader = Files.newBufferedReader(file)) {
			BlobcraftConfig loaded = GSON.fromJson(reader, BlobcraftConfig.class);
			if (loaded != null) {
				if (loaded.messagePopupWidth <= 0) {
					loaded.messagePopupWidth = 160;
				} else {
					loaded.messagePopupWidth = Math.clamp(loaded.messagePopupWidth, 120, 480);
				}
				if (Float.isNaN(loaded.messagePopupScale) || loaded.messagePopupScale <= 0f) {
					loaded.messagePopupScale = 1f;
				} else {
					loaded.messagePopupScale = Math.clamp(loaded.messagePopupScale, 0.5f, 2.5f);
				}
				if (Float.isNaN(loaded.voiceOverlayX)) {
					loaded.voiceOverlayX = 0.02f;
				} else {
					loaded.voiceOverlayX = Math.clamp(loaded.voiceOverlayX, 0f, 1f);
				}
				if (Float.isNaN(loaded.voiceOverlayY)) {
					loaded.voiceOverlayY = 0.2f;
				} else {
					loaded.voiceOverlayY = Math.clamp(loaded.voiceOverlayY, 0f, 1f);
				}
				if (Float.isNaN(loaded.voiceOverlayScale) || loaded.voiceOverlayScale <= 0f) {
					loaded.voiceOverlayScale = 1f;
				} else {
					loaded.voiceOverlayScale = Math.clamp(loaded.voiceOverlayScale, 0.5f, 2.5f);
				}
				if (loaded.voiceOverlayMaxHeight <= 0) {
					loaded.voiceOverlayMaxHeight = 140;
				} else {
					loaded.voiceOverlayMaxHeight = Math.clamp(loaded.voiceOverlayMaxHeight, 48, 400);
				}
				if (loaded.voiceOverlayAlign == null
						|| (!loaded.voiceOverlayAlign.equals("left")
						&& !loaded.voiceOverlayAlign.equals("center")
						&& !loaded.voiceOverlayAlign.equals("right"))) {
					loaded.voiceOverlayAlign = "left";
				}
				if (loaded.presenceWsUrl == null) {
					loaded.presenceWsUrl = "";
				}
				if (loaded.presenceManifestUrl == null) {
					loaded.presenceManifestUrl = "";
				}
				if (Float.isNaN(loaded.lobbyChatX)) {
					loaded.lobbyChatX = 0.5f;
				} else {
					loaded.lobbyChatX = Math.clamp(loaded.lobbyChatX, 0f, 1f);
				}
				if (Float.isNaN(loaded.lobbyChatY)) {
					loaded.lobbyChatY = 0.78f;
				} else {
					loaded.lobbyChatY = Math.clamp(loaded.lobbyChatY, 0f, 1f);
				}
				if (Float.isNaN(loaded.lobbyChatScale) || loaded.lobbyChatScale <= 0f) {
					loaded.lobbyChatScale = 1f;
				} else {
					loaded.lobbyChatScale = Math.clamp(loaded.lobbyChatScale, 0.5f, 2.5f);
				}
				if (loaded.lobbyChatWidth <= 0) {
					loaded.lobbyChatWidth = 220;
				} else {
					loaded.lobbyChatWidth = Math.clamp(loaded.lobbyChatWidth, 140, 480);
				}
				if (loaded.lobbyChatHeight <= 0) {
					loaded.lobbyChatHeight = 120;
				} else {
					loaded.lobbyChatHeight = Math.clamp(loaded.lobbyChatHeight, 70, 320);
				}
				if (Float.isNaN(loaded.lobbyChatOpenOpacity)) {
					loaded.lobbyChatOpenOpacity = 0.72f;
				} else {
					loaded.lobbyChatOpenOpacity = Math.clamp(loaded.lobbyChatOpenOpacity, 0.05f, 1f);
				}
				if (Float.isNaN(loaded.lobbyChatClosedOpacity)) {
					loaded.lobbyChatClosedOpacity = 0.42f;
				} else {
					loaded.lobbyChatClosedOpacity = Math.clamp(loaded.lobbyChatClosedOpacity, 0.05f, 1f);
				}
				if (loaded.preferredInputDeviceId == null) {
					loaded.preferredInputDeviceId = "";
				}
				if (loaded.discordAccountMode == null
						|| (!loaded.discordAccountMode.equals("unset")
						&& !loaded.discordAccountMode.equals("linked")
						&& !loaded.discordAccountMode.equals("provisional"))) {
					loaded.discordAccountMode = "unset";
				}
				INSTANCE = loaded;
				// Rewrite so newly added keys (e.g. presence*) appear in an older config file.
				save();
			}
		} catch (IOException e) {
			Blobcraft.LOGGER.warn("Failed to load blobcraft.json — using defaults", e);
		}
	}

	public static void save() {
		Path file = path();
		try {
			Files.createDirectories(file.getParent());
			try (Writer writer = Files.newBufferedWriter(file)) {
				GSON.toJson(INSTANCE, writer);
			}
		} catch (IOException e) {
			Blobcraft.LOGGER.warn("Failed to save blobcraft.json", e);
		}
	}
}
