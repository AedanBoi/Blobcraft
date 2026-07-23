package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.config.BlobcraftConfig;
import com.blob.blobcraft.client.discord.ReplyTarget;
import com.blob.blobcraft.client.discord.ui.PopOutChatManager.PanelGeometry;
import com.blob.blobcraft.client.discord.ui.PopOutChatManager.PopOutPanel;
import com.blob.blobcraft.client.discord.ui.PopOutChatManager.Rect;
import com.blob.blobcraft.client.discord.ui.PopOutChatOverlay.ResizeEdge;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;

import java.util.List;

/**
 * Optional direct mouse interaction with pop-out chat panels while any ordinary menu
 * (pause, inventory, …) is open. Enabled by {@code popOutDirectMouseInteraction};
 * when disabled, panels stay display-only in menus and interaction goes through the
 * unlock-mouse keybind as before. Clicks outside panels fall through to the menu.
 */
public final class PopOutMouseInteraction {
	private ReplyTarget activeTarget;
	private boolean dragging;
	private boolean resizing;
	private ResizeEdge resizeEdge = ResizeEdge.NONE;
	private int grabOffsetX;
	private int grabOffsetY;
	private int resizeStartX;
	private int resizeStartY;
	private int resizeStartW;
	private int resizeStartH;

	private PopOutMouseInteraction() {
	}

	/** Wires panel mouse handling into the given screen; interaction state lives per screen. */
	static void attach(Screen screen) {
		PopOutMouseInteraction state = new PopOutMouseInteraction();
		ScreenMouseEvents.allowMouseClick(screen).register((s, event) -> !state.onClick(s, event));
		ScreenMouseEvents.allowMouseDrag(screen).register((s, event, dx, dy) -> !state.onDrag(s, event));
		ScreenMouseEvents.allowMouseRelease(screen).register((s, event) -> !state.onRelease(event));
		// A panel covering part of the menu also swallows scrolling beneath it.
		ScreenMouseEvents.allowMouseScroll(screen).register((s, mx, my, horizontal, vertical) ->
				!coversPoint(s, mx, my));
	}

	private static boolean enabled() {
		return BlobcraftConfig.get().popOutDirectMouseInteraction;
	}

	/**
	 * True when direct mouse interaction is on and the point sits over a pop-out panel on an
	 * ordinary (non-BlobCraft) menu. Used to hide the underlying menu's hover feedback and
	 * block its scroll/interaction beneath panels.
	 */
	public static boolean coversPoint(Screen screen, double mouseX, double mouseY) {
		if (!enabled() || screen == null
				|| DiscordOverlayRenderer.isBlobcraftInteractionScreen(screen)
				|| !PopOutChatManager.hasPanels()) {
			return false;
		}
		for (PopOutPanel panel : PopOutChatManager.panelsSnapshot()) {
			PanelGeometry geo = PopOutChatManager.geometry(panel, screen.width, screen.height);
			if (geo == null) {
				continue;
			}
			if (mouseX >= geo.x() && mouseX < geo.x() + geo.width()
					&& mouseY >= geo.y() && mouseY < geo.y() + geo.totalHeight()) {
				return true;
			}
		}
		return false;
	}

	private boolean onClick(Screen screen, MouseButtonEvent event) {
		if (!enabled() || event.button() != 0 || !PopOutChatManager.hasPanels()) {
			return false;
		}
		int mx = (int) event.x();
		int my = (int) event.y();
		int screenW = screen.width;
		int screenH = screen.height;

		List<PopOutPanel> panels = PopOutChatManager.panelsSnapshot();
		for (int i = panels.size() - 1; i >= 0; i--) {
			PopOutPanel panel = panels.get(i);
			PanelGeometry geo = PopOutChatManager.geometry(panel, screenW, screenH);
			if (geo == null) {
				continue;
			}
			if (PopOutChatOverlay.hitClose(geo, mx, my)) {
				PopOutChatManager.close(panel.target);
				return true;
			}
			if (PopOutChatOverlay.hitReset(geo, mx, my)) {
				PopOutChatManager.resetSize(panel.target);
				return true;
			}
			if (PopOutChatOverlay.hitSettings(geo, mx, my)) {
				// The color popup needs a full interaction screen; open one over this menu
				// with the popup already up and no input focus grab.
				PopOutChatScreen popOut = new PopOutChatScreen(screen, panel.target, false);
				popOut.openColorPopupOnInit(panel.target);
				net.minecraft.client.Minecraft.getInstance().gui.setScreen(popOut);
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
				activeTarget = panel.target;
				DiscordFocusTracker.rememberPanel(panel.target);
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
				return true;
			}
		}
		return false;
	}

	private boolean onDrag(Screen screen, MouseButtonEvent event) {
		if (activeTarget == null || event.button() != 0 || (!dragging && !resizing)) {
			return false;
		}
		PopOutPanel panel = PopOutChatManager.panel(activeTarget);
		if (panel == null) {
			reset();
			return true;
		}
		int screenW = screen.width;
		int screenH = screen.height;
		List<Rect> blockers = PopOutChatManager.blockerRects(panel, screenW, screenH);
		if (dragging) {
			PanelGeometry geo = PopOutChatManager.geometry(panel, screenW, screenH);
			int w = geo != null ? geo.width() : Math.max(PopOutChatManager.MIN_WIDTH, panel.width);
			int h = geo != null ? geo.totalHeight() : Math.max(PopOutChatManager.MIN_HEIGHT,
					panel.manualSize ? panel.height : PopOutChatManager.DEFAULT_HEIGHT);
			int x = (int) event.x() - grabOffsetX;
			int y = (int) event.y() - grabOffsetY;
			int[] placed = PopOutChatManager.resolvePlacement(x, y, w, h, screenW, screenH, blockers);
			panel.normalizedX = MessagePopupLayout.normalizeX(screenW, placed[0], w);
			panel.normalizedY = MessagePopupLayout.normalizeY(screenH, placed[1], h);
			return true;
		}
		applyResize(panel, (int) event.x(), (int) event.y(), screenW, screenH, blockers);
		return true;
	}

	private void applyResize(PopOutPanel panel, int mouseX, int mouseY, int screenW, int screenH, List<Rect> blockers) {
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

		w = Math.min(w, screenW);
		h = Math.min(h, screenH);
		x = MessagePopupLayout.clampX(screenW, x, w);
		y = MessagePopupLayout.clampY(screenH, y, h);

		if (PopOutChatManager.overlapsAny(x, y, w, h, blockers)) {
			return;
		}
		panel.manualSize = true;
		panel.width = PopOutChatManager.clampWidth(w);
		panel.height = Math.max(minH, h);
		panel.normalizedX = MessagePopupLayout.normalizeX(screenW, x, panel.width);
		panel.normalizedY = MessagePopupLayout.normalizeY(screenH, y, panel.height);
	}

	private boolean onRelease(MouseButtonEvent event) {
		if (event.button() != 0 || activeTarget == null || (!dragging && !resizing)) {
			return false;
		}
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
		reset();
		return true;
	}

	private void reset() {
		dragging = false;
		resizing = false;
		resizeEdge = ResizeEdge.NONE;
		activeTarget = null;
	}
}
