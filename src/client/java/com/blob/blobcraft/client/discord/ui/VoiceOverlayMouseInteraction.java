package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.config.BlobcraftConfig;
import com.blob.blobcraft.client.discord.DiscordBootstrap;
import com.blob.blobcraft.client.discord.DiscordSession;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;

/**
 * Pause-screen drag / vertical resize / corner scale / control clicks for the voice overlay.
 * Auto-saves layout on mouse release. Fully inactive when the pause-editing toggle is off.
 */
public final class VoiceOverlayMouseInteraction {
	private boolean dragging;
	private boolean resizingBottom;
	private int resizingCorner = -1;
	private int grabOffsetX;
	private int grabOffsetY;
	private int cornerAnchorX;
	private int cornerAnchorY;
	private float boxScale;
	private int maxHeight;
	private int boxX;
	private int boxY;

	private VoiceOverlayMouseInteraction() {
	}

	static void attach(Screen screen) {
		if (!(screen instanceof PauseScreen)) {
			return;
		}
		VoiceOverlayMouseInteraction state = new VoiceOverlayMouseInteraction();
		ScreenMouseEvents.allowMouseClick(screen).register((s, event) -> !state.onClick(s, event));
		ScreenMouseEvents.allowMouseDrag(screen).register((s, event, dx, dy) -> !state.onDrag(s, event));
		ScreenMouseEvents.allowMouseRelease(screen).register((s, event) -> !state.onRelease(event));
		ScreenMouseEvents.allowMouseScroll(screen).register((s, mx, my, h, v) ->
				!VoiceOverlayRenderer.coversPoint(s, mx, my));
	}

	private static boolean enabled() {
		return BlobcraftConfig.get().voiceOverlayPauseEditing;
	}

	private boolean onClick(Screen screen, MouseButtonEvent event) {
		if (!enabled()) {
			return false;
		}
		DiscordSession session = DiscordBootstrap.getSession();
		if (session == null || !session.voiceCalls().hasActiveCall()) {
			return false;
		}
		VoiceOverlayRenderer.Geometry geo = VoiceOverlayRenderer.geometry(screen.width, screen.height);
		double mx = event.x();
		double my = event.y();
		if (mx < geo.x() || my < geo.y() || mx >= geo.x() + geo.width() || my >= geo.y() + geo.height()) {
			return false;
		}
		// Right-click cycles left → center → right alignment and saves immediately.
		if (event.button() == 1) {
			BlobcraftConfig config = BlobcraftConfig.get();
			VoiceOverlayLayout.Align next = switch (VoiceOverlayLayout.Align.parse(config.voiceOverlayAlign)) {
				case LEFT -> VoiceOverlayLayout.Align.CENTER;
				case CENTER -> VoiceOverlayLayout.Align.RIGHT;
				case RIGHT -> VoiceOverlayLayout.Align.LEFT;
			};
			config.voiceOverlayAlign = next.id();
			BlobcraftConfig.save();
			DiscordOverlayRenderer.showNotice("Voice align: " + next.id());
			return true;
		}
		if (event.button() != 0) {
			return false;
		}

		boxScale = geo.scale();
		maxHeight = geo.logicalMaxHeight();
		boxX = geo.x();
		boxY = geo.y();

		int corner = cornerAt(geo, mx, my);
		if (corner >= 0) {
			resizingCorner = corner;
			boolean left = corner == 0 || corner == 2;
			boolean top = corner == 0 || corner == 1;
			cornerAnchorX = left ? boxX + geo.width() : boxX;
			cornerAnchorY = top ? boxY + geo.height() : boxY;
			return true;
		}
		int edge = VoiceOverlayLayout.RESIZE_EDGE + 2;
		if (my >= boxY + geo.height() - edge && my < boxY + geo.height() + 2) {
			resizingBottom = true;
			return true;
		}
		dragging = true;
		grabOffsetX = (int) mx - boxX;
		grabOffsetY = (int) my - boxY;
		return true;
	}

	private boolean onDrag(Screen screen, MouseButtonEvent event) {
		if (!enabled() || event.button() != 0 || (!dragging && !resizingBottom && resizingCorner < 0)) {
			return false;
		}
		int mx = (int) event.x();
		int my = (int) event.y();
		if (resizingCorner >= 0) {
			boolean left = resizingCorner == 0 || resizingCorner == 2;
			boolean top = resizingCorner == 0 || resizingCorner == 1;
			float sx = Math.abs(mx - cornerAnchorX) / (float) VoiceOverlayLayout.LAYOUT_WIDTH;
			float sy = Math.abs(my - cornerAnchorY) / (float) Math.max(1, maxHeight);
			float proposed = Math.max(sx, sy);
			int availX = left ? cornerAnchorX : screen.width - cornerAnchorX;
			int availY = top ? cornerAnchorY : screen.height - cornerAnchorY;
			proposed = Math.min(proposed, availX / (float) VoiceOverlayLayout.LAYOUT_WIDTH);
			proposed = Math.min(proposed, availY / (float) Math.max(1, maxHeight));
			boxScale = VoiceOverlayLayout.clampScale(proposed);
			int w = VoiceOverlayLayout.scaledLayoutWidth(boxScale);
			int h = VoiceOverlayLayout.scaledMaxHeight(boxScale, maxHeight);
			boxX = left ? cornerAnchorX - w : cornerAnchorX;
			boxY = top ? cornerAnchorY - h : cornerAnchorY;
			boxX = VoiceOverlayLayout.clampX(screen.width, boxX, w);
			boxY = VoiceOverlayLayout.clampY(screen.height, boxY, h);
			persist(false);
			return true;
		}
		if (resizingBottom) {
			int h = Math.max(VoiceOverlayLayout.scaledMaxHeight(boxScale, VoiceOverlayLayout.MIN_MAX_HEIGHT),
					my - boxY);
			maxHeight = VoiceOverlayLayout.clampMaxHeight(Math.round(h / boxScale));
			persist(false);
			return true;
		}
		int w = VoiceOverlayLayout.scaledLayoutWidth(boxScale);
		int h = VoiceOverlayLayout.scaledMaxHeight(boxScale, maxHeight);
		boxX = VoiceOverlayLayout.clampX(screen.width, mx - grabOffsetX, w);
		boxY = VoiceOverlayLayout.clampY(screen.height, my - grabOffsetY, h);
		persist(false);
		return true;
	}

	private boolean onRelease(MouseButtonEvent event) {
		if (event.button() != 0 || (!dragging && !resizingBottom && resizingCorner < 0)) {
			return false;
		}
		persist(true);
		dragging = false;
		resizingBottom = false;
		resizingCorner = -1;
		return true;
	}

	private void persist(boolean forceSave) {
		BlobcraftConfig config = BlobcraftConfig.get();
		int w = VoiceOverlayLayout.scaledLayoutWidth(boxScale);
		int h = VoiceOverlayLayout.scaledMaxHeight(boxScale, maxHeight);
		Screen screen = Minecraft.getInstance().gui.screen();
		int sw = screen != null ? screen.width : w;
		int sh = screen != null ? screen.height : h;
		config.voiceOverlayScale = boxScale;
		config.voiceOverlayMaxHeight = maxHeight;
		config.voiceOverlayX = VoiceOverlayLayout.normalizeX(sw, boxX, w);
		config.voiceOverlayY = VoiceOverlayLayout.normalizeY(sh, boxY, h);
		if (forceSave) {
			BlobcraftConfig.save();
		}
	}

	private static int cornerAt(VoiceOverlayRenderer.Geometry geo, double mouseX, double mouseY) {
		int cs = VoiceOverlayLayout.CORNER_GRAB + 2;
		boolean nearLeft = mouseX >= geo.x() - 2 && mouseX < geo.x() + cs;
		boolean nearRight = mouseX >= geo.x() + geo.width() - cs && mouseX < geo.x() + geo.width() + 2;
		boolean nearTop = mouseY >= geo.y() - 2 && mouseY < geo.y() + cs;
		boolean nearBottom = mouseY >= geo.y() + geo.height() - cs && mouseY < geo.y() + geo.height() + 2;
		if (nearTop && nearLeft) {
			return 0;
		}
		if (nearTop && nearRight) {
			return 1;
		}
		if (nearBottom && nearLeft) {
			return 2;
		}
		if (nearBottom && nearRight) {
			return 3;
		}
		return -1;
	}
}
