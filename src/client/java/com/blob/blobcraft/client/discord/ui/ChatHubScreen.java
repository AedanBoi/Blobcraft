package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.config.BlobcraftConfig;
import com.blob.blobcraft.client.discord.ChatHubPrefs;
import com.blob.blobcraft.client.discord.ChatMessage;
import com.blob.blobcraft.client.discord.ConversationColors;
import com.blob.blobcraft.client.discord.DiscordAccessCache;
import com.blob.blobcraft.client.discord.DiscordAvatarCache;
import com.blob.blobcraft.client.discord.DiscordBootstrap;
import com.blob.blobcraft.client.discord.DiscordChannel;
import com.blob.blobcraft.client.discord.DiscordFriend;
import com.blob.blobcraft.client.discord.DiscordGuild;
import com.blob.blobcraft.client.discord.DiscordSession;
import com.blob.blobcraft.client.discord.FriendActivityInvites;
import com.blob.blobcraft.client.discord.ReplyTarget;
import com.blob.blobcraft.client.discord.jna.CDiscord;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Full Discord chat hub: friends + unlocked servers on the left, conversation in the center.
 * Opened from the pause-menu square button or the "Open Discord Chat" keybind.
 */
public class ChatHubScreen extends Screen {
	private static final int MARGIN = 8;
	private static final int LEFT_WIDTH = 168;
	private static final int ROW_HEIGHT = 22;
	private static final int SERVER_ICON = 28;
	private static final int CHANNEL_STRIP = 96;
	private static final int AVATAR = 16;
	private static final int STATUS_DOT = 6;
	private static final int HISTORY_PAGE = 25;
	private static final int HISTORY_MAX = 200;
	private static final long FRIEND_REFRESH_MILLIS = 2_000L;
	private static final long LOAD_MORE_COOLDOWN_MILLIS = 400L;
	private static final int MAX_INPUT_LINES = 5;
	private static final int CONTEXT_MENU_W = 96;
	private static final int CONTEXT_MENU_ROW_H = 18;

	private static final int STATUS_ONLINE = 0x23A55A;
	private static final int STATUS_IDLE = 0xF0B232;
	private static final int STATUS_DND = 0xF23F43;
	private static final int STATUS_OFFLINE = 0x80848E;
	private static final int COLOR_PENDING = 0xFF888888;
	private static final int COLOR_SENT_SELF = 0xFFE8F8FF;
	private static final int COLOR_SENT_OTHER = 0xFFCCEEFF;
	private static final int COLOR_FAILED = 0xFFFF5555;
	private static final int COLOR_DANGER = 0xFFED4245;

	/** DiscordLinkScreen gray card palette, mirrored for the confirmation dialog. */
	private static final int DIALOG_FILL = 0xFF2B2D31;
	private static final int DIALOG_EDGE = 0xFF1E1F22;
	private static final int DIALOG_BTN_GRAY = 0xFF3F4147;
	private static final int DIALOG_BTN_GRAY_HOVER = 0xFF4E5058;
	private static final int DIALOG_BTN_RED = 0xFFDA373C;
	private static final int DIALOG_BTN_RED_HOVER = 0xFFF23F43;
	private static final int DIALOG_ACCENT_BLURPLE = 0xFF5865F2;
	private static final int DIALOG_ACCENT_PINK = 0xFFEB459E;

	private static final String OFFLINE_INVITE_TOOLTIP = "This user is not online right now";

	private static volatile ChatHubScreen openInstance;

	private final Screen parent;
	private final boolean fromPauseMenu;

	private List<DiscordFriend> friends = List.of();
	private List<DiscordFriend> blockedUsers = List.of();
	private boolean showBlocked;
	/** Non-blank when the live friends fetch failed (no disk fallback exists anymore). */
	private String friendsError = "";
	private List<DiscordGuild> servers = List.of();
	private List<DiscordChannel> channels = List.of();
	private final List<ChatMessage> messages = new ArrayList<>();
	private final Set<Long> knownMessageIds = new HashSet<>();

	private Selection selection = Selection.none();
	private MultiLineEditBox input;

	private double friendsScroll;
	private double serversScroll;
	private double chatScroll;
	private double channelsScroll;

	private boolean stickToBottom = true;
	private boolean loadingHistory;
	private boolean loadingMore;
	private boolean reachedHistoryCap;
	private boolean dmChannelMissing;
	private int historyLimit = HISTORY_PAGE;
	private String statusLine = "";
	private long nextFriendRefreshAt;
	private long conversationEpoch;
	private long nextLoadMoreAt;

	/** Right-click context menu; null means closed. */
	private ContextTarget contextTarget;
	private int contextMenuX;
	private int contextMenuY;
	/** Per-conversation color popup ("Change color" context action); null means closed. */
	private ConversationColorPopup colorPopup;
	/** Centered gray confirmation dialog (block / remove friend); null means closed. */
	private ConfirmDialog confirmDialog;

	public ChatHubScreen(boolean fromPauseMenu) {
		this(null, fromPauseMenu);
	}

	public ChatHubScreen(Screen parent, boolean fromPauseMenu) {
		super(Component.literal("Discord Chat"));
		this.parent = parent;
		this.fromPauseMenu = fromPauseMenu;
	}

	public static boolean isOpen() {
		return openInstance != null;
	}

	public static void onLiveMessage(ReplyTarget target, ChatMessage message) {
		ChatHubScreen hub = openInstance;
		if (hub == null || target == null || message == null) {
			return;
		}
		hub.minecraft.execute(() -> hub.appendLive(target, message));
	}

	@Override
	protected void init() {
		openInstance = this;
		refreshFriends(true);
		refreshServers();
		rebuildInput();
	}

	@Override
	public void removed() {
		if (openInstance == this) {
			openInstance = null;
		}
		if (colorPopup != null) {
			colorPopup.close();
			colorPopup = null;
		}
		super.removed();
	}

	@Override
	public boolean isPauseScreen() {
		return fromPauseMenu || BlobcraftConfig.get().chatHubPauseGame;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		// Always dim gameplay behind the hub (pause path still keeps the game paused).
		graphics.fill(0, 0, this.width, this.height, 0xC0101010);
	}

	@Override
	public void onClose() {
		if (parent != null) {
			this.minecraft.gui.setScreen(parent);
		} else if (fromPauseMenu) {
			this.minecraft.gui.setScreen(new PauseScreen(true));
		} else {
			this.minecraft.gui.setScreen(null);
		}
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (confirmDialog != null) {
			if (event.isEscape()) {
				confirmDialog = null;
			}
			return true;
		}
		if (colorPopup != null && colorPopup.keyPressed(event)) {
			return true;
		}
		if (event.key() == InputConstants.KEY_RETURN
				|| event.key() == InputConstants.KEY_NUMPADENTER
				|| event.isConfirmation()) {
			sendCurrent();
			return true;
		}
		if (event.isEscape()) {
			if (colorPopup != null) {
				colorPopup.close();
				colorPopup = null;
				return true;
			}
			onClose();
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		if (confirmDialog != null) {
			return true;
		}
		if (colorPopup != null && colorPopup.charTyped(event)) {
			return true;
		}
		return super.charTyped(event);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		int mx = (int) event.x();
		int my = (int) event.y();
		boolean rightClick = event.button() == GLFW.GLFW_MOUSE_BUTTON_RIGHT;
		boolean leftClick = event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT;

		if (confirmDialog != null) {
			if (leftClick) {
				confirmDialog.mouseClicked(mx, my);
			}
			// The dialog is modal: every click is absorbed (outside clicks close it).
			return true;
		}

		if (colorPopup != null) {
			if (colorPopup.mouseClicked(event)) {
				return true;
			}
			// Clicking anywhere else closes the popup; the click is absorbed.
			colorPopup.close();
			colorPopup = null;
			return true;
		}

		if (leftClick && hitChatCallButton(mx, my)) {
			ReplyTarget target = selection.replyTarget();
			if (VoiceCallActions.showCallButton(target)) {
				VoiceCallActions.toggleFriendCall(target);
			}
			return true;
		}

		Panel inviteButton = chatInviteButtonBounds();
		if (leftClick && inviteButton != null && inviteButton.contains(mx, my)) {
			DiscordFriend live = selectedFriendLive();
			if (live != null && FriendActivityInvites.isInvitableStatus(live.status())) {
				FriendActivityInvites.inviteFriend(live);
			}
			// Disabled (offline/invisible) clicks are swallowed; the tooltip explains why.
			return true;
		}

		Panel blockButton = chatBlockButtonBounds();
		if (leftClick && blockButton != null && blockButton.contains(mx, my)) {
			DiscordFriend live = selectedFriendLive();
			if (live != null) {
				openBlockConfirm(live);
			}
			return true;
		}

		if (contextTarget != null) {
			Panel menu = contextMenuBounds();
			if (menu.contains(mx, my) && leftClick) {
				int row = (my - menu.y()) / CONTEXT_MENU_ROW_H;
				handleContextAction(row);
				contextTarget = null;
				return true;
			}
			contextTarget = null;
			if (menu.contains(mx, my)) {
				return true;
			}
			// Fall through so the click still selects whatever is underneath.
		}

		Panel friendsPanel = friendsPanel();
		Panel serversPanel = serversPanel();
		Panel channelPanel = channelPanel();

		if (friendsPanel.contains(mx, my)) {
			int index = rowAt(friendsPanel, my, friendsScroll, ROW_HEIGHT);
			if (index >= 0 && index < friends.size()) {
				DiscordFriend friend = friends.get(index);
				if (rightClick) {
					contextTarget = ContextTarget.friend(friend);
					contextMenuX = mx;
					contextMenuY = my;
					return true;
				}
				if (leftClick) {
					selectFriend(friend);
					return true;
				}
			}
			// Below the friends: the "Blocked (N)" toggle row, then blocked users.
			if (!blockedUsers.isEmpty() && index == friends.size() && leftClick) {
				showBlocked = !showBlocked;
				return true;
			}
			int blockedIndex = index - friends.size() - 1;
			if (showBlocked && blockedIndex >= 0 && blockedIndex < blockedUsers.size()
					&& (leftClick || rightClick)) {
				contextTarget = ContextTarget.blocked(blockedUsers.get(blockedIndex));
				contextMenuX = mx;
				contextMenuY = my;
				return true;
			}
		}
		if (leftClick && serversPanel.contains(mx, my)) {
			int index = rowAt(serversPanel, my, serversScroll, SERVER_ICON + 4);
			if (index >= 0 && index < servers.size()) {
				selectServer(servers.get(index));
				return true;
			}
		}
		if (channelPanel != null && channelPanel.contains(mx, my)) {
			int index = channelRowAt(channelPanel, my, channelsScroll);
			if (index >= 0 && index < channels.size()) {
				DiscordChannel channel = channels.get(index);
				if (rightClick) {
					if (channel.linkedLobbyId() != null) {
						contextTarget = ContextTarget.channel(selection.guild(), channel);
						contextMenuX = mx;
						contextMenuY = my;
					}
					return true;
				}
				if (leftClick) {
					selectChannel(channel);
					return true;
				}
			}
		}
		return super.mouseClicked(event, doubleClick);
	}

	private void handleContextAction(int row) {
		if (contextTarget == null) {
			return;
		}
		if (contextTarget.blockedUser != null) {
			if (row == 0) {
				performUnblock(contextTarget.blockedUser);
			}
			return;
		}
		if (contextTarget.friend != null) {
			if (row == 0) {
				ChatHubPrefs.togglePinned(contextTarget.friend.userId());
				refreshFriends(true);
				return;
			}
			if (row == 1) {
				popOutFriend(contextTarget.friend);
				return;
			}
			if (row == 2) {
				openColorPopup(
						ReplyTarget.dm(contextTarget.friend.userId()),
						contextTarget.friend.label());
				return;
			}
			if (row == 3) {
				openRemoveFriendConfirm(contextTarget.friend);
				return;
			}
			if (row == 4) {
				openBlockConfirm(contextTarget.friend);
			}
			return;
		}
		if (contextTarget.channel != null) {
			if (row == 0) {
				popOutChannel(contextTarget.guild, contextTarget.channel);
				return;
			}
			if (row == 1 && contextTarget.channel.linkedLobbyId() != null) {
				openColorPopup(
						ReplyTarget.lobby(contextTarget.channel.linkedLobbyId()),
						"#" + contextTarget.channel.name());
			}
		}
	}

	private void openColorPopup(ReplyTarget target, String title) {
		colorPopup = new ConversationColorPopup(target, "Color · " + title, List.of(
				ConversationColors.Slot.POP_OUT,
				ConversationColors.Slot.NOTIFICATION,
				ConversationColors.Slot.HUB_CHAT
		));
		colorPopup.setPosition(contextMenuX, contextMenuY, this.width, this.height);
	}

	private void openBlockConfirm(DiscordFriend friend) {
		confirmDialog = new ConfirmDialog(
				"Are you sure you want to block",
				friend.label() + "?",
				"Block",
				() -> performBlock(friend));
	}

	private void openRemoveFriendConfirm(DiscordFriend friend) {
		confirmDialog = new ConfirmDialog(
				"Remove friend",
				friend.label() + "?",
				"Remove",
				() -> performRemoveFriend(friend));
	}

	private void performBlock(DiscordFriend friend) {
		DiscordSession session = DiscordBootstrap.getSession();
		if (session == null || !session.isReady()) {
			DiscordOverlayRenderer.showNotice("Cannot block — Discord not ready");
			return;
		}
		session.blockUser(friend.userId(), ok -> this.minecraft.execute(() -> {
			DiscordOverlayRenderer.showNotice(ok
					? "Blocked " + friend.label()
					: "Failed to block " + friend.label());
			if (ok) {
				closeConversationWith(friend.userId());
			}
			refreshFriends(true);
		}));
	}

	private void performRemoveFriend(DiscordFriend friend) {
		DiscordSession session = DiscordBootstrap.getSession();
		if (session == null || !session.isReady()) {
			DiscordOverlayRenderer.showNotice("Cannot remove friend — Discord not ready");
			return;
		}
		session.removeFriend(friend.userId(), ok -> this.minecraft.execute(() -> {
			DiscordOverlayRenderer.showNotice(ok
					? "Removed " + friend.label() + " from your friends"
					: "Failed to remove " + friend.label());
			if (ok) {
				closeConversationWith(friend.userId());
			}
			refreshFriends(true);
		}));
	}

	private void performUnblock(DiscordFriend user) {
		DiscordSession session = DiscordBootstrap.getSession();
		if (session == null || !session.isReady()) {
			DiscordOverlayRenderer.showNotice("Cannot unblock — Discord not ready");
			return;
		}
		session.unblockUser(user.userId(), ok -> this.minecraft.execute(() -> {
			DiscordOverlayRenderer.showNotice(ok
					? "Unblocked " + user.label()
					: "Failed to unblock " + user.label());
			refreshFriends(true);
		}));
	}

	/** After a block/remove the open DM (if it was with that user) must not stay usable. */
	private void closeConversationWith(long userId) {
		if (selection.isFriend(userId)) {
			selection = Selection.none();
			clearConversation();
			rebuildInput();
		}
	}

	private void popOutFriend(DiscordFriend friend) {
		ReplyTarget target = ReplyTarget.dm(friend.userId());
		List<ChatMessage> seed = selection.isFriend(friend.userId()) ? List.copyOf(messages) : List.of();
		boolean opened = PopOutChatManager.open(target, friend.label(), friend.userId(), seed);
		if (opened) {
			DiscordFocusTracker.rememberPanel(target);
			this.minecraft.gui.setScreen(new PopOutChatScreen(popOutParent(), target, true));
		}
	}

	private void popOutChannel(DiscordGuild guild, DiscordChannel channel) {
		if (channel == null || channel.linkedLobbyId() == null) {
			return;
		}
		ReplyTarget target = ReplyTarget.lobby(channel.linkedLobbyId());
		String title = (guild != null ? guild.name() + " · #" : "#") + channel.name();
		List<ChatMessage> seed = selection.isChannel(channel.id()) ? List.copyOf(messages) : List.of();
		boolean opened = PopOutChatManager.open(target, title, 0L, seed);
		if (opened) {
			DiscordFocusTracker.rememberPanel(target);
			this.minecraft.gui.setScreen(new PopOutChatScreen(popOutParent(), target, true));
		}
	}

	/**
	 * Exiting a pop-out should land back in the game, not this hub. Only outside a world
	 * (e.g. the title screen) does the pop-out return to the menu underneath the hub.
	 */
	private Screen popOutParent() {
		if (this.minecraft.level != null) {
			return null;
		}
		return parent != null ? parent : this;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
		if (confirmDialog != null) {
			return true;
		}
		int mx = (int) mouseX;
		int my = (int) mouseY;
		Panel friendsPanel = friendsPanel();
		Panel serversPanel = serversPanel();
		Panel chatPanel = messagesPanel();
		Panel channelPanel = channelPanel();

		// Visible list area excludes the 16px header and 2px bottom margin; clamping
		// against the full panel height left the last row unreachable.
		if (friendsPanel.contains(mx, my)) {
			friendsScroll = clampScroll(friendsScroll - vertical * ROW_HEIGHT,
					friendsListRowCount() * ROW_HEIGHT, friendsPanel.h() - 18);
			return true;
		}
		if (serversPanel.contains(mx, my)) {
			int row = SERVER_ICON + 4;
			serversScroll = clampScroll(serversScroll - vertical * row,
					servers.size() * row, serversPanel.h() - 18);
			return true;
		}
		if (channelPanel != null && channelPanel.contains(mx, my)) {
			channelsScroll = clampScroll(channelsScroll - vertical * 18,
					channels.size() * 18, channelPanel.h() - 6);
			return true;
		}
		if (chatPanel.contains(mx, my)) {
			int contentH = chatContentHeight();
			chatScroll = clampScroll(chatScroll - vertical * 16, contentH, chatPanel.h());
			stickToBottom = chatScroll >= Math.max(0, contentH - chatPanel.h()) - 2;
			// Any upward scroll while already at (or near) the top loads more history.
			if (vertical > 0 && chatScroll <= 2) {
				requestMoreHistory();
			}
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		long now = System.currentTimeMillis();
		if (now >= nextFriendRefreshAt) {
			refreshFriends(false);
		}

		Panel friendsPanel = friendsPanel();
		Panel serversPanel = serversPanel();
		Panel chatPanel = chatPanel();

		MessagePopupLayout.drawHolographicBox(
				graphics, friendsPanel.x(), friendsPanel.y(), friendsPanel.w(), friendsPanel.h(), false);
		MessagePopupLayout.drawHolographicBox(
				graphics, serversPanel.x(), serversPanel.y(), serversPanel.w(), serversPanel.h(), false);
		// The chat area honours the per-conversation "menu chat" color override.
		int chatRgb = ConversationColors.color(selection.replyTarget(), ConversationColors.Slot.HUB_CHAT)
				.orElse(MessagePopupLayout.parseRgb(BlobcraftConfig.get().messagePopupColor));
		MessagePopupLayout.drawHolographicBox(
				graphics, chatPanel.x(), chatPanel.y(), chatPanel.w(), chatPanel.h(), false, 1f, chatRgb);

		graphics.text(this.font, "Friends", friendsPanel.x() + 6, friendsPanel.y() + 4, 0xFFE8F8FF, true);
		graphics.text(this.font, "Servers", serversPanel.x() + 6, serversPanel.y() + 4, 0xFFE8F8FF, true);

		// While the cursor is over the color popup, everything underneath must not
		// react (no row highlights), so the panels see an off-screen mouse.
		int hoverX = mouseX;
		int hoverY = mouseY;
		if (colorPopup != null && colorPopup.contains(mouseX, mouseY)) {
			hoverX = -10000;
			hoverY = -10000;
		}
		drawFriends(graphics, friendsPanel, hoverX, hoverY);
		drawServers(graphics, serversPanel, hoverX, hoverY);
		drawChat(graphics, chatPanel, hoverX, hoverY);

		if (input != null && selection.hasConversation()) {
			int desired = desiredInputHeight();
			input.setHeight(desired);
			Panel bound = inputBound();
			input.setX(bound.x());
			input.setY(bound.y());
			input.setWidth(bound.w());
		}

		super.extractRenderState(graphics, mouseX, mouseY, delta);
		drawContextMenu(graphics, mouseX, mouseY);
		drawInviteTooltip(graphics, mouseX, mouseY);
		if (colorPopup != null) {
			colorPopup.render(graphics, this.font, mouseX, mouseY);
		}
		if (confirmDialog != null) {
			confirmDialog.render(graphics, mouseX, mouseY);
		}
	}

	/** Hovering the disabled invite button explains why it cannot be used. */
	private void drawInviteTooltip(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		if (confirmDialog != null || colorPopup != null) {
			return;
		}
		Panel inviteButton = chatInviteButtonBounds();
		if (inviteButton == null || !inviteButton.contains(mouseX, mouseY)) {
			return;
		}
		DiscordFriend live = selectedFriendLive();
		if (live == null || FriendActivityInvites.isInvitableStatus(live.status())) {
			return;
		}
		int w = this.font.width(OFFLINE_INVITE_TOOLTIP) + 8;
		int h = 14;
		int x = Math.clamp(mouseX - w / 2, 4, Math.max(4, this.width - w - 4));
		int y = Math.max(4, inviteButton.y() + inviteButton.h() + 4);
		graphics.fill(x - 1, y - 1, x + w + 1, y + h + 1, DIALOG_EDGE);
		graphics.fill(x, y, x + w, y + h, 0xF0111214);
		graphics.text(this.font, OFFLINE_INVITE_TOOLTIP, x + 4, y + 3, 0xFFE8E8E8, true);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (confirmDialog != null) {
			return true;
		}
		if (colorPopup != null && colorPopup.mouseDragged(event)) {
			return true;
		}
		return super.mouseDragged(event, dx, dy);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (confirmDialog != null) {
			return true;
		}
		if (colorPopup != null && colorPopup.mouseReleased(event)) {
			return true;
		}
		return super.mouseReleased(event);
	}

	private void drawFriends(GuiGraphicsExtractor graphics, Panel panel, int mouseX, int mouseY) {
		int listTop = panel.y() + 16;
		int listBottom = panel.y() + panel.h() - 2;
		graphics.enableScissor(panel.x() + 1, listTop, panel.x() + panel.w() - 1, listBottom);

		if (!friendsError.isBlank() && friends.isEmpty()) {
			List<String> lines = MessagePopupLayout.wrapMessage(this.font, friendsError, panel.w() - 16);
			int ty = listTop + 8;
			for (String line : lines) {
				graphics.text(this.font, line, panel.x() + 8, ty, 0xFFFF7777, true);
				ty += 11;
			}
			graphics.disableScissor();
			return;
		}

		if (friends.isEmpty() && blockedUsers.isEmpty()) {
			graphics.text(this.font, "No friends found", panel.x() + 8, listTop + 8, 0xFFAAAAAA, true);
			graphics.disableScissor();
			return;
		}

		int y = listTop - (int) friendsScroll;
		boolean menuBlocksHover = contextTarget != null && contextMenuBounds().contains(mouseX, mouseY);
		for (int i = 0; i < friends.size(); i++) {
			DiscordFriend friend = friends.get(i);
			int rowY = y + i * ROW_HEIGHT;
			if (rowY + ROW_HEIGHT < listTop || rowY > listBottom) {
				continue;
			}
			boolean selected = selection.isFriend(friend.userId());
			boolean hover = !menuBlocksHover
					&& mouseX >= panel.x() && mouseX < panel.x() + panel.w()
					&& mouseY >= rowY && mouseY < rowY + ROW_HEIGHT
					&& mouseY >= listTop && mouseY < listBottom;
			if (selected || hover) {
				int fill = MessagePopupLayout.withAlpha(
						MessagePopupLayout.lighten(MessagePopupLayout.parseRgb(
								BlobcraftConfig.get().messagePopupColor), selected ? 0.35f : 0.15f),
						selected ? 0.55f : 0.35f
				);
				graphics.fill(panel.x() + 2, rowY, panel.x() + panel.w() - 2, rowY + ROW_HEIGHT - 1, fill);
			}
			drawAvatar(graphics, friend.userId(), friend.label(), panel.x() + 6, rowY + 3, AVATAR);
			drawStatusDot(graphics, friend.status(), panel.x() + 6 + AVATAR - 3, rowY + 3 + AVATAR - 3);
			boolean pinned = ChatHubPrefs.isPinned(friend.userId());
			String label = (pinned ? "★ " : "") + friend.label();
			String name = ellipsize(label, panel.w() - 34);
			graphics.text(this.font, name, panel.x() + 28, rowY + 6, 0xFFFFFFFF, true);
		}

		if (!blockedUsers.isEmpty()) {
			int headerY = y + friends.size() * ROW_HEIGHT;
			if (headerY + ROW_HEIGHT >= listTop && headerY <= listBottom) {
				boolean hover = !menuBlocksHover
						&& mouseX >= panel.x() && mouseX < panel.x() + panel.w()
						&& mouseY >= headerY && mouseY < headerY + ROW_HEIGHT
						&& mouseY >= listTop && mouseY < listBottom;
				String header = (showBlocked ? "▾ " : "▸ ") + "Blocked (" + blockedUsers.size() + ")";
				graphics.fill(panel.x() + 6, headerY + 1, panel.x() + panel.w() - 6, headerY + 2, 0x33FFFFFF);
				graphics.text(this.font, header, panel.x() + 8, headerY + 8,
						hover ? 0xFFDDDDDD : 0xFF9A9CA3, true);
			}
			if (showBlocked) {
				for (int i = 0; i < blockedUsers.size(); i++) {
					DiscordFriend blocked = blockedUsers.get(i);
					int rowY = y + (friends.size() + 1 + i) * ROW_HEIGHT;
					if (rowY + ROW_HEIGHT < listTop || rowY > listBottom) {
						continue;
					}
					boolean hover = !menuBlocksHover
							&& mouseX >= panel.x() && mouseX < panel.x() + panel.w()
							&& mouseY >= rowY && mouseY < rowY + ROW_HEIGHT
							&& mouseY >= listTop && mouseY < listBottom;
					if (hover) {
						graphics.fill(panel.x() + 2, rowY, panel.x() + panel.w() - 2,
								rowY + ROW_HEIGHT - 1, 0x22FFFFFF);
					}
					drawAvatar(graphics, blocked.userId(), blocked.label(), panel.x() + 6, rowY + 3, AVATAR);
					String name = ellipsize(blocked.label(), panel.w() - 34);
					graphics.text(this.font, name, panel.x() + 28, rowY + 6, 0xFF9A9CA3, true);
				}
			}
		}
		graphics.disableScissor();
	}

	/** Virtual row count of the friends panel (friends + blocked header + expanded blocked rows). */
	private int friendsListRowCount() {
		int rows = friends.size();
		if (!blockedUsers.isEmpty()) {
			rows += 1 + (showBlocked ? blockedUsers.size() : 0);
		}
		return rows;
	}

	private void drawServers(GuiGraphicsExtractor graphics, Panel panel, int mouseX, int mouseY) {
		int listTop = panel.y() + 16;
		int listBottom = panel.y() + panel.h() - 2;
		graphics.enableScissor(panel.x() + 1, listTop, panel.x() + panel.w() - 1, listBottom);

		if (servers.isEmpty()) {
			String line1 = "No servers found with";
			String line2 = "a BlobCraft channel";
			int cx = panel.x() + panel.w() / 2;
			graphics.text(this.font, line1, cx - this.font.width(line1) / 2, listTop + 18, 0xFFE8E8E8, true);
			graphics.text(this.font, line2, cx - this.font.width(line2) / 2, listTop + 30, 0xFFE8E8E8, true);
			graphics.disableScissor();
			return;
		}

		int row = SERVER_ICON + 4;
		int y = listTop - (int) serversScroll;
		for (int i = 0; i < servers.size(); i++) {
			DiscordGuild guild = servers.get(i);
			int rowY = y + i * row;
			if (rowY + row < listTop || rowY > listBottom) {
				continue;
			}
			boolean selected = selection.isGuild(guild.id());
			boolean hover = mouseX >= panel.x() && mouseX < panel.x() + panel.w()
					&& mouseY >= rowY && mouseY < rowY + row
					&& mouseY >= listTop && mouseY < listBottom;
			if (selected || hover) {
				int fill = MessagePopupLayout.withAlpha(
						MessagePopupLayout.lighten(MessagePopupLayout.parseRgb(
								BlobcraftConfig.get().messagePopupColor), selected ? 0.35f : 0.15f),
						selected ? 0.55f : 0.35f
				);
				graphics.fill(panel.x() + 2, rowY, panel.x() + panel.w() - 2, rowY + row - 1, fill);
			}
			drawLetterCircle(graphics, guild.name(), panel.x() + 6, rowY + 2, SERVER_ICON);
			String name = ellipsize(guild.name() == null ? "Server" : guild.name(), panel.w() - 44);
			graphics.text(this.font, name, panel.x() + 40, rowY + 10, 0xFFFFFFFF, true);
		}
		graphics.disableScissor();
	}

	private void drawChat(GuiGraphicsExtractor graphics, Panel panel, int mouseX, int mouseY) {
		String title = selection.title();
		graphics.text(this.font, title, panel.x() + 8, panel.y() + 4, 0xFFE8F8FF, true);
		ReplyTarget callTarget = selection.replyTarget();
		boolean showCall = VoiceCallActions.showCallButton(callTarget);
		int callReserve = showCall ? 18 : 0;
		if (showCall) {
			int callX = panel.x() + panel.w() - 16;
			boolean hover = mouseX >= callX - 2 && mouseX < callX + 12
					&& mouseY >= panel.y() + 2 && mouseY < panel.y() + 14;
			graphics.text(this.font, VoiceCallActions.callGlyph(callTarget), callX, panel.y() + 4,
					VoiceCallActions.callColor(callTarget, hover), true);
		}

		// Friend DM header buttons: Block on the left (next to the name), Invite on the right.
		int inviteReserve = 0;
		Panel inviteButton = chatInviteButtonBounds();
		if (inviteButton != null) {
			DiscordFriend live = selectedFriendLive();
			boolean invitable = live != null && FriendActivityInvites.isInvitableStatus(live.status());
			boolean hover = inviteButton.contains(mouseX, mouseY);
			drawHeaderButton(graphics, inviteButton, "Invite to Lobby",
					invitable ? (hover ? 0xFF4E5058 : DIALOG_BTN_GRAY) : 0xFF303136,
					invitable ? 0xFFFFFFFF : 0xFF6D6F78);
			inviteReserve = inviteButton.w() + 6;
		}
		Panel blockButton = chatBlockButtonBounds();
		if (blockButton != null) {
			boolean hover = blockButton.contains(mouseX, mouseY);
			drawHeaderButton(graphics, blockButton, "Block",
					hover ? DIALOG_BTN_RED_HOVER : DIALOG_BTN_RED, 0xFFFFFFFF);
		}

		if (!statusLine.isBlank()) {
			graphics.text(this.font, statusLine,
					panel.x() + panel.w() - this.font.width(statusLine) - 8 - callReserve - inviteReserve,
					panel.y() + 4, 0xFFAAAAAA, true);
		}

		Panel channelPanel = channelPanel();
		if (channelPanel != null) {
			MessagePopupLayout.drawHolographicBox(
					graphics, channelPanel.x(), channelPanel.y(), channelPanel.w(), channelPanel.h(), false);
			graphics.enableScissor(channelPanel.x() + 1, channelPanel.y() + 1,
					channelPanel.x() + channelPanel.w() - 1, channelPanel.y() + channelPanel.h() - 1);
			int y = channelPanel.y() + 4 - (int) channelsScroll;
			for (int i = 0; i < channels.size(); i++) {
				DiscordChannel channel = channels.get(i);
				int rowY = y + i * 18;
				boolean selected = selection.isChannel(channel.id());
				boolean hover = mouseX >= channelPanel.x() && mouseX < channelPanel.x() + channelPanel.w()
						&& mouseY >= rowY && mouseY < rowY + 18;
				if (selected || hover) {
					int fill = MessagePopupLayout.withAlpha(
							MessagePopupLayout.parseRgb(BlobcraftConfig.get().messagePopupColor),
							selected ? 0.5f : 0.3f
					);
					graphics.fill(channelPanel.x() + 2, rowY, channelPanel.x() + channelPanel.w() - 2, rowY + 17, fill);
				}
				String label = "#" + (channel.name() == null ? "channel" : channel.name());
				graphics.text(this.font, ellipsize(label, channelPanel.w() - 10),
						channelPanel.x() + 5, rowY + 4, 0xFFFFFFFF, true);
			}
			graphics.disableScissor();
		}

		Panel messagesPanel = messagesPanel();
		if (!selection.hasConversation()) {
			String hint = "Select a friend or server to chat";
			graphics.text(this.font, hint,
					messagesPanel.x() + (messagesPanel.w() - this.font.width(hint)) / 2,
					messagesPanel.y() + messagesPanel.h() / 2 - 4,
					0xFFAAAAAA, true);
			return;
		}

		graphics.enableScissor(
				messagesPanel.x(),
				messagesPanel.y(),
				messagesPanel.x() + messagesPanel.w(),
				messagesPanel.y() + messagesPanel.h()
		);

		if (loadingHistory && messages.isEmpty()) {
			graphics.text(this.font, "Loading…", messagesPanel.x() + 8, messagesPanel.y() + 8, 0xFFAAAAAA, true);
			graphics.disableScissor();
			return;
		}

		if (!loadingHistory && messages.isEmpty()) {
			String empty = dmChannelMissing || selection.isFriendConversation()
					? "No messages here yet — send one to start the conversation"
					: "No messages yet";
			List<String> lines = MessagePopupLayout.wrapMessage(
					this.font, empty, Math.max(40, messagesPanel.w() - 16));
			int y = messagesPanel.y() + messagesPanel.h() / 2 - lines.size() * 6;
			for (String line : lines) {
				graphics.text(this.font, line,
						messagesPanel.x() + (messagesPanel.w() - this.font.width(line)) / 2,
						y, 0xFFAAAAAA, true);
				y += 12;
			}
			graphics.disableScissor();
			return;
		}

		int contentH = chatContentHeight();
		if (stickToBottom) {
			chatScroll = Math.max(0, contentH - messagesPanel.h());
		}
		int y = messagesPanel.y() - (int) chatScroll;
		int wrapWidth = Math.max(40, messagesPanel.w() - 36);

		if (loadingMore) {
			graphics.text(this.font, "Loading more…", messagesPanel.x() + 8, y, 0xFFAAAAAA, true);
			y += 14;
		} else if (reachedHistoryCap && chatScroll <= 2) {
			String cap = "Beginning of available history (Discord keeps ~72 hours)";
			graphics.text(this.font, ellipsize(cap, wrapWidth), messagesPanel.x() + 8, y, 0xFF888888, true);
			y += 14;
		}

		long previousAuthor = Long.MIN_VALUE;
		for (ChatMessage message : messages) {
			if (message.authorId() != previousAuthor) {
				drawAvatar(graphics, message.authorId(), message.authorName(), messagesPanel.x() + 4, y, AVATAR);
				String name = ellipsize(message.authorName() == null ? "User" : message.authorName(), wrapWidth);
				int nameColor = message.self() ? 0xFFFFFFAA : 0xFFFFFFFF;
				graphics.text(this.font, name, messagesPanel.x() + 24, y + 2, nameColor, true);
				y += 14;
				previousAuthor = message.authorId();
			}
			List<String> lines = MessagePopupLayout.wrapMessage(this.font, message.content(), wrapWidth);
			int color = message.mediaNotice() ? 0xFF9A9A9A : messageColor(message);
			for (String line : lines) {
				if (message.mediaNotice()) {
					graphics.text(
							this.font,
							Component.literal(line).withStyle(Style.EMPTY.withItalic(true)),
							messagesPanel.x() + 24,
							y,
							color,
							true
					);
				} else {
					graphics.text(this.font, line, messagesPanel.x() + 24, y, color, true);
				}
				y += MessagePopupLayout.MESSAGE_ROW_HEIGHT;
			}
			y += 2;
		}
		graphics.disableScissor();
	}

	private static int messageColor(ChatMessage message) {
		return switch (message.sendState()) {
			case PENDING -> COLOR_PENDING;
			case FAILED -> COLOR_FAILED;
			case SENT -> message.self() ? COLOR_SENT_SELF : COLOR_SENT_OTHER;
		};
	}

	private void selectFriend(DiscordFriend friend) {
		selection = Selection.friend(friend);
		channels = List.of();
		channelsScroll = 0;
		rebuildInput();
		loadHistory(HISTORY_PAGE, false);
	}

	private void selectServer(DiscordGuild guild) {
		channels = DiscordAccessCache.cachedChannels(guild.id()).stream()
				.filter(c -> c.linkedLobbyId() != null)
				.toList();
		DiscordChannel first = channels.isEmpty() ? null : channels.getFirst();
		selection = Selection.server(guild, first);
		channelsScroll = 0;
		rebuildInput();
		if (first != null) {
			loadHistory(HISTORY_PAGE, false);
		} else {
			clearConversation();
			statusLine = "No unlocked channels";
		}
	}

	private void selectChannel(DiscordChannel channel) {
		if (selection.guild() == null) {
			return;
		}
		selection = Selection.server(selection.guild(), channel);
		rebuildInput();
		loadHistory(HISTORY_PAGE, false);
	}

	private void clearConversation() {
		messages.clear();
		knownMessageIds.clear();
		historyLimit = HISTORY_PAGE;
		reachedHistoryCap = false;
		dmChannelMissing = false;
		loadingHistory = false;
		loadingMore = false;
		chatScroll = 0;
		stickToBottom = true;
	}

	private void loadHistory(int limit, boolean appendMore) {
		ReplyTarget target = selection.replyTarget();
		if (target == null || !target.isValid()) {
			clearConversation();
			return;
		}
		DiscordSession session = DiscordBootstrap.getSession();
		if (session == null || !session.isReady()) {
			statusLine = "Discord not ready";
			return;
		}

		final long epoch = ++conversationEpoch;
		historyLimit = Math.clamp(limit, HISTORY_PAGE, HISTORY_MAX);
		if (appendMore) {
			loadingMore = true;
		} else {
			clearConversation();
			loadingHistory = true;
			statusLine = "Loading…";
		}

		fetchHistory(session, target, historyLimit, epoch, appendMore);
	}

	private void fetchHistory(
			DiscordSession session,
			ReplyTarget target,
			int limit,
			long epoch,
			boolean appendMore
	) {
		var future = switch (target.kind()) {
			case DM -> session.fetchDmHistory(target.id(), limit);
			case LOBBY -> session.fetchLobbyHistory(target.id(), limit);
		};
		future.whenComplete((list, err) -> this.minecraft.execute(() -> {
			if (epoch != conversationEpoch) {
				return;
			}
			loadingHistory = false;
			loadingMore = false;
			if (err != null || list == null) {
				statusLine = "Failed to load messages";
				return;
			}
			int previousCount = messages.size();
			// Preserve in-flight PENDING/FAILED self messages across history reloads.
			List<ChatMessage> pendingKeep = messages.stream()
					.filter(m -> m.sendState() == ChatMessage.SendState.PENDING
							|| m.sendState() == ChatMessage.SendState.FAILED)
					.toList();
			messages.clear();
			knownMessageIds.clear();
			for (ChatMessage message : list) {
				messages.add(message);
				if (message.id() != 0L) {
					knownMessageIds.add(message.id());
				}
			}
			for (ChatMessage pending : pendingKeep) {
				boolean already = list.stream().anyMatch(m ->
						m.self()
								&& m.content().equals(pending.content())
								&& Math.abs(m.timestampMillis() - pending.timestampMillis()) < 60_000L);
				if (!already) {
					messages.add(pending);
					if (pending.id() != 0L) {
						knownMessageIds.add(pending.id());
					}
				}
			}
			if (list.size() < limit || limit >= HISTORY_MAX) {
				reachedHistoryCap = true;
			}
			dmChannelMissing = target.kind() == ReplyTarget.Kind.DM && list.isEmpty() && !appendMore;
			if (messages.isEmpty()) {
				statusLine = "";
			} else if (reachedHistoryCap && list.size() < limit) {
				statusLine = "";
			} else {
				statusLine = "";
			}
			if (appendMore && previousCount > 0 && list.size() > previousCount) {
				int added = list.size() - previousCount;
				chatScroll += estimatedHeightForNewest(added);
				stickToBottom = false;
			} else if (!appendMore) {
				stickToBottom = true;
			}
			refreshFriends(false);
			rebuildInput();
		}));
	}

	private int estimatedHeightForNewest(int count) {
		// Approximate: each message ~ one header + one line.
		return count * (14 + MessagePopupLayout.MESSAGE_ROW_HEIGHT + 2);
	}

	private void requestMoreHistory() {
		long now = System.currentTimeMillis();
		if (now < nextLoadMoreAt) {
			return;
		}
		if (loadingHistory || loadingMore || reachedHistoryCap || !selection.hasConversation()) {
			return;
		}
		if (historyLimit >= HISTORY_MAX) {
			reachedHistoryCap = true;
			return;
		}
		nextLoadMoreAt = now + LOAD_MORE_COOLDOWN_MILLIS;
		loadHistory(historyLimit + HISTORY_PAGE, true);
	}

	private void appendLive(ReplyTarget target, ChatMessage message) {
		if (!selection.matches(target)) {
			return;
		}
		if (message.id() != 0L && knownMessageIds.contains(message.id())) {
			return;
		}
		// Reconcile optimistic pending self messages with the real Discord ack.
		if (message.self()) {
			for (int i = 0; i < messages.size(); i++) {
				ChatMessage existing = messages.get(i);
				if (existing.sendState() == ChatMessage.SendState.PENDING
						&& existing.self()
						&& existing.content().equals(message.content())) {
					knownMessageIds.remove(existing.id());
					ChatMessage confirmed = message.withSendState(ChatMessage.SendState.SENT);
					messages.set(i, confirmed);
					if (confirmed.id() != 0L) {
						knownMessageIds.add(confirmed.id());
					}
					dmChannelMissing = false;
					statusLine = "";
					if (stickToBottom) {
						chatScroll = Math.max(0, chatContentHeight() - messagesPanel().h());
					}
					refreshFriends(false);
					return;
				}
			}
		}
		if (message.id() != 0L) {
			knownMessageIds.add(message.id());
		}
		messages.add(message.withSendState(ChatMessage.SendState.SENT));
		dmChannelMissing = false;
		statusLine = "";
		if (stickToBottom) {
			chatScroll = Math.max(0, chatContentHeight() - messagesPanel().h());
		}
		refreshFriends(false);
	}

	private void sendCurrent() {
		if (input == null || !selection.hasConversation()) {
			return;
		}
		String text = input.getValue().trim();
		if (text.isEmpty()) {
			return;
		}
		ReplyTarget target = selection.replyTarget();
		DiscordSession session = DiscordBootstrap.getSession();
		if (target == null || session == null || !session.isReady()) {
			statusLine = "Cannot send — Discord not ready";
			return;
		}

		long selfId = session.getSelfUserId();
		String selfName = session.getSelfDisplayName();
		long tempId = -System.currentTimeMillis();
		ChatMessage optimistic = new ChatMessage(
				tempId,
				selfId,
				selfName,
				session.getSelfAvatarUrl(),
				text,
				System.currentTimeMillis(),
				true,
				ChatMessage.SendState.PENDING
		);
		messages.add(optimistic);
		knownMessageIds.add(tempId);
		input.setValue("");
		stickToBottom = true;
		dmChannelMissing = false;
		statusLine = "";
		refreshFriends(false);

		session.sendReply(target, text, (ok, messageId) -> this.minecraft.execute(() -> {
			for (int i = 0; i < messages.size(); i++) {
				ChatMessage existing = messages.get(i);
				if (existing.id() != tempId) {
					continue;
				}
				knownMessageIds.remove(tempId);
				if (ok) {
					long realId = messageId != 0L ? messageId : tempId;
					ChatMessage confirmed = existing.withId(realId).withSendState(ChatMessage.SendState.SENT);
					messages.set(i, confirmed);
					knownMessageIds.add(realId);
				} else {
					messages.set(i, existing.withSendState(ChatMessage.SendState.FAILED));
					knownMessageIds.add(tempId);
				}
				break;
			}
			if (stickToBottom) {
				chatScroll = Math.max(0, chatContentHeight() - messagesPanel().h());
			}
			refreshFriends(false);
		}));
	}

	/**
	 * Friends are always fetched live from the SDK (GetRelationships) — there is no
	 * disk-backed friend cache anymore. Failures surface as a visible error state.
	 */
	private void refreshFriends(boolean force) {
		nextFriendRefreshAt = System.currentTimeMillis() + FRIEND_REFRESH_MILLIS;
		DiscordSession session = DiscordBootstrap.getSession();
		if (session == null || !session.isReady()) {
			friends = List.of();
			blockedUsers = List.of();
			friendsError = "Discord not ready — friends unavailable";
			return;
		}
		try {
			List<DiscordFriend> live = new ArrayList<>(session.listFriends());
			live.sort(friendComparator());
			friends = live;
			blockedUsers = session.listBlockedUsers();
			friendsError = "";
		} catch (RuntimeException error) {
			com.blob.blobcraft.Blobcraft.LOGGER.error("Live friends fetch failed", error);
			friends = List.of();
			blockedUsers = List.of();
			friendsError = "Failed to load friends — will retry";
		}
	}

	private static Comparator<DiscordFriend> friendComparator() {
		return Comparator
				.comparing((DiscordFriend f) -> !ChatHubPrefs.isPinned(f.userId()))
				.thenComparing(
						(DiscordFriend f) -> ChatHubPrefs.lastCommunication(f.userId()),
						Comparator.reverseOrder()
				)
				.thenComparing(f -> f.label().toLowerCase());
	}

	private void refreshServers() {
		servers = DiscordAccessCache.cachedGuilds();
	}

	private void rebuildInput() {
		Panel bound = inputBound();
		boolean hadFocus = input != null && input.isFocused();
		String previous = input == null ? "" : input.getValue();
		if (input != null) {
			this.removeWidget(input);
		}
		if (!selection.hasConversation()) {
			input = null;
			return;
		}
		input = MultiLineEditBox.builder()
				.setX(bound.x())
				.setY(bound.y())
				.setPlaceholder(Component.literal("Message…"))
				.setShowBackground(true)
				.setShowDecorations(false)
				.build(this.font, bound.w(), MessagePopupLayout.REPLY_INPUT_HEIGHT, Component.literal("Message"));
		input.setCharacterLimit(2000);
		input.setValue(previous);
		this.addRenderableWidget(input);
		if (hadFocus || selection.hasConversation()) {
			input.setFocused(true);
			this.setFocused(input);
		}
	}

	private int desiredInputHeight() {
		if (input == null) {
			return MessagePopupLayout.REPLY_INPUT_HEIGHT;
		}
		String value = input.getValue();
		int innerWidth = Math.max(20, inputAreaWidth() - 8);
		int lines = value.isEmpty() ? 1 : this.font.split(FormattedText.of(value), innerWidth).size();
		lines = Math.clamp(lines, 1, MAX_INPUT_LINES);
		return Math.max(MessagePopupLayout.REPLY_INPUT_HEIGHT, lines * this.font.lineHeight + 8);
	}

	/** Input width from chat panel geometry only — must not call {@link #desiredInputHeight()}. */
	private int inputAreaWidth() {
		Panel chat = chatPanel();
		int left = selection.isServer() ? chat.x() + 4 + CHANNEL_STRIP + 4 : chat.x() + 4;
		return Math.max(40, chat.x() + chat.w() - 4 - left);
	}

	private int chatContentHeight() {
		int height = (loadingMore || reachedHistoryCap) ? 14 : 0;
		int wrapWidth = Math.max(40, messagesPanel().w() - 36);
		long previousAuthor = Long.MIN_VALUE;
		for (ChatMessage message : messages) {
			if (message.authorId() != previousAuthor) {
				height += 14;
				previousAuthor = message.authorId();
			}
			height += MessagePopupLayout.wrapMessage(this.font, message.content(), wrapWidth).size()
					* MessagePopupLayout.MESSAGE_ROW_HEIGHT;
			height += 2;
		}
		return Math.max(height, 1);
	}

	private Panel contextMenuBounds() {
		int rows = contextMenuRows();
		int h = Math.max(CONTEXT_MENU_ROW_H, rows * CONTEXT_MENU_ROW_H);
		int x = Math.clamp(contextMenuX, 0, Math.max(0, this.width - CONTEXT_MENU_W));
		int y = Math.clamp(contextMenuY, 0, Math.max(0, this.height - h));
		return new Panel(x, y, CONTEXT_MENU_W, h);
	}

	private int contextMenuRows() {
		if (contextTarget == null) {
			return 0;
		}
		if (contextTarget.blockedUser != null) {
			return 1;
		}
		return contextTarget.friend != null ? 5 : 2;
	}

	private void drawContextMenu(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		if (contextTarget == null) {
			return;
		}
		Panel menu = contextMenuBounds();
		MessagePopupLayout.drawHolographicBox(
				graphics, menu.x(), menu.y(), menu.w(), menu.h(), menu.contains(mouseX, mouseY));
		List<String> labels = new ArrayList<>();
		if (contextTarget.blockedUser != null) {
			labels.add("Unblock");
		} else if (contextTarget.friend != null) {
			labels.add(ChatHubPrefs.isPinned(contextTarget.friend.userId()) ? "Unpin" : "Pin");
			labels.add("Pop out chat");
			labels.add("Change color");
			labels.add("Remove Friend");
			labels.add("Block");
		} else {
			labels.add("Pop out chat");
			labels.add("Change color");
		}
		boolean friendMenu = contextTarget.friend != null;
		for (int i = 0; i < labels.size(); i++) {
			int rowY = menu.y() + i * CONTEXT_MENU_ROW_H;
			boolean hover = mouseX >= menu.x() && mouseX < menu.x() + menu.w()
					&& mouseY >= rowY && mouseY < rowY + CONTEXT_MENU_ROW_H;
			if (hover) {
				graphics.fill(menu.x() + 1, rowY + 1, menu.x() + menu.w() - 1, rowY + CONTEXT_MENU_ROW_H - 1,
						0x55FFFFFF);
			}
			String label = labels.get(i);
			boolean danger = friendMenu && i >= 3;
			int textX = menu.x() + (menu.w() - this.font.width(label)) / 2;
			int textY = rowY + (CONTEXT_MENU_ROW_H - 8) / 2;
			graphics.text(this.font, label, textX, textY, danger ? COLOR_DANGER : 0xFFFFFFFF, true);
		}
	}

	/** Channel list starts at panel.y + 4 (no 16px header), unlike friends/servers. */
	private static int channelRowAt(Panel panel, int mouseY, double scroll) {
		int listTop = panel.y() + 4;
		if (mouseY < listTop || mouseY >= panel.y() + panel.h() - 2) {
			return -1;
		}
		return (int) ((mouseY - listTop + scroll) / 18);
	}

	private Panel friendsPanel() {
		int totalLeft = this.height - MARGIN * 2 - 6;
		int friendsH = Math.max(80, (int) (totalLeft * 0.55f));
		return new Panel(MARGIN, MARGIN, LEFT_WIDTH, friendsH);
	}

	private Panel serversPanel() {
		Panel friends = friendsPanel();
		int y = friends.y() + friends.h() + 6;
		int h = this.height - MARGIN - y;
		return new Panel(MARGIN, y, LEFT_WIDTH, Math.max(70, h));
	}

	private Panel chatPanel() {
		int x = MARGIN + LEFT_WIDTH + 6;
		return new Panel(x, MARGIN, this.width - x - MARGIN, this.height - MARGIN * 2);
	}

	private boolean hitChatCallButton(int mouseX, int mouseY) {
		if (!VoiceCallActions.showCallButton(selection.replyTarget())) {
			return false;
		}
		Panel panel = chatPanel();
		int callX = panel.x() + panel.w() - 16;
		return mouseX >= callX - 2 && mouseX < callX + 12
				&& mouseY >= panel.y() + 2 && mouseY < panel.y() + 14;
	}

	/** "Invite to Lobby" button in the chat header's top-right (friend DMs only). */
	private Panel chatInviteButtonBounds() {
		if (!selection.isFriendConversation()) {
			return null;
		}
		Panel panel = chatPanel();
		int callReserve = VoiceCallActions.showCallButton(selection.replyTarget()) ? 18 : 0;
		int w = this.font.width("Invite to Lobby") + 10;
		return new Panel(panel.x() + panel.w() - callReserve - w - 6, panel.y() + 2, w, 12);
	}

	/** "Block" button in the chat header's top-left, right after the friend's name. */
	private Panel chatBlockButtonBounds() {
		if (!selection.isFriendConversation()) {
			return null;
		}
		Panel panel = chatPanel();
		int titleEnd = panel.x() + 8 + this.font.width(selection.title());
		int w = this.font.width("Block") + 10;
		return new Panel(titleEnd + 8, panel.y() + 2, w, 12);
	}

	private void drawHeaderButton(GuiGraphicsExtractor graphics, Panel bounds, String label, int fill, int textColor) {
		graphics.fill(bounds.x() - 1, bounds.y() - 1,
				bounds.x() + bounds.w() + 1, bounds.y() + bounds.h() + 1, DIALOG_EDGE);
		graphics.fill(bounds.x(), bounds.y(), bounds.x() + bounds.w(), bounds.y() + bounds.h(), fill);
		graphics.text(this.font, label,
				bounds.x() + (bounds.w() - this.font.width(label)) / 2,
				bounds.y() + 2, textColor, true);
	}

	/**
	 * The selected friend with their freshest status (the friends list refreshes every
	 * couple of seconds; the selection snapshot can go stale).
	 */
	private DiscordFriend selectedFriendLive() {
		if (!selection.isFriendConversation()) {
			return null;
		}
		DiscordFriend snapshot = selection.friendOrNull();
		if (snapshot == null) {
			return null;
		}
		for (DiscordFriend friend : friends) {
			if (friend.userId() == snapshot.userId()) {
				return friend;
			}
		}
		return snapshot;
	}

	private Panel channelPanel() {
		if (!selection.isServer()) {
			return null;
		}
		Panel chat = chatPanel();
		return new Panel(chat.x() + 4, chat.y() + 16, CHANNEL_STRIP, chat.h() - 20 - inputAreaHeight() - 6);
	}

	private Panel messagesPanel() {
		Panel chat = chatPanel();
		int left = selection.isServer() ? chat.x() + 4 + CHANNEL_STRIP + 4 : chat.x() + 4;
		int top = chat.y() + 16;
		int bottom = chat.y() + chat.h() - inputAreaHeight() - 6;
		int width = chat.x() + chat.w() - 4 - left;
		return new Panel(left, top, Math.max(40, width), Math.max(40, bottom - top));
	}

	private Panel inputBound() {
		Panel chat = chatPanel();
		int left = selection.isServer() ? chat.x() + 4 + CHANNEL_STRIP + 4 : chat.x() + 4;
		int height = desiredInputHeight();
		int y = chat.y() + chat.h() - height - 4;
		return new Panel(left, y, inputAreaWidth(), height);
	}

	private int inputAreaHeight() {
		return selection.hasConversation() ? desiredInputHeight() + 4 : 0;
	}

	private static int rowAt(Panel panel, int mouseY, double scroll, int rowHeight) {
		int listTop = panel.y() + 16;
		if (mouseY < listTop || mouseY >= panel.y() + panel.h() - 2) {
			return -1;
		}
		return (int) ((mouseY - listTop + scroll) / rowHeight);
	}

	private static double clampScroll(double scroll, int contentHeight, int viewHeight) {
		double max = Math.max(0, contentHeight - viewHeight);
		return Math.clamp(scroll, 0, max);
	}

	private String ellipsize(String text, int maxWidth) {
		if (text == null) {
			return "";
		}
		if (this.font.width(text) <= maxWidth) {
			return text;
		}
		return this.font.plainSubstrByWidth(text, Math.max(0, maxWidth - this.font.width("…"))) + "…";
	}

	private void drawStatusDot(GuiGraphicsExtractor graphics, int status, int x, int y) {
		int rgb = switch (status) {
			case CDiscord.STATUS_TYPE_ONLINE, CDiscord.STATUS_TYPE_STREAMING -> STATUS_ONLINE;
			case CDiscord.STATUS_TYPE_IDLE -> STATUS_IDLE;
			case CDiscord.STATUS_TYPE_DND -> STATUS_DND;
			default -> STATUS_OFFLINE;
		};
		int color = MessagePopupLayout.withAlpha(rgb, 1f);
		graphics.fill(x, y, x + STATUS_DOT, y + STATUS_DOT, color);
		graphics.fill(x - 1, y - 1, x + STATUS_DOT + 1, y, 0xFF101010);
		graphics.fill(x - 1, y + STATUS_DOT, x + STATUS_DOT + 1, y + STATUS_DOT + 1, 0xFF101010);
		graphics.fill(x - 1, y, x, y + STATUS_DOT, 0xFF101010);
		graphics.fill(x + STATUS_DOT, y, x + STATUS_DOT + 1, y + STATUS_DOT, 0xFF101010);
	}

	private void drawLetterCircle(GuiGraphicsExtractor graphics, String name, int x, int y, int size) {
		int rgb = MessagePopupLayout.lighten(MessagePopupLayout.parseRgb(BlobcraftConfig.get().messagePopupColor), 0.1f);
		graphics.fill(x, y, x + size, y + size, MessagePopupLayout.withAlpha(rgb, 0.85f));
		String initial = "?";
		if (name != null && !name.isBlank()) {
			initial = name.substring(0, 1).toUpperCase();
		}
		graphics.text(this.font, initial, x + (size - this.font.width(initial)) / 2, y + (size - 8) / 2, 0xFFFFFFFF, true);
	}

	private void drawAvatar(GuiGraphicsExtractor graphics, long userId, String name, int x, int y, int size) {
		var texture = DiscordAvatarCache.get(userId);
		if (texture.isPresent()) {
			DiscordAvatarCache.AvatarTexture avatar = texture.get();
			graphics.blit(
					RenderPipelines.GUI_TEXTURED,
					avatar.id(),
					x,
					y,
					0f,
					0f,
					size,
					size,
					avatar.width(),
					avatar.height(),
					avatar.width(),
					avatar.height(),
					0xFFFFFFFF
			);
		} else if (size >= MessagePopupLayout.AVATAR_SIZE) {
			MessagePopupLayout.drawPlaceholderAvatar(graphics, x, y, userId, name);
		} else {
			int fill = MessagePopupLayout.withAlpha(0x334455 ^ (int) (userId * 0x9E3779B9L), 1f);
			graphics.fill(x, y, x + size, y + size, fill);
		}
	}

	private record Panel(int x, int y, int w, int h) {
		boolean contains(int px, int py) {
			return px >= x && px < x + w && py >= y && py < y + h;
		}
	}

	private record ContextTarget(
			DiscordFriend friend,
			DiscordGuild guild,
			DiscordChannel channel,
			DiscordFriend blockedUser
	) {
		static ContextTarget friend(DiscordFriend friend) {
			return new ContextTarget(friend, null, null, null);
		}

		static ContextTarget channel(DiscordGuild guild, DiscordChannel channel) {
			return new ContextTarget(null, guild, channel, null);
		}

		static ContextTarget blocked(DiscordFriend blockedUser) {
			return new ContextTarget(null, null, null, blockedUser);
		}
	}

	private static final class Selection {
		private final DiscordFriend friend;
		private final DiscordGuild guild;
		private final DiscordChannel channel;

		private Selection(DiscordFriend friend, DiscordGuild guild, DiscordChannel channel) {
			this.friend = friend;
			this.guild = guild;
			this.channel = channel;
		}

		static Selection none() {
			return new Selection(null, null, null);
		}

		static Selection friend(DiscordFriend friend) {
			return new Selection(friend, null, null);
		}

		static Selection server(DiscordGuild guild, DiscordChannel channel) {
			return new Selection(null, guild, channel);
		}

		boolean hasConversation() {
			return friend != null || (guild != null && channel != null && channel.linkedLobbyId() != null);
		}

		boolean isServer() {
			return guild != null;
		}

		boolean isFriendConversation() {
			return friend != null;
		}

		DiscordFriend friendOrNull() {
			return friend;
		}

		boolean isFriend(long userId) {
			return friend != null && friend.userId() == userId;
		}

		boolean isGuild(long guildId) {
			return guild != null && guild.id() == guildId;
		}

		boolean isChannel(long channelId) {
			return channel != null && channel.id() == channelId;
		}

		DiscordGuild guild() {
			return guild;
		}

		String title() {
			if (friend != null) {
				return friend.label();
			}
			if (guild != null && channel != null) {
				return guild.name() + "  ·  #" + channel.name();
			}
			if (guild != null) {
				return guild.name();
			}
			return "Discord Chat";
		}

		ReplyTarget replyTarget() {
			if (friend != null) {
				return ReplyTarget.dm(friend.userId());
			}
			if (channel != null && channel.linkedLobbyId() != null) {
				return ReplyTarget.lobby(channel.linkedLobbyId());
			}
			return null;
		}

		boolean matches(ReplyTarget target) {
			ReplyTarget mine = replyTarget();
			if (mine == null || target == null) {
				return false;
			}
			return mine.kind() == target.kind() && mine.id() == target.id();
		}
	}

	/**
	 * Centered, fully-opaque confirmation card in the DiscordLinkScreen gray style:
	 * question + name, a gray Cancel and a red confirm button of equal size.
	 * Escape, clicking outside, or Cancel all dismiss it without acting.
	 */
	private final class ConfirmDialog {
		private static final int W = 260;
		private static final int H = 104;
		private static final int BTN_W = 110;
		private static final int BTN_H = 20;

		private final String question;
		private final String subject;
		private final String confirmLabel;
		private final Runnable onConfirm;

		ConfirmDialog(String question, String subject, String confirmLabel, Runnable onConfirm) {
			this.question = question;
			this.subject = subject;
			this.confirmLabel = confirmLabel;
			this.onConfirm = onConfirm;
		}

		private Panel bounds() {
			return new Panel((ChatHubScreen.this.width - W) / 2, (ChatHubScreen.this.height - H) / 2, W, H);
		}

		private Panel cancelBounds() {
			Panel b = bounds();
			return new Panel(b.x() + 14, b.y() + H - BTN_H - 12, BTN_W, BTN_H);
		}

		private Panel confirmBounds() {
			Panel b = bounds();
			return new Panel(b.x() + W - BTN_W - 14, b.y() + H - BTN_H - 12, BTN_W, BTN_H);
		}

		void mouseClicked(int mx, int my) {
			if (cancelBounds().contains(mx, my)) {
				confirmDialog = null;
				return;
			}
			if (confirmBounds().contains(mx, my)) {
				confirmDialog = null;
				onConfirm.run();
				return;
			}
			if (!bounds().contains(mx, my)) {
				confirmDialog = null;
			}
		}

		void render(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
			graphics.fill(0, 0, ChatHubScreen.this.width, ChatHubScreen.this.height, 0x90000000);
			Panel b = bounds();
			graphics.fill(b.x() - 2, b.y() - 2, b.x() + W + 2, b.y() + H + 2, DIALOG_EDGE);
			graphics.fill(b.x(), b.y(), b.x() + W, b.y() + H, DIALOG_FILL);
			// Blurple→pink accent strip, same as the Discord link card.
			int steps = 24;
			for (int i = 0; i < steps; i++) {
				int x0 = b.x() + i * W / steps;
				int x1 = b.x() + (i + 1) * W / steps;
				graphics.fill(x0, b.y(), x1, b.y() + 4,
						lerpColor(DIALOG_ACCENT_BLURPLE, DIALOG_ACCENT_PINK, i / (float) (steps - 1)));
			}

			int cx = b.x() + W / 2;
			graphics.text(font, question, cx - font.width(question) / 2, b.y() + 22, 0xFFDBDEE1, true);
			String name = ellipsize(subject, W - 24);
			graphics.text(font, name, cx - font.width(name) / 2, b.y() + 38, 0xFFFFFFFF, true);

			drawDialogButton(graphics, cancelBounds(), "Cancel",
					cancelBounds().contains(mouseX, mouseY) ? DIALOG_BTN_GRAY_HOVER : DIALOG_BTN_GRAY);
			drawDialogButton(graphics, confirmBounds(), confirmLabel,
					confirmBounds().contains(mouseX, mouseY) ? DIALOG_BTN_RED_HOVER : DIALOG_BTN_RED);
		}

		private void drawDialogButton(GuiGraphicsExtractor graphics, Panel bounds, String label, int fill) {
			graphics.fill(bounds.x() - 1, bounds.y() - 1,
					bounds.x() + bounds.w() + 1, bounds.y() + bounds.h() + 1, DIALOG_EDGE);
			graphics.fill(bounds.x(), bounds.y(), bounds.x() + bounds.w(), bounds.y() + bounds.h(), fill);
			graphics.text(font, label,
					bounds.x() + (bounds.w() - font.width(label)) / 2,
					bounds.y() + (bounds.h() - 8) / 2 + 1, 0xFFFFFFFF, true);
		}

		private int lerpColor(int from, int to, float t) {
			int a = 0xFF;
			int r = (int) (((from >> 16) & 0xFF) + (((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * t);
			int g = (int) (((from >> 8) & 0xFF) + (((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * t);
			int bl = (int) ((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * t);
			return (a << 24) | (r << 16) | (g << 8) | bl;
		}
	}
}
