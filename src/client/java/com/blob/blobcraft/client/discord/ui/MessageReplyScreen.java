package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.config.BlobcraftConfig;
import com.blob.blobcraft.client.discord.DiscordBootstrap;
import com.blob.blobcraft.client.discord.DiscordSession;
import com.blob.blobcraft.client.discord.ReplyTarget;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import org.lwjgl.glfw.GLFW;

/**
 * Inline reply UI attached to {@link MessagePopupOverlay}.
 * The multiline input lives inside the popup box and expands downward as the
 * typed message wraps onto new lines; the popup box grows with it.
 */
public class MessageReplyScreen extends Screen {
	private static final int MAX_INPUT_LINES = 6;

	private final Screen parent;
	private final boolean conversationMode;
	private MultiLineEditBox input;
	private boolean sentAny;
	private boolean closing;

	public MessageReplyScreen(boolean conversationMode) {
		this(null, conversationMode);
	}

	public MessageReplyScreen(Screen parent, boolean conversationMode) {
		super(Component.literal("Discord Reply"));
		this.parent = parent;
		this.conversationMode = conversationMode;
	}

	@Override
	protected void init() {
		MessagePopupOverlay.beginReply(conversationMode);
		sentAny = false;
		closing = false;

		MessagePopupOverlay.PopupGeometry geo = MessagePopupOverlay.geometry(this.width, this.height);
		int boxWidth = geo != null ? geo.width() : MessagePopupLayout.configuredBoxWidth();
		int boxX = geo != null ? geo.x() : this.width / 2 - boxWidth / 2;
		int inputY = geo != null ? geo.y() + geo.contentHeight() + 2 : this.height / 2;

		input = MultiLineEditBox.builder()
				.setX(boxX + 2)
				.setY(inputY)
				.setPlaceholder(Component.literal("Type a reply…"))
				.setShowBackground(true)
				.setShowDecorations(false)
				.build(
						this.font,
						boxWidth - 4,
						MessagePopupLayout.REPLY_INPUT_HEIGHT,
						Component.literal("Reply")
				);
		input.setCharacterLimit(2000);
		this.addRenderableWidget(input);
		input.setFocused(true);
		this.setFocused(input);
	}

	@Override
	public boolean isPauseScreen() {
		return BlobcraftConfig.get().messagePopupPauseOnResponse;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		// In-game the world stays visible. Outside a world nothing else renders, so draw
		// the parent menu (e.g. title screen) underneath instead of leaving a black void.
		if (this.minecraft.level == null && parent != null && parent != this) {
			parent.extractRenderStateWithTooltipAndSubtitles(graphics, -10000, -10000, delta);
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		MessagePopupOverlay.PopupGeometry geo = MessagePopupOverlay.geometry(this.width, this.height);
		if (geo != null && input != null) {
			int desired = desiredInputHeight(geo.width());
			input.setHeight(desired);
			MessagePopupOverlay.setReplyInputHeight(desired);
			input.setX(geo.x() + 2);
			input.setY(geo.y() + geo.contentHeight() + 2);
			input.setWidth(geo.width() - 4);
			graphics.enableScissor(geo.x(), geo.y(), geo.x() + geo.width(), geo.y() + geo.totalHeight());
			super.extractRenderState(graphics, mouseX, mouseY, delta);
			graphics.disableScissor();
			return;
		}
		super.extractRenderState(graphics, mouseX, mouseY, delta);
	}

	private int desiredInputHeight(int boxWidth) {
		String value = input.getValue();
		int innerWidth = Math.max(8, boxWidth - 4 - 8);
		int lines = value.isEmpty() ? 1 : this.font.split(FormattedText.of(value), innerWidth).size();
		lines = Math.clamp(lines, 1, MAX_INPUT_LINES);
		return Math.max(MessagePopupLayout.REPLY_INPUT_HEIGHT, lines * this.font.lineHeight + 8);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.key() == InputConstants.KEY_RETURN
				|| event.key() == InputConstants.KEY_NUMPADENTER
				|| event.isConfirmation()) {
			onEnter();
			return true;
		}
		if (event.isEscape()) {
			closeReply(false, true);
			return true;
		}
		if (inputEmpty() && handleArrowNav(event)) {
			return true;
		}
		return super.keyPressed(event);
	}

	private boolean inputEmpty() {
		return input == null || input.getValue().isEmpty();
	}

	private boolean handleArrowNav(KeyEvent event) {
		DiscordNavHelper.Direction direction = switch (event.key()) {
			case GLFW.GLFW_KEY_LEFT -> DiscordNavHelper.Direction.LEFT;
			case GLFW.GLFW_KEY_RIGHT -> DiscordNavHelper.Direction.RIGHT;
			case GLFW.GLFW_KEY_UP -> DiscordNavHelper.Direction.UP;
			case GLFW.GLFW_KEY_DOWN -> DiscordNavHelper.Direction.DOWN;
			default -> null;
		};
		if (direction == null) {
			return false;
		}
		// Within notification stack, up/down cycle focus first.
		if (direction == DiscordNavHelper.Direction.UP || direction == DiscordNavHelper.Direction.DOWN) {
			int delta = direction == DiscordNavHelper.Direction.DOWN ? 1 : -1;
			if (MessagePopupOverlay.cycleFocus(delta)) {
				MessagePopupOverlay.beginReply(conversationMode);
				rebuildInputPosition();
				return true;
			}
		}
		ReplyTarget current = MessagePopupOverlay.replyTarget();
		DiscordNavHelper.Surface from = DiscordNavHelper.current(
				DiscordNavHelper.SurfaceKind.NOTIFICATION, current, this.width, this.height);
		DiscordNavHelper.Surface next = DiscordNavHelper.nearest(
				from, direction, DiscordNavHelper.collect(this.width, this.height));
		if (next == null) {
			return true;
		}
		if (next.kind() == DiscordNavHelper.SurfaceKind.PANEL) {
			closing = true;
			MessagePopupOverlay.endReply(sentAny, false);
			this.minecraft.gui.setScreen(new PopOutChatScreen(parent, next.target(), true));
			return true;
		}
		MessagePopupOverlay.focusConversation(next.target());
		DiscordFocusTracker.rememberNotification(next.target());
		MessagePopupOverlay.beginReply(conversationMode);
		rebuildInputPosition();
		return true;
	}

	private void rebuildInputPosition() {
		MessagePopupOverlay.PopupGeometry geo = MessagePopupOverlay.geometry(this.width, this.height);
		if (geo == null || input == null) {
			return;
		}
		input.setX(geo.x() + 2);
		input.setY(geo.y() + geo.contentHeight() + 2);
		input.setWidth(geo.width() - 4);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (event.button() == 0
				&& MessagePopupOverlay.hitCallButton(this.width, this.height, event.x(), event.y())) {
			ReplyTarget target = MessagePopupOverlay.replyTarget();
			if (VoiceCallActions.showCallButton(target)) {
				VoiceCallActions.toggleFriendCall(target);
			}
			return true;
		}
		if (event.button() == 0
				&& MessagePopupOverlay.hitPinButton(this.width, this.height, event.x(), event.y())) {
			ReplyTarget target = MessagePopupOverlay.replyTarget();
			if (MessagePopupOverlay.convertActiveToPopOut()) {
				closing = true;
				MessagePopupOverlay.endReply(sentAny, false);
				this.minecraft.gui.setScreen(new PopOutChatScreen(parent, target, true));
				return true;
			}
			return true;
		}
		MessagePopupOverlay.PopupGeometry geo = MessagePopupOverlay.geometry(this.width, this.height);
		if (geo != null) {
			boolean inBox = event.x() >= geo.x()
					&& event.x() < geo.x() + geo.width()
					&& event.y() >= geo.y()
					&& event.y() < geo.y() + geo.totalHeight();
			if (!inBox) {
				closeReply(false, true);
				return true;
			}
		}
		return super.mouseClicked(event, doubleClick);
	}

	private void onEnter() {
		String text = input == null ? "" : input.getValue().trim();
		if (text.isEmpty()) {
			closeReply(false, false);
			return;
		}

		ReplyTarget target = MessagePopupOverlay.replyTarget();
		DiscordSession session = DiscordBootstrap.getSession();
		long selfId = session != null ? session.getSelfUserId() : 0L;
		String selfName = session != null ? session.getSelfDisplayName() : "You";

		if (target == null || session == null || !session.isReady()) {
			MessagePopupOverlay.appendSelfMessage(selfId, selfName, "(failed to send) " + text);
		} else {
			MessagePopupOverlay.appendSelfMessage(selfId, selfName, text);
			session.sendReply(target, text, ok -> {
				if (!ok) {
					MessagePopupOverlay.appendSelfMessage(selfId, selfName, "(failed to send)");
				}
			});
		}
		sentAny = true;
		DiscordFocusTracker.rememberNotification(target);

		if (conversationMode) {
			input.setValue("");
			input.setFocused(true);
			this.setFocused(input);
		} else {
			closeReply(true, false);
		}
	}

	public void returnToParent() {
		closeReply(false, true);
	}

	private void closeReply(boolean sentOrKeepAfterResponse, boolean resetToNormalTimer) {
		if (closing) {
			return;
		}
		closing = true;
		boolean any = sentAny || sentOrKeepAfterResponse;
		MessagePopupOverlay.endReply(any, resetToNormalTimer);
		restoreParent();
	}

	private void restoreParent() {
		if (parent != null) {
			this.minecraft.gui.setScreen(parent);
		} else if (BlobcraftConfig.get().messagePopupPauseOnResponse && this.minecraft.level != null) {
			this.minecraft.gui.setScreen(new PauseScreen(true));
		} else {
			this.minecraft.gui.setScreen(null);
		}
	}

	@Override
	public void onClose() {
		closeReply(false, true);
	}

	@Override
	public void removed() {
		if (!closing) {
			MessagePopupOverlay.endReply(sentAny, false);
		}
		super.removed();
	}
}
