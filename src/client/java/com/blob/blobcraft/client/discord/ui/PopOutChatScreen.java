package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.config.BlobcraftConfig;
import com.blob.blobcraft.client.discord.ChatMessage;
import com.blob.blobcraft.client.discord.ConversationColors;
import com.blob.blobcraft.client.discord.DiscordBootstrap;
import com.blob.blobcraft.client.discord.DiscordSession;
import com.blob.blobcraft.client.discord.ReplyTarget;
import com.blob.blobcraft.client.discord.ui.PopOutChatManager.PanelGeometry;
import com.blob.blobcraft.client.discord.ui.PopOutChatManager.PopOutPanel;
import com.blob.blobcraft.client.discord.ui.PopOutChatManager.Rect;
import com.blob.blobcraft.client.discord.ui.PopOutChatOverlay.ResizeEdge;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * Transparent interaction layer for pop-out chats: drag, resize, close, reset size, and reply.
 * Panels themselves are drawn by {@link PopOutChatOverlay}; this screen owns mouse/keyboard.
 */
public class PopOutChatScreen extends Screen {
	private static final int MAX_INPUT_LINES = 6;

	private final Screen parent;
	private final boolean focusInput;
	private ReplyTarget focusedTarget;
	private MultiLineEditBox input;
	private boolean dragging;
	private boolean resizing;
	private ResizeEdge resizeEdge = ResizeEdge.NONE;
	private ReplyTarget activeTarget;
	private int grabOffsetX;
	private int grabOffsetY;
	private int resizeStartX;
	private int resizeStartY;
	private int resizeStartW;
	private int resizeStartH;
	private boolean closing;
	/** Per-conversation color popup opened from a panel's gear button; null when closed. */
	private ConversationColorPopup colorPopup;
	/** Opens the color popup for this target once the screen has initialized. */
	private ReplyTarget pendingColorPopupTarget;

	public PopOutChatScreen() {
		this(null, null, true);
	}

	public PopOutChatScreen(ReplyTarget focus) {
		this(null, focus, true);
	}

	public PopOutChatScreen(Screen parent, ReplyTarget focus, boolean focusInput) {
		super(Component.literal("Pop-out Chat"));
		this.parent = parent;
		this.focusedTarget = focus;
		this.focusInput = focusInput;
	}

	public ReplyTarget focusedTarget() {
		return focusedTarget;
	}

	@Override
	protected void init() {
		closing = false;
		PopOutChatManager.restoreIfNeeded();
		if (focusedTarget == null || PopOutChatManager.panel(focusedTarget) == null) {
			List<PopOutPanel> panels = PopOutChatManager.panelsSnapshot();
			focusedTarget = panels.isEmpty() ? null : panels.getLast().target;
		}
		if (focusedTarget != null) {
			DiscordFocusTracker.rememberPanel(focusedTarget);
		}
		rebuildInput();
		if (pendingColorPopupTarget != null) {
			PopOutPanel panel = PopOutChatManager.panel(pendingColorPopupTarget);
			PanelGeometry geo = geometryOf(pendingColorPopupTarget);
			if (panel != null && geo != null) {
				openColorPopup(panel, geo);
			}
			pendingColorPopupTarget = null;
		}
	}

	/** Requests the color popup for {@code target} to open when this screen initializes. */
	public void openColorPopupOnInit(ReplyTarget target) {
		this.pendingColorPopupTarget = target;
	}

	private void rebuildInput() {
		this.clearWidgets();
		input = null;
		if (!focusInput || focusedTarget == null) {
			return;
		}
		PanelGeometry geo = geometryOf(focusedTarget);
		if (geo == null) {
			return;
		}
		int inputH = MessagePopupLayout.REPLY_INPUT_HEIGHT;
		int inputY = Math.min(geo.y() + geo.totalHeight() + 2, this.height - inputH - 2);
		input = MultiLineEditBox.builder()
				.setX(geo.x() + 2)
				.setY(inputY)
				.setPlaceholder(Component.literal("Type a message…"))
				.setShowBackground(true)
				.setShowDecorations(false)
				.build(this.font, Math.max(40, geo.width() - 4), inputH, Component.literal("Message"));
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
		if (input != null && focusedTarget != null) {
			PanelGeometry geo = geometryOf(focusedTarget);
			if (geo != null) {
				int desired = desiredInputHeight(geo.width());
				input.setHeight(desired);
				input.setWidth(Math.max(40, geo.width() - 4));
				input.setX(geo.x() + 2);
				int inputY = Math.min(geo.y() + geo.totalHeight() + 2, this.height - desired - 2);
				input.setY(inputY);
			}
		}
		super.extractRenderState(graphics, mouseX, mouseY, delta);
		if (colorPopup != null) {
			colorPopup.render(graphics, this.font, mouseX, mouseY);
		}
	}

	private int desiredInputHeight(int boxWidth) {
		if (input == null) {
			return MessagePopupLayout.REPLY_INPUT_HEIGHT;
		}
		String value = input.getValue();
		int innerWidth = Math.max(8, boxWidth - 4 - 8);
		int lines = value.isEmpty() ? 1 : this.font.split(FormattedText.of(value), innerWidth).size();
		lines = Math.clamp(lines, 1, MAX_INPUT_LINES);
		return Math.max(MessagePopupLayout.REPLY_INPUT_HEIGHT, lines * this.font.lineHeight + 8);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (colorPopup != null) {
			if (colorPopup.mouseClicked(event)) {
				return true;
			}
			// Click landed outside the popup: close it (the click is absorbed).
			colorPopup.close();
			colorPopup = null;
			return true;
		}
		if (event.button() != 0) {
			return super.mouseClicked(event, doubleClick);
		}
		int mx = (int) event.x();
		int my = (int) event.y();

		List<PopOutPanel> panels = PopOutChatManager.panelsSnapshot();
		for (int i = panels.size() - 1; i >= 0; i--) {
			PopOutPanel panel = panels.get(i);
			PanelGeometry geo = PopOutChatManager.geometry(panel, this.width, this.height);
			if (geo == null) {
				continue;
			}
			if (PopOutChatOverlay.hitClose(geo, mx, my)) {
				PopOutChatManager.close(panel.target);
				if (focusedTarget != null && focusedTarget.equals(panel.target)) {
					focusedTarget = null;
				}
				if (!PopOutChatManager.hasPanels()) {
					closeScreen();
				} else {
					if (focusedTarget == null) {
						focusedTarget = PopOutChatManager.panelsSnapshot().getLast().target;
					}
					rebuildInput();
				}
				return true;
			}
			if (PopOutChatOverlay.hitReset(geo, mx, my)) {
				PopOutChatManager.resetSize(panel.target);
				if (panel.target.equals(focusedTarget)) {
					rebuildInput();
				}
				return true;
			}
			if (PopOutChatOverlay.hitSettings(geo, mx, my)) {
				openColorPopup(panel, geo);
				return true;
			}
			if (VoiceCallActions.showCallButton(panel.target) && PopOutChatOverlay.hitCall(geo, mx, my)) {
				VoiceCallActions.toggleFriendCall(panel.target);
				return true;
			}
			ResizeEdge edge = PopOutChatOverlay.hitResizeEdge(geo, mx, my);
			boolean inBody = mx >= geo.x() && mx < geo.x() + geo.width()
					&& my >= geo.y() && my < geo.y() + geo.totalHeight();
			if (edge != ResizeEdge.NONE || inBody) {
				focusedTarget = panel.target;
				DiscordFocusTracker.rememberPanel(focusedTarget);
				activeTarget = panel.target;
				if (edge != ResizeEdge.NONE) {
					resizing = true;
					resizeEdge = edge;
					resizeStartX = geo.x();
					resizeStartY = geo.y();
					resizeStartW = geo.width();
					resizeStartH = geo.totalHeight();
				} else {
					dragging = true;
					grabOffsetX = mx - geo.x();
					grabOffsetY = my - geo.y();
				}
				rebuildInput();
				return true;
			}
		}

		if (input != null) {
			boolean inInput = mx >= input.getX()
					&& mx < input.getX() + input.getWidth()
					&& my >= input.getY()
					&& my < input.getY() + input.getHeight();
			if (inInput) {
				return super.mouseClicked(event, doubleClick);
			}
		}
		closeScreen();
		return true;
	}

	private void openColorPopup(PopOutPanel panel, PanelGeometry geo) {
		colorPopup = new ConversationColorPopup(
				panel.target,
				"Color · " + panel.title,
				List.of(ConversationColors.Slot.POP_OUT)
		);
		colorPopup.setPosition(
				geo.x() + geo.width() - ConversationColorPopup.WIDTH,
				geo.y() + 16,
				this.width,
				this.height
		);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (colorPopup != null && colorPopup.mouseDragged(event)) {
			return true;
		}
		if (activeTarget == null || event.button() != 0) {
			return super.mouseDragged(event, dx, dy);
		}
		PopOutPanel panel = PopOutChatManager.panel(activeTarget);
		if (panel == null) {
			return true;
		}
		List<Rect> blockers = PopOutChatManager.blockerRects(panel, this.width, this.height);
		if (dragging) {
			int w = Math.max(PopOutChatManager.MIN_WIDTH, panel.width);
			int h = Math.max(PopOutChatManager.MIN_HEIGHT,
					panel.manualSize ? panel.height : PopOutChatManager.DEFAULT_HEIGHT);
			PanelGeometry geo = PopOutChatManager.geometry(panel, this.width, this.height);
			if (geo != null) {
				w = geo.width();
				h = geo.totalHeight();
			}
			int x = (int) event.x() - grabOffsetX;
			int y = (int) event.y() - grabOffsetY;
			int[] placed = PopOutChatManager.resolvePlacement(x, y, w, h, this.width, this.height, blockers);
			panel.normalizedX = MessagePopupLayout.normalizeX(this.width, placed[0], w);
			panel.normalizedY = MessagePopupLayout.normalizeY(this.height, placed[1], h);
			return true;
		}
		if (resizing) {
			applyResize(panel, (int) event.x(), (int) event.y(), blockers);
			return true;
		}
		return super.mouseDragged(event, dx, dy);
	}

	private void applyResize(PopOutPanel panel, int mouseX, int mouseY, List<Rect> blockers) {
		int x = resizeStartX;
		int y = resizeStartY;
		int w = resizeStartW;
		int h = resizeStartH;
		int minW = PopOutChatManager.MIN_WIDTH;
		int minH = PopOutChatManager.MIN_HEIGHT;

		switch (resizeEdge) {
			case LEFT, TOP_LEFT, BOTTOM_LEFT -> {
				int right = resizeStartX + resizeStartW;
				w = Math.max(minW, right - mouseX);
				x = right - w;
			}
			case RIGHT, TOP_RIGHT, BOTTOM_RIGHT -> w = Math.max(minW, mouseX - resizeStartX);
			default -> {
			}
		}
		switch (resizeEdge) {
			case TOP, TOP_LEFT, TOP_RIGHT -> {
				int bottom = resizeStartY + resizeStartH;
				h = Math.max(minH, bottom - mouseY);
				y = bottom - h;
			}
			case BOTTOM, BOTTOM_LEFT, BOTTOM_RIGHT -> h = Math.max(minH, mouseY - resizeStartY);
			default -> {
			}
		}

		w = Math.min(w, this.width);
		h = Math.min(h, this.height);
		x = MessagePopupLayout.clampX(this.width, x, w);
		y = MessagePopupLayout.clampY(this.height, y, h);

		if (PopOutChatManager.overlapsAny(x, y, w, h, blockers)) {
			return;
		}
		panel.manualSize = true;
		panel.width = PopOutChatManager.clampWidth(w);
		panel.height = Math.max(minH, h);
		panel.normalizedX = MessagePopupLayout.normalizeX(this.width, x, panel.width);
		panel.normalizedY = MessagePopupLayout.normalizeY(this.height, y, panel.height);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (colorPopup != null && colorPopup.mouseReleased(event)) {
			return true;
		}
		if (event.button() == 0 && (dragging || resizing) && activeTarget != null) {
			PopOutPanel panel = PopOutChatManager.panel(activeTarget);
			if (panel != null) {
				PopOutChatManager.setLayout(
						panel.target,
						panel.normalizedX,
						panel.normalizedY,
						panel.width,
						panel.height,
						panel.manualSize
				);
			}
			dragging = false;
			resizing = false;
			resizeEdge = ResizeEdge.NONE;
			activeTarget = null;
			rebuildInput();
			return true;
		}
		return super.mouseReleased(event);
	}

	/** True when the point is over the color popup, which must block panel hover. */
	public boolean blocksPanelHover(double mouseX, double mouseY) {
		return colorPopup != null && colorPopup.contains(mouseX, mouseY);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		if (colorPopup != null && colorPopup.charTyped(event)) {
			return true;
		}
		return super.charTyped(event);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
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
			closeScreen();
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
		DiscordNavHelper.Surface from = DiscordNavHelper.current(
				DiscordNavHelper.SurfaceKind.PANEL, focusedTarget, this.width, this.height);
		DiscordNavHelper.Surface next = DiscordNavHelper.nearest(
				from, direction, DiscordNavHelper.collect(this.width, this.height));
		if (next == null) {
			return true;
		}
		if (next.kind() == DiscordNavHelper.SurfaceKind.NOTIFICATION) {
			MessagePopupOverlay.focusConversation(next.target());
			DiscordFocusTracker.rememberNotification(next.target());
			this.minecraft.gui.setScreen(new MessageReplyScreen(parent, true));
			return true;
		}
		focusedTarget = next.target();
		DiscordFocusTracker.rememberPanel(focusedTarget);
		rebuildInput();
		return true;
	}

	private void sendCurrent() {
		if (focusedTarget == null) {
			closeScreen();
			return;
		}
		if (input == null) {
			return;
		}
		String text = input.getValue().trim();
		if (text.isEmpty()) {
			closeScreen();
			return;
		}
		DiscordSession session = DiscordBootstrap.getSession();
		long selfId = session != null ? session.getSelfUserId() : 0L;
		String selfName = session != null ? session.getSelfDisplayName() : "You";
		long tempId = -System.currentTimeMillis();
		ChatMessage pending = new ChatMessage(
				tempId,
				selfId,
				selfName,
				null,
				text,
				System.currentTimeMillis(),
				true,
				ChatMessage.SendState.PENDING,
				false
		);
		PopOutChatManager.appendSelf(focusedTarget, pending);
		DiscordFocusTracker.rememberPanel(focusedTarget);
		input.setValue("");
		if (session != null && session.isReady()) {
			ReplyTarget target = focusedTarget;
			session.sendReply(target, text, ok -> MinecraftExec(() -> {
				ChatMessage resolved = pending.withSendState(
						ok ? ChatMessage.SendState.SENT : ChatMessage.SendState.FAILED);
				PopOutChatManager.appendLive(target, resolved);
			}));
		} else {
			PopOutChatManager.appendLive(focusedTarget, pending.withSendState(ChatMessage.SendState.FAILED));
		}
	}

	private void MinecraftExec(Runnable runnable) {
		if (this.minecraft != null) {
			this.minecraft.execute(runnable);
		}
	}

	private PanelGeometry geometryOf(ReplyTarget target) {
		PopOutPanel panel = PopOutChatManager.panel(target);
		if (panel == null) {
			return null;
		}
		return PopOutChatManager.geometry(panel, this.width, this.height);
	}

	public void returnToParent() {
		closeScreen();
	}

	private void closeScreen() {
		if (closing) {
			return;
		}
		closing = true;
		if (colorPopup != null) {
			colorPopup.close();
			colorPopup = null;
		}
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
		closeScreen();
	}
}
