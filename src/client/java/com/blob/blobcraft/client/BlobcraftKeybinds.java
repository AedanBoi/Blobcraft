package com.blob.blobcraft.client;

import com.blob.blobcraft.client.discord.DiscordBootstrap;
import com.blob.blobcraft.client.discord.ReplyTarget;
import com.blob.blobcraft.client.discord.ui.ChatHubScreen;
import com.blob.blobcraft.client.discord.ui.DiscordFocusTracker;
import com.blob.blobcraft.client.discord.ui.DiscordOverlayRenderer;
import com.blob.blobcraft.client.discord.ui.LobbyChatInputScreen;
import com.blob.blobcraft.client.discord.ui.LobbyChatOverlay;
import com.blob.blobcraft.client.discord.ui.LobbyListScreen;
import com.blob.blobcraft.client.discord.ui.MessagePopupOverlay;
import com.blob.blobcraft.client.discord.ui.MessageReplyScreen;
import com.blob.blobcraft.client.discord.ui.PopOutChatManager;
import com.blob.blobcraft.client.discord.ui.PopOutChatScreen;
import com.blob.blobcraft.client.presence.ProvisionalLobbySession;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

/**
 * BlobCraft keybinds shown under a dedicated "BlobCraft" section in Controls.
 * All bindings default to unbound. Work in gameplay and over any menu screen.
 */
public final class BlobcraftKeybinds {
	public static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(
			Identifier.fromNamespaceAndPath("blobcraft", "blobcraft")
	);

	public static KeyMapping REPLY_SINGLE;
	public static KeyMapping REPLY_CONVERSATION;
	public static KeyMapping CLOSE_POPUP;
	public static KeyMapping OPEN_CHAT_HUB;
	public static KeyMapping UNLOCK_MOUSE;
	public static KeyMapping OPEN_LOBBY_LIST;
	public static KeyMapping OPEN_LOBBY_CHAT;
	public static KeyMapping HIDE_LOBBY_CHAT;
	public static KeyMapping TOGGLE_MUTE;
	public static KeyMapping TOGGLE_DEAFEN;

	/**
	 * Screen-opening action deferred to the next tick. Opening a text-input screen directly
	 * from a key-press event would let the key's follow-up character event land in the newly
	 * focused text box (e.g. a stray "x" when X is the keybind).
	 */
	private static Runnable pendingScreenAction;

	private BlobcraftKeybinds() {
	}

	public static void register() {
		REPLY_SINGLE = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.blobcraft.reply_single",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_UNKNOWN,
				CATEGORY
		));
		REPLY_CONVERSATION = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.blobcraft.reply_conversation",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_UNKNOWN,
				CATEGORY
		));
		CLOSE_POPUP = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.blobcraft.close_popup",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_UNKNOWN,
				CATEGORY
		));
		OPEN_CHAT_HUB = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.blobcraft.open_chat_hub",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_UNKNOWN,
				CATEGORY
		));
		UNLOCK_MOUSE = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.blobcraft.unlock_mouse",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_UNKNOWN,
				CATEGORY
		));
		OPEN_LOBBY_LIST = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.blobcraft.open_lobby_list",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_UNKNOWN,
				CATEGORY
		));
		OPEN_LOBBY_CHAT = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.blobcraft.open_lobby_chat",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_UNKNOWN,
				CATEGORY
		));
		HIDE_LOBBY_CHAT = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.blobcraft.hide_lobby_chat",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_UNKNOWN,
				CATEGORY
		));
		TOGGLE_MUTE = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.blobcraft.toggle_mute",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_UNKNOWN,
				CATEGORY
		));
		TOGGLE_DEAFEN = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.blobcraft.toggle_deafen",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_UNKNOWN,
				CATEGORY
		));

		ClientTickEvents.END_CLIENT_TICK.register(BlobcraftKeybinds::onEndTick);
	}

	private static void onEndTick(Minecraft client) {
		Runnable pending = pendingScreenAction;
		pendingScreenAction = null;
		if (pending != null) {
			pending.run();
		}
		// Gameplay path only — menus use {@link #handleScreenKey}.
		if (client.gui.screen() != null) {
			return;
		}
		while (REPLY_SINGLE.consumeClick()) {
			openReply(client, false);
		}
		while (REPLY_CONVERSATION.consumeClick()) {
			openReply(client, true);
		}
		while (CLOSE_POPUP.consumeClick()) {
			closePopup(client);
		}
		while (OPEN_CHAT_HUB.consumeClick()) {
			openChatHub(client);
		}
		while (UNLOCK_MOUSE.consumeClick()) {
			unlockMouse(client);
		}
		while (OPEN_LOBBY_LIST.consumeClick()) {
			openLobbyList(client);
		}
		while (OPEN_LOBBY_CHAT.consumeClick()) {
			openLobbyChat(client);
		}
		while (HIDE_LOBBY_CHAT.consumeClick()) {
			hideLobbyChat(client);
		}
		while (TOGGLE_MUTE.consumeClick()) {
			toggleMute();
		}
		while (TOGGLE_DEAFEN.consumeClick()) {
			toggleDeafen();
		}
	}

	/**
	 * Handles a BlobCraft key while a Screen is open.
	 * @return true if the key was consumed
	 */
	public static boolean handleScreenKey(Minecraft client, KeyEvent event) {
		Screen screen = client.gui.screen();
		if (screen instanceof ChatHubScreen
				|| screen instanceof MessageReplyScreen
				|| screen instanceof PopOutChatScreen
				|| screen instanceof LobbyChatInputScreen
				|| screen instanceof LobbyListScreen) {
			return false;
		}
		// Defer screen changes to the next tick so this key's character event is
		// delivered to the still-open screen instead of a freshly focused text box.
		if (REPLY_SINGLE.matches(event)) {
			pendingScreenAction = () -> openReply(client, false);
			return true;
		}
		if (REPLY_CONVERSATION.matches(event)) {
			pendingScreenAction = () -> openReply(client, true);
			return true;
		}
		if (CLOSE_POPUP.matches(event)) {
			closePopup(client);
			return true;
		}
		if (OPEN_CHAT_HUB.matches(event)) {
			pendingScreenAction = () -> openChatHub(client);
			return true;
		}
		if (UNLOCK_MOUSE.matches(event)) {
			pendingScreenAction = () -> unlockMouse(client);
			return true;
		}
		if (OPEN_LOBBY_LIST.matches(event)) {
			pendingScreenAction = () -> openLobbyList(client);
			return true;
		}
		if (OPEN_LOBBY_CHAT.matches(event)) {
			pendingScreenAction = () -> openLobbyChat(client);
			return true;
		}
		if (HIDE_LOBBY_CHAT.matches(event)) {
			hideLobbyChat(client);
			return true;
		}
		if (TOGGLE_MUTE.matches(event)) {
			toggleMute();
			return true;
		}
		if (TOGGLE_DEAFEN.matches(event)) {
			toggleDeafen();
			return true;
		}
		return false;
	}

	private static void toggleMute() {
		var session = DiscordBootstrap.getSession();
		if (session == null || !session.isReady() || !session.voiceCalls().hasActiveCall()) {
			return;
		}
		session.voiceCalls().toggleSelfMute();
		DiscordOverlayRenderer.showNotice(session.voiceCalls().snapshot().selfMute() ? "Muted" : "Unmuted");
	}

	private static void toggleDeafen() {
		var session = DiscordBootstrap.getSession();
		if (session == null || !session.isReady() || !session.voiceCalls().hasActiveCall()) {
			return;
		}
		session.voiceCalls().toggleSelfDeaf();
		DiscordOverlayRenderer.showNotice(session.voiceCalls().snapshot().selfDeaf() ? "Deafened" : "Undeafened");
	}

	private static void closePopup(Minecraft client) {
		if (client.gui.screen() instanceof MessageReplyScreen reply) {
			reply.returnToParent();
			return;
		}
		if (client.gui.screen() instanceof PopOutChatScreen pop) {
			pop.returnToParent();
			return;
		}
		MessagePopupOverlay.dismissWithAnimation();
	}

	private static void openReply(Minecraft client, boolean conversation) {
		if (client.gui.screen() instanceof MessageReplyScreen
				|| client.gui.screen() instanceof PopOutChatScreen
				|| client.gui.screen() instanceof ChatHubScreen) {
			return;
		}
		DiscordFocusTracker.ResolvedFocus focus = DiscordFocusTracker.resolveForReply();
		if (!focus.isPresent()) {
			return;
		}
		Screen parent = client.gui.screen();
		if (focus.kind() == DiscordFocusTracker.Kind.PANEL) {
			client.gui.setScreen(new PopOutChatScreen(parent, focus.target(), true));
			return;
		}
		if (MessagePopupOverlay.isActive()) {
			if (focus.target() != null) {
				MessagePopupOverlay.focusConversation(focus.target());
			}
			client.gui.setScreen(new MessageReplyScreen(parent, conversation));
		}
	}

	private static void unlockMouse(Minecraft client) {
		if (client.gui.screen() instanceof PopOutChatScreen
				|| client.gui.screen() instanceof MessageReplyScreen
				|| client.gui.screen() instanceof ChatHubScreen) {
			return;
		}
		if (!PopOutChatManager.hasPanels() && !MessagePopupOverlay.isActive()) {
			return;
		}
		Screen parent = client.gui.screen();
		ReplyTarget focus = null;
		DiscordFocusTracker.ResolvedFocus resolved = DiscordFocusTracker.resolveForReply();
		if (resolved.isPresent() && resolved.kind() == DiscordFocusTracker.Kind.PANEL) {
			focus = resolved.target();
		} else if (PopOutChatManager.hasPanels()) {
			focus = PopOutChatManager.panelsSnapshot().getLast().target;
		}
		if (PopOutChatManager.hasPanels()) {
			client.gui.setScreen(new PopOutChatScreen(parent, focus, false));
		} else if (MessagePopupOverlay.isActive()) {
			client.gui.setScreen(new MessageReplyScreen(parent, true));
		}
	}

	private static void openChatHub(Minecraft client) {
		if (client.gui.screen() instanceof ChatHubScreen) {
			return;
		}
		Screen parent = client.gui.screen();
		boolean fromPause = parent instanceof net.minecraft.client.gui.screens.PauseScreen;
		client.gui.setScreen(new ChatHubScreen(parent, fromPause));
	}

	private static void openLobbyList(Minecraft client) {
		if (client.gui.screen() instanceof LobbyListScreen) {
			return;
		}
		client.gui.setScreen(new LobbyListScreen(client.gui.screen()));
	}

	private static void openLobbyChat(Minecraft client) {
		if (!ProvisionalLobbySession.isInLobby()) {
			DiscordOverlayRenderer.showNotice("Not in a lobby");
			return;
		}
		if (client.gui.screen() instanceof LobbyChatInputScreen) {
			return;
		}
		LobbyChatOverlay.setHidden(false);
		client.gui.setScreen(new LobbyChatInputScreen(client.gui.screen()));
	}

	private static void hideLobbyChat(Minecraft client) {
		if (!ProvisionalLobbySession.isInLobby()) {
			return;
		}
		if (client.gui.screen() instanceof LobbyChatInputScreen input) {
			input.onClose();
		}
		LobbyChatOverlay.toggleHidden();
	}
}
