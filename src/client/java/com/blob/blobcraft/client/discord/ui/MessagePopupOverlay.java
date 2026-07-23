package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.config.BlobcraftConfig;
import com.blob.blobcraft.client.discord.ChatMessage;
import com.blob.blobcraft.client.discord.ConversationColors;
import com.blob.blobcraft.client.discord.DiscordAccessCache;
import com.blob.blobcraft.client.discord.DiscordAvatarCache;
import com.blob.blobcraft.client.discord.ReplyTarget;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

/**
 * HUD popup stack for incoming Discord DMs / linked-channel messages.
 * One conversation is focused (full size); others stack below at reduced scale.
 */
public final class MessagePopupOverlay {
	private static final Identifier ID = Identifier.fromNamespaceAndPath("blobcraft", "message_popup");
	private static final long DISPLAY_MILLIS = 6_000L;
	private static final long FADE_OUT_MILLIS = 500L;
	private static final float MIN_DRAW_ALPHA = 0.03f;
	private static final int MAX_STACK = 5;
	private static final float STACK_SCALE = 0.7f;
	private static final int STACK_GAP = 4;
	private static final int TIMER_ARGB = 0xFF66EEFF;
	private static final int TIMER_TRACK_ARGB = 0x55334455;
	private static final int MESSAGE_ARGB = 0xFFCCEEFF;
	private static final int SELF_MESSAGE_ARGB = 0xFFE8F8FF;
	private static final int OVERFLOW_ARGB = 0xFF888888;
	private static final int AUTHOR_ARGB = 0xFFFFFFFF;
	private static final int SELF_AUTHOR_ARGB = 0xFFFFFFAA;

	/** Focused conversation is always index 0. */
	private static final List<ActivePopup> STACK = new ArrayList<>();
	private static long lastFreezeSampleMillis;
	/** Current height of the inline reply input; drives the box's reply extension. */
	private static volatile int replyInputHeight = MessagePopupLayout.REPLY_INPUT_HEIGHT;

	private MessagePopupOverlay() {
	}

	/** Called by the reply screen when its input grows/shrinks with typed lines. */
	public static void setReplyInputHeight(int height) {
		replyInputHeight = Math.max(MessagePopupLayout.REPLY_INPUT_HEIGHT, height);
	}

	public static void register() {
		HudElementRegistry.addLast(ID, MessagePopupOverlay::extractRenderState);
	}

	public static boolean isActive() {
		pruneExpired(System.currentTimeMillis());
		return !STACK.isEmpty();
	}

	public static ReplyTarget replyTarget() {
		ActivePopup popup = focused();
		return popup == null ? null : popup.replyTarget;
	}

	private static ActivePopup focused() {
		pruneExpired(System.currentTimeMillis());
		return STACK.isEmpty() ? null : STACK.getFirst();
	}

	public static void focusConversation(ReplyTarget target) {
		if (target == null) {
			return;
		}
		for (int i = 0; i < STACK.size(); i++) {
			if (sameReplyTarget(STACK.get(i).replyTarget, target)) {
				if (i != 0) {
					ActivePopup moved = STACK.remove(i);
					STACK.addFirst(moved);
				}
				return;
			}
		}
	}

	/** Cycles the focused notification up (-1) or down (+1) within the stack. */
	public static boolean cycleFocus(int delta) {
		pruneExpired(System.currentTimeMillis());
		if (STACK.size() < 2 || delta == 0) {
			return false;
		}
		if (delta > 0) {
			ActivePopup first = STACK.removeFirst();
			STACK.add(first);
		} else {
			ActivePopup last = STACK.removeLast();
			STACK.addFirst(last);
		}
		ActivePopup focused = focused();
		if (focused != null) {
			DiscordFocusTracker.rememberNotification(focused.replyTarget);
		}
		return true;
	}

	public static PopupGeometry geometry(int guiWidth, int guiHeight) {
		List<PopupGeometry> geos = stackGeometries(guiWidth, guiHeight);
		return geos.isEmpty() ? null : geos.getFirst();
	}

	public static List<PopupGeometry> stackGeometries(int guiWidth, int guiHeight) {
		pruneExpired(System.currentTimeMillis());
		List<PopupGeometry> result = new ArrayList<>();
		if (STACK.isEmpty()) {
			return result;
		}
		long now = System.currentTimeMillis();
		float userScale = MessagePopupLayout.configuredScale();
		int focusedScreenW = Math.round(MessagePopupLayout.configuredBoxWidth() * userScale);
		int cursorY = -1;
		for (int i = 0; i < STACK.size(); i++) {
			ActivePopup popup = STACK.get(i);
			boolean focused = i == 0;
			float stackScale = focused ? 1f : STACK_SCALE;
			int boxWidth = Math.max(MessagePopupLayout.MIN_BOX_WIDTH,
					Math.round(MessagePopupLayout.configuredBoxWidth() * stackScale));
			int screenW = Math.round(boxWidth * userScale);
			FittedLayout fitted = fitPopupToScreen(popup, guiWidth, guiHeight, now, boxWidth, focused, userScale);
			int layoutContentHeight = fitted.contentHeight();
			int contentScreen = Math.round(layoutContentHeight * userScale);
			int reply = focused ? popup.replyExtension(now) : 0;
			int totalHeight = Math.min(guiHeight, contentScreen + reply);
			int x = MessagePopupLayout.configPixelX(guiWidth);
			// Center stacked (smaller) boxes on the same X as the focused one.
			x += (focusedScreenW - screenW) / 2;
			int y;
			if (focused) {
				y = fitted.y();
				cursorY = y + totalHeight + STACK_GAP;
			} else {
				if (cursorY < 0) {
					cursorY = fitted.y() + totalHeight + STACK_GAP;
				}
				y = cursorY;
				if (y + totalHeight > guiHeight) {
					// Prefer stacking above the focused popup when bottom overflows.
					int focusedBottom = result.isEmpty() ? fitted.y() : result.getFirst().y();
					y = Math.max(0, focusedBottom - STACK_GAP - totalHeight);
					for (PopupGeometry existing : result) {
						if (existing != result.getFirst()
								&& PopOutChatManager.intersects(
								x, y, screenW, totalHeight,
								existing.x(), existing.y(), existing.width(), existing.totalHeight())) {
							y = Math.max(0, existing.y() - STACK_GAP - totalHeight);
						}
					}
				}
				cursorY = y + totalHeight + STACK_GAP;
			}
			y = MessagePopupLayout.clampY(guiHeight, y, totalHeight);
			popup.effectiveVisibleLimit = fitted.visibleLimit();
			result.add(new PopupGeometry(x, y, screenW, contentScreen, totalHeight,
					boxWidth, layoutContentHeight, userScale, popup.replyTarget));
		}
		// Ease drawn positions toward the layout targets so stack reshuffles glide.
		for (int i = 0; i < result.size() && i < STACK.size(); i++) {
			result.set(i, STACK.get(i).smoothTowards(result.get(i), now));
		}
		return result;
	}

	/**
	 * Converts the focused timed popup into a persistent pop-out panel.
	 * @return true if a panel was created or already existed
	 */
	public static boolean convertActiveToPopOut() {
		ActivePopup popup = focused();
		if (popup == null || popup.replyTarget == null || !popup.replyTarget.isValid()) {
			return false;
		}
		List<ChatMessage> seed = new ArrayList<>();
		for (MessageEntry entry : popup.messages) {
			seed.add(new ChatMessage(
					0L,
					entry.authorId(),
					entry.authorName(),
					null,
					entry.text(),
					entry.spawnedAtMillis(),
					entry.self(),
					ChatMessage.SendState.SENT,
					false
			));
		}
		boolean opened = PopOutChatManager.open(
				popup.replyTarget,
				popup.username,
				popup.isLobbyConversation() ? 0L : popup.userId,
				seed
		);
		if (opened) {
			STACK.remove(popup);
		}
		return opened;
	}

	public static boolean hitPinButton(int guiWidth, int guiHeight, double mouseX, double mouseY) {
		PopupGeometry geo = geometry(guiWidth, guiHeight);
		if (geo == null) {
			return false;
		}
		// The pin glyph is drawn in logical space under the popup's scale transform;
		// map its rect back to screen coordinates for the hit test.
		float s = geo.scale();
		float size = 10 * s;
		float x = geo.x() + (geo.layoutWidth() - MessagePopupLayout.PADDING - 10) * s;
		float y = geo.y() + 4 * s;
		return mouseX >= x - 2 && mouseX < x + size + 2 && mouseY >= y - 2 && mouseY < y + size + 2;
	}

	public static boolean hitCallButton(int guiWidth, int guiHeight, double mouseX, double mouseY) {
		ActivePopup popup = focused();
		if (popup == null || !VoiceCallActions.showCallButton(popup.replyTarget)) {
			return false;
		}
		PopupGeometry geo = geometry(guiWidth, guiHeight);
		if (geo == null) {
			return false;
		}
		float s = geo.scale();
		float size = 10 * s;
		float x = geo.x() + (geo.layoutWidth() - MessagePopupLayout.PADDING - 24) * s;
		float y = geo.y() + 4 * s;
		return mouseX >= x - 2 && mouseX < x + size + 2 && mouseY >= y - 2 && mouseY < y + size + 2;
	}

	public static void beginReply(boolean conversation) {
		Minecraft.getInstance().execute(() -> {
			ActivePopup popup = focused();
			if (popup == null) {
				return;
			}
			// Only one popup can be in a reply session; clear leftovers from focus cycling.
			for (ActivePopup other : STACK) {
				if (other != popup) {
					other.replying = false;
				}
			}
			long now = System.currentTimeMillis();
			boolean wasExiting = !popup.pinned && !popup.replying && now >= popup.expiresAtMillis;
			if (wasExiting
					&& popup.dismissal == MessagePopupLayout.DismissalStyle.SLIDE
					&& popup.animationEnabled
					&& popup.slideMillis > 0L) {
				float exitProgress = popup.exitProgress(now);
				popup.groupSpawnedAtMillis = now - Math.round((1f - exitProgress) * popup.slideMillis);
			}
			if (now >= popup.expiresAtMillis) {
				popup.expiresAtMillis = now + DISPLAY_MILLIS;
			}
			replyInputHeight = MessagePopupLayout.REPLY_INPUT_HEIGHT;
			popup.replying = true;
			popup.conversationMode = conversation;
			popup.pinned = conversation;
			lastFreezeSampleMillis = now;
			DiscordFocusTracker.rememberNotification(popup.replyTarget);
		});
	}

	/**
	 * @param sentAny     true if at least one message was sent during this reply session
	 * @param resetTimer  true to restart the normal 6s timer (click-outside); false uses
	 *                    show-time-after-response when {@code sentAny}, or leaves conversation pinned
	 */
	public static void endReply(boolean sentAny, boolean resetTimer) {
		Minecraft.getInstance().execute(() -> {
			// Prefer the popup that was actually in the reply session; the stack may have
			// been reordered by an incoming message while the reply box was open.
			ActivePopup popup = null;
			for (ActivePopup candidate : STACK) {
				if (candidate.replying) {
					popup = candidate;
					break;
				}
			}
			for (ActivePopup other : STACK) {
				other.replying = false;
			}
			if (popup == null) {
				popup = focused();
			}
			if (popup == null) {
				return;
			}
			long now = System.currentTimeMillis();
			if (popup.conversationMode) {
				popup.pinned = true;
				return;
			}
			popup.pinned = false;
			if (resetTimer) {
				popup.expiresAtMillis = now + DISPLAY_MILLIS;
			} else if (sentAny || popup.replied) {
				float seconds = Math.clamp(BlobcraftConfig.get().messagePopupShowTimeAfterResponseSeconds, 1f, 120f);
				popup.expiresAtMillis = now + Math.round(seconds * 1000f);
			} else {
				popup.expiresAtMillis = now + DISPLAY_MILLIS;
			}
		});
	}

	public static void appendSelfMessage(long selfId, String selfName, String message) {
		String safeName = selfName == null || selfName.isBlank() ? "You" : selfName;
		String safeMessage = message == null ? "" : message;
		Minecraft.getInstance().execute(() -> {
			ActivePopup popup = focused();
			if (popup == null) {
				return;
			}
			long now = System.currentTimeMillis();
			popup.appendEntry(new MessageEntry(safeMessage, now, selfId, safeName, true), now);
			popup.replied = true;
			// A response resets the timer to the full configured after-response window.
			if (!popup.pinned) {
				float seconds = Math.clamp(
						BlobcraftConfig.get().messagePopupShowTimeAfterResponseSeconds, 1f, 120f);
				popup.expiresAtMillis = now + MessagePopupLayout.APPEND_ANIM_MILLIS
						+ Math.round(seconds * 1000f);
			}
			DiscordFocusTracker.rememberNotification(popup.replyTarget);
		});
	}

	public static void dismissWithAnimation() {
		Minecraft.getInstance().execute(() -> {
			ActivePopup popup = focused();
			if (popup == null) {
				return;
			}
			long now = System.currentTimeMillis();
			if (!popup.pinned && !popup.replying && now >= popup.expiresAtMillis) {
				return;
			}
			popup.pinned = false;
			popup.conversationMode = false;
			popup.replying = false;
			popup.expiresAtMillis = now;
		});
	}

	/**
	 * Shows or appends to the popup for an incoming message.
	 * Must be callable from the Discord callback thread — hops to the render thread.
	 */
	public static void show(long userId, String username, String message, ReplyTarget replyTarget) {
		String safeName = username == null || username.isBlank() ? "Discord user" : username;
		String safeMessage = message == null ? "" : message;
		// Channel messages headline the server · #channel identity, like the chat hub does.
		final String headerName = replyTarget != null && replyTarget.kind() == ReplyTarget.Kind.LOBBY
				? DiscordAccessCache.channelTitleForLobby(replyTarget.id()).orElse("Discord channel")
				: safeName;
		BlobcraftConfig config = BlobcraftConfig.get();
		final long slideMs = config.messagePopupAnimationEnabled
				? Math.round(Math.clamp(config.messagePopupSlideInSeconds, 0.1f, 10f) * 1000f)
				: 0L;
		final MessagePopupLayout.MessageAppearance appearance =
				MessagePopupLayout.parseMessageAppearance(config.messagePopupMessageAppearance);
		final MessagePopupLayout.DismissalStyle dismissal =
				MessagePopupLayout.parseDismissalStyle(config.messagePopupDismissalStyle);
		final int visibleLimit = MessagePopupLayout.clampVisibleMessageLimit(config.messagePopupVisibleMessageLimit);
		final AnimationStyle style = "linear".equalsIgnoreCase(config.messagePopupAnimationStyle)
				? AnimationStyle.LINEAR
				: AnimationStyle.SMOOTH;
		final MessagePopupLayout.Edge entryEdge = MessagePopupLayout.parseEdge(config.messagePopupEntryEdge);
		final boolean animationEnabled = config.messagePopupAnimationEnabled;
		final ReplyTarget target = replyTarget;

		Minecraft.getInstance().execute(() -> {
			long now = System.currentTimeMillis();
			pruneExpired(now);
			boolean anyReplying = STACK.stream().anyMatch(p -> p.replying);

			for (ActivePopup existing : STACK) {
				if (sameReplyTarget(existing.replyTarget, target)
						&& (existing.pinned || now < existing.removalAtMillis())) {
					existing.appendEntry(new MessageEntry(safeMessage, now, userId, safeName, false), now);
					if (target != null) {
						existing.replyTarget = target;
					}
					// Don't steal focus while the user is mid-reply to another conversation.
					if (!anyReplying || existing.replying) {
						focusConversation(existing.replyTarget);
					}
					return;
				}
			}

			ActivePopup popup = new ActivePopup(
					userId,
					headerName,
					target,
					now,
					slideMs,
					animationEnabled,
					style,
					entryEdge,
					appearance,
					dismissal,
					visibleLimit
			);
			popup.messages.add(new MessageEntry(safeMessage, now, userId, safeName, false));
			popup.heightAnimFrom = popup.targetHeight();
			popup.expiresAtMillis = now + (animationEnabled ? slideMs : 0L) + DISPLAY_MILLIS;

			if (STACK.size() >= MAX_STACK) {
				evictOldestNonFocused();
			}
			if (anyReplying) {
				STACK.add(popup);
			} else {
				STACK.addFirst(popup);
			}
		});
	}

	/** Backward-compatible overload without an explicit reply target (treated as DM). */
	public static void show(long userId, String username, String message) {
		show(userId, username, message, ReplyTarget.dm(userId));
	}

	private static boolean sameReplyTarget(ReplyTarget a, ReplyTarget b) {
		if (a == null || b == null) {
			return a == b;
		}
		return a.kind() == b.kind() && a.id() == b.id();
	}

	private static void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		if (DiscordOverlayRenderer.shouldDeferHud()) {
			return;
		}
		renderAll(graphics, -1, -1);
	}

	/** Draws the full notification stack (used by HUD and by {@link DiscordOverlayRenderer}). */
	public static void renderAll(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		// Reply sessions only exist while the reply screen is open; heal any stuck flags
		// so expired popups prune normally and new messages take focus again.
		if (!(Minecraft.getInstance().gui.screen() instanceof MessageReplyScreen)) {
			for (ActivePopup popup : STACK) {
				popup.replying = false;
			}
		}
		pruneExpired(System.currentTimeMillis());
		if (STACK.isEmpty()) {
			return;
		}
		long now = System.currentTimeMillis();
		ActivePopup focused = focused();
		if (focused != null && focused.replying) {
			if (lastFreezeSampleMillis > 0L && now > lastFreezeSampleMillis) {
				focused.expiresAtMillis += (now - lastFreezeSampleMillis);
			}
			lastFreezeSampleMillis = now;
		} else {
			lastFreezeSampleMillis = 0L;
		}

		List<PopupGeometry> geos = stackGeometries(graphics.guiWidth(), graphics.guiHeight());
		Font font = Minecraft.getInstance().font;
		for (int i = 0; i < STACK.size() && i < geos.size(); i++) {
			drawOnePopup(graphics, font, STACK.get(i), geos.get(i), now, i == 0);
		}
	}

	private static void pruneExpired(long now) {
		STACK.removeIf(popup -> !popup.pinned && !popup.replying && now >= popup.removalAtMillis());
	}

	private static void evictOldestNonFocused() {
		if (STACK.size() < 2) {
			STACK.removeLast();
			return;
		}
		int oldest = 1;
		long oldestSpawn = STACK.get(1).groupSpawnedAtMillis;
		for (int i = 2; i < STACK.size(); i++) {
			if (STACK.get(i).groupSpawnedAtMillis < oldestSpawn && !STACK.get(i).replying) {
				oldest = i;
				oldestSpawn = STACK.get(i).groupSpawnedAtMillis;
			}
		}
		STACK.remove(oldest);
	}

	private static void drawOnePopup(
			GuiGraphicsExtractor graphics,
			Font font,
			ActivePopup popup,
			PopupGeometry geo,
			long now,
			boolean focused
	) {
		// Screen-space footprint for the box, animations, and scissor anchoring.
		int screenW = geo.width();
		int stackHeight = geo.totalHeight();
		// Logical interior layout, drawn under a scale transform.
		int boxWidth = geo.layoutWidth();
		int contentHeight = geo.layoutContentHeight();
		float scale = geo.scale();
		int endX = geo.x();
		int endY = geo.y();
		int x = endX;
		int y = endY;
		float globalAlpha = focused ? 1f : 0.85f;
		boolean slidingIn = false;
		if (focused && popup.animationEnabled && popup.slideMillis > 0L) {
			long elapsed = now - popup.groupSpawnedAtMillis;
			if (elapsed < popup.slideMillis) {
				slidingIn = true;
				float t = elapsed / (float) popup.slideMillis;
				float eased = popup.style == AnimationStyle.LINEAR ? t : easeOutCubic(t);
				int[] start = offscreenPoint(
						graphics.guiWidth(), graphics.guiHeight(),
						popup.entryEdge, endX, endY, screenW, stackHeight);
				x = Math.round(lerp(start[0], endX, eased));
				y = Math.round(lerp(start[1], endY, eased));
			}
		}
		if (!popup.pinned && now >= popup.expiresAtMillis) {
			float exitProgress = popup.exitProgress(now);
			if (popup.dismissal == MessagePopupLayout.DismissalStyle.FADE) {
				globalAlpha *= 1f - exitProgress;
			} else if (popup.dismissal == MessagePopupLayout.DismissalStyle.SLIDE) {
				int[] exit = offscreenPoint(
						graphics.guiWidth(), graphics.guiHeight(),
						popup.entryEdge, endX, endY, screenW, stackHeight);
				float reversePath = popup.style == AnimationStyle.LINEAR
						? 1f - exitProgress
						: easeOutCubic(1f - exitProgress);
				x = Math.round(lerp(exit[0], endX, reversePath));
				y = Math.round(lerp(exit[1], endY, reversePath));
			}
		}

		boolean highlight = focused && (popup.replying
				|| Minecraft.getInstance().gui.screen() instanceof MessageReplyScreen);
		int boxRgb = ConversationColors.color(popup.replyTarget, ConversationColors.Slot.NOTIFICATION)
				.orElse(MessagePopupLayout.parseRgb(BlobcraftConfig.get().messagePopupColor));
		MessagePopupLayout.drawHolographicBox(
				graphics, x, y, screenW, stackHeight, highlight, globalAlpha, boxRgb);

		// Interior (avatar, header, messages, timer) is laid out in logical units and
		// drawn under a uniform scale anchored at the popup's top-left corner.
		var pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(x, y);
		pose.scale(scale, scale);
		pose.translate(-x, -y);

		int avatarSize = focused ? MessagePopupLayout.AVATAR_SIZE
				: Math.max(12, Math.round(MessagePopupLayout.AVATAR_SIZE * STACK_SCALE));
		int avatarX = x + MessagePopupLayout.PADDING;
		int avatarY = y + MessagePopupLayout.PADDING;
		if (popup.isLobbyConversation()) {
			drawServerBadge(graphics, font, popup.username, avatarX, avatarY, avatarSize, globalAlpha, boxRgb);
		} else {
			drawAvatar(graphics, popup.userId, popup.username, avatarX, avatarY, avatarSize, globalAlpha);
		}

		int textX = avatarX + avatarSize + 4;
		boolean showPin = focused && (Minecraft.getInstance().gui.screen() instanceof MessageReplyScreen
				|| popup.replying);
		boolean showCall = showPin && VoiceCallActions.showCallButton(popup.replyTarget);
		int pinReserve = (showPin ? 14 : 0) + (showCall ? 14 : 0);
		int textMaxWidth = x + boxWidth - MessagePopupLayout.PADDING - textX - pinReserve;
		String nameLine = ellipsize(font, popup.username, textMaxWidth);
		graphics.text(font, nameLine, textX, y + 6, withAlphaArgb(0xFFFFFFFF, globalAlpha), true);
		if (showPin) {
			int pinX = x + boxWidth - MessagePopupLayout.PADDING - 8;
			graphics.text(font, "P", pinX, y + 4, withAlphaArgb(0xFFFFEE88, globalAlpha), true);
		}
		if (showCall) {
			int callX = x + boxWidth - MessagePopupLayout.PADDING - 22;
			int callColor = VoiceCallActions.callColor(popup.replyTarget, false);
			graphics.text(font, VoiceCallActions.callGlyph(popup.replyTarget), callX, y + 4,
					withAlphaArgb(callColor, globalAlpha), true);
		}

		int contentTop = y + MessagePopupLayout.PADDING + MessagePopupLayout.HEADER_HEIGHT + MessagePopupLayout.CONTENT_GAP;
		int contentBottom = y + contentHeight - MessagePopupLayout.PADDING - MessagePopupLayout.TIMER_BAR_HEIGHT - 1;
		graphics.enableScissor(x + 1, contentTop, x + boxWidth - 1, contentBottom);
		drawMessageRows(graphics, font, popup, now, textX, textMaxWidth, contentTop, contentBottom,
				globalAlpha, boxWidth);
		graphics.disableScissor();

		int barY = y + contentHeight - MessagePopupLayout.TIMER_BAR_HEIGHT - 1;
		int barLeft = x + 1;
		int barRight = x + boxWidth - 1;
		int barWidth = barRight - barLeft;
		graphics.fill(barLeft, barY, barRight, barY + MessagePopupLayout.TIMER_BAR_HEIGHT,
				withAlphaArgb(TIMER_TRACK_ARGB, globalAlpha));
		float timerFraction = timerFraction(popup, now, slidingIn);
		int filled = Math.max(0, Math.round(barWidth * timerFraction));
		if (filled > 0) {
			graphics.fill(barLeft, barY, barLeft + filled, barY + MessagePopupLayout.TIMER_BAR_HEIGHT,
					withAlphaArgb(TIMER_ARGB, globalAlpha));
		}

		pose.popMatrix();
	}

	/**
	 * Off-screen point just beyond the entry edge, aligned with the popup's resting
	 * position on the other axis, so slide-in/out travels perpendicular to the edge
	 * (no diagonal drift) and each popup's animation pivots at its own spot.
	 */
	private static int[] offscreenPoint(
			int guiWidth,
			int guiHeight,
			MessagePopupLayout.Edge edge,
			int endX,
			int endY,
			int boxWidth,
			int boxHeight
	) {
		return switch (edge) {
			case LEFT -> new int[]{-boxWidth, endY};
			case RIGHT -> new int[]{guiWidth, endY};
			case TOP -> new int[]{endX, -boxHeight};
			case BOTTOM -> new int[]{endX, guiHeight};
		};
	}

	/**
	 * Chooses a visible-message count and top Y so the popup stays fully on-screen.
	 * Prefers growing downward from the configured center; grows upward when needed;
	 * finally reduces visible messages and shows an overflow label.
	 */
	private static FittedLayout fitPopupToScreen(
			ActivePopup popup,
			int guiWidth,
			int guiHeight,
			long now,
			int boxWidth,
			boolean focused,
			float scale
	) {
		int reply = focused ? popup.replyExtension(now) : 0;
		int preferredLimit = popup.visibleLimit;
		Font font = Minecraft.getInstance().font;

		// Convert entries to ChatMessage for the shared fitter.
		List<ChatMessage> asChat = new ArrayList<>(popup.messages.size());
		for (MessageEntry entry : popup.messages) {
			asChat.add(new ChatMessage(
					0L, entry.authorId(), entry.authorName(), null, entry.text(),
					entry.spawnedAtMillis(), entry.self()));
		}

		// Content is laid out in logical units then drawn scaled; the reply input is a
		// real (unscaled) widget, so its height is converted into the logical budget.
		int chrome = MessagePopupLayout.PADDING + MessagePopupLayout.HEADER_HEIGHT
				+ MessagePopupLayout.CONTENT_GAP + MessagePopupLayout.PADDING
				+ MessagePopupLayout.TIMER_BAR_HEIGHT + 1;
		int logicalGuiHeight = Math.max(chrome + MessagePopupLayout.MESSAGE_ROW_HEIGHT,
				(int) Math.floor(guiHeight / scale));
		int logicalReply = (int) Math.ceil(reply / scale);
		int maxContent = Math.max(MessagePopupLayout.MESSAGE_ROW_HEIGHT,
				logicalGuiHeight - chrome - logicalReply);

		if (!focused) {
			preferredLimit = Math.min(preferredLimit, 2);
		}
		MessagePopupLayout.FitResult fit = MessagePopupLayout.fitMessages(
				font, asChat, boxWidth, maxContent, preferredLimit);
		int contentHeight = MessagePopupLayout.boxHeight(
				countWrappedLines(font, popup.messages, popup.messages.size() - fit.visibleMessages(),
						popup.messages.size(), boxWidth),
				countAuthorHeaders(popup.messages,
						popup.messages.size() - fit.visibleMessages(),
						popup.messages.size()),
				fit.hiddenMessages() > 0
		);

		int screenContent = Math.round(contentHeight * scale);
		int totalHeight = Math.min(guiHeight, screenContent + reply);
		float scaledDefaultH = MessagePopupLayout.BOX_HEIGHT * scale;
		float centerY = MessagePopupLayout.configPixelY(guiHeight) + scaledDefaultH * 0.5f;
		int growDownTop = Math.round(centerY - scaledDefaultH * 0.5f);
		int y;
		if (growDownTop + totalHeight <= guiHeight && growDownTop >= 0) {
			y = growDownTop;
		} else if (centerY + totalHeight * 0.5f <= guiHeight) {
			y = MessagePopupLayout.clampY(guiHeight, Math.round(centerY - totalHeight * 0.5f), totalHeight);
		} else {
			y = MessagePopupLayout.clampY(guiHeight, guiHeight - totalHeight, totalHeight);
		}
		int availableTotal = guiHeight - y;
		if (screenContent + reply > availableTotal) {
			int availableContent = Math.max(
					MessagePopupLayout.MESSAGE_ROW_HEIGHT,
					(int) Math.floor((availableTotal - reply) / scale) - chrome
							+ MessagePopupLayout.PADDING + MessagePopupLayout.TIMER_BAR_HEIGHT + 1);
			fit = MessagePopupLayout.fitMessages(font, asChat, boxWidth, availableContent, preferredLimit);
			contentHeight = MessagePopupLayout.boxHeight(
					countWrappedLines(font, popup.messages, popup.messages.size() - fit.visibleMessages(),
							popup.messages.size(), boxWidth),
					countAuthorHeaders(popup.messages,
							popup.messages.size() - fit.visibleMessages(),
							popup.messages.size()),
					fit.hiddenMessages() > 0
			);
			y = MessagePopupLayout.clampY(guiHeight, y,
					Math.round(contentHeight * scale) + reply);
		}
		return new FittedLayout(y, contentHeight, Math.max(1, fit.visibleMessages()));
	}

	private static int countWrappedLines(
			Font font,
			List<MessageEntry> messages,
			int startIndex,
			int endIndex,
			int boxWidth
	) {
		int wrapWidth = MessagePopupLayout.messageWrapWidth(boxWidth);
		int lines = 0;
		for (int i = Math.max(0, startIndex); i < endIndex; i++) {
			lines += MessagePopupLayout.wrapMessage(font, messages.get(i).text(), wrapWidth).size();
		}
		return lines;
	}

	private static void drawMessageRows(
			GuiGraphicsExtractor graphics,
			Font font,
			ActivePopup popup,
			long now,
			int textX,
			int textMaxWidth,
			int contentTop,
			int contentBottom,
			float globalAlpha,
			int boxWidth
	) {
		int total = popup.messages.size();
		int limit = popup.effectiveVisibleLimit > 0 ? popup.effectiveVisibleLimit : popup.visibleLimit;
		int hidden = Math.max(0, total - limit);
		boolean showOverflow = hidden > 0;
		int visibleCount = Math.min(total, limit);

		float appendProgress = popup.appendProgress(now);
		float eased = easeOutCubic(appendProgress);
		boolean appending = appendProgress < 1f && total > 1;
		MessagePopupLayout.MessageAppearance appearance = popup.appearance;

		int prevTotal = Math.max(0, total - 1);
		int prevHidden = Math.max(0, prevTotal - limit);
		boolean prevHadOverflow = prevHidden > 0;
		boolean overflowJustAppeared = showOverflow && !prevHadOverflow && appending;

		int baseY = contentTop;
		if (showOverflow) {
			float overflowAlpha = 1f;
			if (overflowJustAppeared) {
				overflowAlpha = switch (appearance) {
					case APPEAR -> 1f;
					case FADE, SLIDE_BOTTOM -> eased;
				};
			}
			if (overflowAlpha > MIN_DRAW_ALPHA) {
				int color = withAlphaArgb(OVERFLOW_ARGB, overflowAlpha * globalAlpha);
				String label = ellipsize(font, MessagePopupLayout.overflowLabel(hidden), textMaxWidth);
				int overflowY = baseY;
				if (overflowJustAppeared && appearance == MessagePopupLayout.MessageAppearance.SLIDE_BOTTOM) {
					overflowY = Math.round(lerp(baseY - MessagePopupLayout.OVERFLOW_ROW_HEIGHT, baseY, eased));
				}
				graphics.text(font, label, textX, overflowY, color, true);
			}
			baseY += MessagePopupLayout.OVERFLOW_ROW_HEIGHT;
		}

		float regionTop = baseY;
		float regionBottom = contentBottom;

		List<FlatLine> lines = buildFlatLines(font, popup.messages, total - visibleCount, total, boxWidth);

		// The newest message block (its wrapped lines plus a new author header, if any)
		// slides in as one unit; older rows shift up by the height it adds.
		int newestBlockHeight = 0;
		int newestBlockTop = contentBottom;
		for (FlatLine line : lines) {
			if (line.messageIndex() == total - 1) {
				newestBlockHeight += line.authorHeader()
						? MessagePopupLayout.AUTHOR_ROW_HEIGHT
						: MessagePopupLayout.MESSAGE_ROW_HEIGHT;
				newestBlockTop = Math.min(newestBlockTop, baseY + line.offsetY());
			}
		}
		int slideOffset = 0;
		if (appending && appearance == MessagePopupLayout.MessageAppearance.SLIDE_BOTTOM) {
			slideOffset = Math.round(newestBlockHeight * (1f - eased));
		}

		for (FlatLine line : lines) {
			boolean newestBlock = line.messageIndex() == total - 1;
			float appearanceAlpha = 1f;
			int rowY = baseY + line.offsetY();

			if (appending && newestBlock) {
				switch (appearance) {
					case APPEAR -> {
					}
					case FADE -> appearanceAlpha = eased;
					case SLIDE_BOTTOM -> rowY = Math.round(rowY + (contentBottom - newestBlockTop) * (1f - eased));
				}
			} else if (appending && appearance == MessagePopupLayout.MessageAppearance.SLIDE_BOTTOM) {
				rowY += slideOffset;
			}

			float rowHeight = line.authorHeader()
					? MessagePopupLayout.AUTHOR_ROW_HEIGHT
					: MessagePopupLayout.MESSAGE_ROW_HEIGHT;
			float maskAlpha = MessagePopupLayout.edgeMaskAlpha(rowY, rowHeight, regionTop, regionBottom);
			float rowAlpha = appearanceAlpha * maskAlpha;
			if (rowAlpha <= MIN_DRAW_ALPHA) {
				continue;
			}
			if (rowY + rowHeight < contentTop - 2 || rowY > contentBottom + 2) {
				continue;
			}

			if (line.authorHeader()) {
				drawAuthorHeader(graphics, font, line, textX, textMaxWidth, rowY, rowAlpha * globalAlpha);
			} else {
				int color = withAlphaArgb(line.self() ? SELF_MESSAGE_ARGB : MESSAGE_ARGB, rowAlpha * globalAlpha);
				graphics.text(font, line.text(), textX, rowY, color, true);
			}
		}

		if (appending && prevTotal >= limit && appearance != MessagePopupLayout.MessageAppearance.APPEAR) {
			int outgoingIndex = prevTotal - limit;
			if (outgoingIndex >= 0 && outgoingIndex < total - 1) {
				MessageEntry outgoing = popup.messages.get(outgoingIndex);
				List<String> outLines = MessagePopupLayout.wrapMessage(
						font, outgoing.text(), MessagePopupLayout.messageWrapWidth(boxWidth));
				float appearanceAlpha = appearance == MessagePopupLayout.MessageAppearance.FADE ? (1f - eased) : 1f;
				int blockHeight = outLines.size() * MessagePopupLayout.MESSAGE_ROW_HEIGHT;
				int outTop = baseY;
				if (appearance == MessagePopupLayout.MessageAppearance.SLIDE_BOTTOM) {
					outTop = Math.round(lerp(baseY, baseY - blockHeight, eased));
				}
				int outColor = outgoing.self() ? SELF_MESSAGE_ARGB : MESSAGE_ARGB;
				for (int li = 0; li < outLines.size(); li++) {
					int rowY = outTop + li * MessagePopupLayout.MESSAGE_ROW_HEIGHT;
					float maskAlpha = MessagePopupLayout.edgeMaskAlpha(
							rowY, MessagePopupLayout.MESSAGE_ROW_HEIGHT, regionTop, regionBottom);
					float outAlpha = appearanceAlpha * maskAlpha;
					if (outAlpha > MIN_DRAW_ALPHA) {
						graphics.text(font, outLines.get(li), textX, rowY,
								withAlphaArgb(outColor, outAlpha * globalAlpha), true);
					}
				}
			}
		}
	}

	private static List<FlatLine> buildFlatLines(
			Font font,
			List<MessageEntry> messages,
			int startIndex,
			int endIndex,
			int boxWidth
	) {
		List<FlatLine> lines = new ArrayList<>();
		long previousAuthor = Long.MIN_VALUE;
		int offsetY = 0;
		int wrapWidth = MessagePopupLayout.messageWrapWidth(boxWidth);
		for (int i = startIndex; i < endIndex; i++) {
			MessageEntry entry = messages.get(i);
			if (entry.authorId() != previousAuthor) {
				lines.add(new FlatLine(true, "", entry.authorId(), entry.authorName(),
						entry.self(), i, offsetY));
				offsetY += MessagePopupLayout.AUTHOR_ROW_HEIGHT;
				previousAuthor = entry.authorId();
			}
			for (String lineText : MessagePopupLayout.wrapMessage(font, entry.text(), wrapWidth)) {
				lines.add(new FlatLine(false, lineText, entry.authorId(), entry.authorName(),
						entry.self(), i, offsetY));
				offsetY += MessagePopupLayout.MESSAGE_ROW_HEIGHT;
			}
		}
		return lines;
	}

	private static int countAuthorHeaders(List<MessageEntry> messages, int startIndex, int endIndex) {
		int count = 0;
		long previousAuthor = Long.MIN_VALUE;
		for (int i = startIndex; i < endIndex; i++) {
			MessageEntry entry = messages.get(i);
			if (entry.authorId() != previousAuthor) {
				count++;
				previousAuthor = entry.authorId();
			}
		}
		return count;
	}

	private static void drawAuthorHeader(
			GuiGraphicsExtractor graphics,
			Font font,
			FlatLine line,
			int textX,
			int textMaxWidth,
			int rowY,
			float alpha
	) {
		int avatarSize = MessagePopupLayout.AUTHOR_AVATAR_SIZE;
		drawAvatar(graphics, line.authorId(), line.authorName(), textX, rowY + 1, avatarSize, alpha);
		int nameX = textX + avatarSize + 3;
		int nameMax = Math.max(0, textMaxWidth - avatarSize - 3);
		String name = ellipsize(font, "§l" + line.authorName(), nameMax);
		int color = withAlphaArgb(line.self() ? SELF_AUTHOR_ARGB : AUTHOR_ARGB, alpha);
		graphics.text(font, name, nameX, rowY + 1, color, true);
	}

	/** Letter-tile server icon, matching the chat hub's server list style. */
	private static void drawServerBadge(
			GuiGraphicsExtractor graphics,
			Font font,
			String name,
			int x,
			int y,
			int size,
			float alpha,
			int baseRgb
	) {
		int rgb = MessagePopupLayout.lighten(baseRgb, 0.1f);
		graphics.fill(x, y, x + size, y + size, MessagePopupLayout.withAlpha(rgb, 0.85f * alpha));
		String initial = "?";
		if (name != null && !name.isBlank()) {
			initial = name.substring(0, 1).toUpperCase();
		}
		graphics.text(font, initial,
				x + (size - font.width(initial)) / 2,
				y + (size - 8) / 2,
				withAlphaArgb(0xFFFFFFFF, alpha),
				true);
	}

	private static void drawAvatar(
			GuiGraphicsExtractor graphics,
			long userId,
			String name,
			int x,
			int y,
			int size,
			float alpha
	) {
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
					withAlphaArgb(0xFFFFFFFF, alpha)
			);
		} else if (size >= MessagePopupLayout.AVATAR_SIZE) {
			MessagePopupLayout.drawPlaceholderAvatar(graphics, x, y, userId, name, alpha);
		} else {
			int fill = MessagePopupLayout.withAlpha(0x334455 ^ (int) (userId * 0x9E3779B9L), alpha);
			graphics.fill(x, y, x + size, y + size, fill);
		}
	}

	private static float timerFraction(ActivePopup popup, long now, boolean slidingIn) {
		if (popup.pinned || popup.replying) {
			return 1f;
		}
		if (slidingIn) {
			return 1f;
		}
		long appendHoldEnd = popup.lastAppendAtMillis + MessagePopupLayout.APPEND_ANIM_MILLIS;
		if (popup.messages.size() == 1 && popup.slideMillis > 0L) {
			long displayStart = popup.groupSpawnedAtMillis + popup.slideMillis;
			if (now < displayStart) {
				return 1f;
			}
		} else if (now < appendHoldEnd) {
			return 1f;
		}
		long remaining = popup.expiresAtMillis - now;
		long window = Math.max(1L, popup.expiresAtMillis - (popup.lastAppendAtMillis
				+ (popup.messages.size() > 1 ? MessagePopupLayout.APPEND_ANIM_MILLIS : popup.slideMillis)));
		window = Math.min(window, Math.max(DISPLAY_MILLIS,
				Math.round(Math.clamp(BlobcraftConfig.get().messagePopupShowTimeAfterResponseSeconds, 1f, 120f) * 1000f)));
		return MessagePopupLayout.clamp01(remaining / (float) window);
	}

	private static int withAlphaArgb(int argb, float alpha) {
		int baseA = (argb >>> 24) & 0xFF;
		int a = Math.clamp(Math.round(baseA * MessagePopupLayout.clamp01(alpha)), 0, 255);
		return (a << 24) | (argb & 0x00FFFFFF);
	}

	private static float easeOutCubic(float t) {
		float u = 1f - MessagePopupLayout.clamp01(t);
		return 1f - u * u * u;
	}

	private static float lerp(float a, float b, float t) {
		return a + (b - a) * MessagePopupLayout.clamp01(t);
	}

	private static String ellipsize(Font font, String text, int maxWidth) {
		if (text == null) {
			return "";
		}
		if (font.width(text) <= maxWidth) {
			return text;
		}
		String trimmed = font.plainSubstrByWidth(text, Math.max(0, maxWidth - font.width("…")));
		return trimmed + "…";
	}

	/**
	 * On-screen popup rectangle. {@code width}/{@code contentHeight}/{@code totalHeight}
	 * are scaled screen-space values (what hit tests and the reply input see);
	 * {@code layoutWidth}/{@code layoutContentHeight} are the logical values used for
	 * text wrapping and interior layout before the {@code scale} transform.
	 */
	public record PopupGeometry(
			int x,
			int y,
			int width,
			int contentHeight,
			int totalHeight,
			int layoutWidth,
			int layoutContentHeight,
			float scale,
			ReplyTarget target
	) {
	}

	private record FittedLayout(int y, int contentHeight, int visibleLimit) {
	}

	private enum AnimationStyle {
		LINEAR,
		SMOOTH
	}

	private record MessageEntry(String text, long spawnedAtMillis, long authorId, String authorName, boolean self) {
	}

	private record FlatLine(
			boolean authorHeader,
			String text,
			long authorId,
			String authorName,
			boolean self,
			int messageIndex,
			int offsetY
	) {
	}

	private static final class ActivePopup {
		final long userId;
		String username;
		ReplyTarget replyTarget;
		final List<MessageEntry> messages = new ArrayList<>();
		long groupSpawnedAtMillis;
		long lastAppendAtMillis;
		final long slideMillis;
		long expiresAtMillis;
		final boolean animationEnabled;
		final AnimationStyle style;
		final MessagePopupLayout.Edge entryEdge;
		final MessagePopupLayout.MessageAppearance appearance;
		final MessagePopupLayout.DismissalStyle dismissal;
		int visibleLimit;
		/** Runtime limit after screen fitting; 0 means use {@link #visibleLimit}. */
		int effectiveVisibleLimit;
		float heightAnimFrom;
		boolean replied;
		boolean conversationMode;
		boolean pinned;
		boolean replying;
		float replyExtensionValue;
		long replyExtensionSampleMillis;
		/** Smoothed on-screen position; NaN until first layout. */
		float animX = Float.NaN;
		float animY = Float.NaN;
		long animSampleMillis;

		ActivePopup(
				long userId,
				String username,
				ReplyTarget replyTarget,
				long now,
				long slideMillis,
				boolean animationEnabled,
				AnimationStyle style,
				MessagePopupLayout.Edge entryEdge,
				MessagePopupLayout.MessageAppearance appearance,
				MessagePopupLayout.DismissalStyle dismissal,
				int visibleLimit
		) {
			this.userId = userId;
			this.username = username;
			this.replyTarget = replyTarget;
			this.groupSpawnedAtMillis = now;
			this.lastAppendAtMillis = now;
			this.slideMillis = slideMillis;
			this.animationEnabled = animationEnabled;
			this.style = style;
			this.entryEdge = entryEdge;
			this.appearance = appearance;
			this.dismissal = dismissal;
			this.visibleLimit = visibleLimit;
		}

		void appendEntry(MessageEntry entry, long now) {
			heightAnimFrom = animatedHeight(now);
			messages.add(entry);
			lastAppendAtMillis = now;
			if (!pinned) {
				expiresAtMillis = now + MessagePopupLayout.APPEND_ANIM_MILLIS + DISPLAY_MILLIS;
			}
			// Channel popups keep their server · #channel title; DM popups track the latest author.
			if (!entry.self() && !isLobbyConversation()) {
				username = entry.authorName();
			}
		}

		boolean isLobbyConversation() {
			return replyTarget != null && replyTarget.kind() == ReplyTarget.Kind.LOBBY;
		}

		/**
		 * Eases the popup's drawn position toward its layout target so stack reshuffles
		 * (arrow-key focus cycling, new arrivals) glide instead of jumping.
		 */
		PopupGeometry smoothTowards(PopupGeometry target, long now) {
			if (Float.isNaN(animX) || Float.isNaN(animY)) {
				animX = target.x();
				animY = target.y();
				animSampleMillis = now;
				return target;
			}
			long dt = Math.clamp(now - animSampleMillis, 0L, 200L);
			animSampleMillis = now;
			float k = 1f - (float) Math.exp(-dt / 70.0);
			animX += (target.x() - animX) * k;
			animY += (target.y() - animY) * k;
			if (Math.abs(target.x() - animX) < 0.5f) {
				animX = target.x();
			}
			if (Math.abs(target.y() - animY) < 0.5f) {
				animY = target.y();
			}
			int drawX = Math.round(animX);
			int drawY = Math.round(animY);
			if (drawX == target.x() && drawY == target.y()) {
				return target;
			}
			return new PopupGeometry(
					drawX, drawY, target.width(), target.contentHeight(), target.totalHeight(),
					target.layoutWidth(), target.layoutContentHeight(), target.scale(), target.target());
		}

		float targetHeight() {
			int total = messages.size();
			int limit = effectiveVisibleLimit > 0 ? effectiveVisibleLimit : visibleLimit;
			int visible = Math.min(total, limit);
			boolean overflow = total > limit;
			int start = total - visible;
			int headers = countAuthorHeaders(messages, start, total);
			Font font = Minecraft.getInstance().font;
			int wrapWidth = MessagePopupLayout.messageWrapWidth(MessagePopupLayout.configuredBoxWidth());
			int lineCount = 0;
			for (int i = start; i < total; i++) {
				lineCount += MessagePopupLayout.wrapMessage(font, messages.get(i).text(), wrapWidth).size();
			}
			return MessagePopupLayout.boxHeight(lineCount, headers, overflow);
		}

		/**
		 * Extra box height for the inline reply input. Eases toward the current target
		 * (input height while replying, 0 otherwise), so it grows out of the box, follows
		 * the input as it expands with typed lines, and collapses back when the reply ends.
		 */
		int replyExtension(long now) {
			float target = replying ? replyInputHeight + 4 : 0f;
			if (replyExtensionSampleMillis == 0L) {
				replyExtensionSampleMillis = now;
			}
			long dt = Math.clamp(now - replyExtensionSampleMillis, 0L, 100L);
			replyExtensionSampleMillis = now;
			float k = 1f - (float) Math.exp(-dt / 120.0);
			replyExtensionValue += (target - replyExtensionValue) * k;
			if (Math.abs(target - replyExtensionValue) < 0.5f) {
				replyExtensionValue = target;
			}
			return Math.round(replyExtensionValue);
		}

		float appendProgress(long now) {
			if (messages.size() <= 1) {
				return 1f;
			}
			long elapsed = now - lastAppendAtMillis;
			return MessagePopupLayout.clamp01(elapsed / (float) MessagePopupLayout.APPEND_ANIM_MILLIS);
		}

		float animatedHeight(long now) {
			float target = targetHeight();
			float progress = appendProgress(now);
			if (progress >= 1f) {
				return target;
			}
			return lerp(heightAnimFrom, target, easeOutCubic(progress));
		}

		long exitDurationMillis() {
			return switch (dismissal) {
				case DISAPPEAR -> 0L;
				case FADE -> FADE_OUT_MILLIS;
				case SLIDE -> Math.max(100L, slideMillis);
			};
		}

		long removalAtMillis() {
			return expiresAtMillis + exitDurationMillis();
		}

		float exitProgress(long now) {
			long duration = exitDurationMillis();
			if (duration <= 0L) {
				return 1f;
			}
			return MessagePopupLayout.clamp01((now - expiresAtMillis) / (float) duration);
		}
	}
}
