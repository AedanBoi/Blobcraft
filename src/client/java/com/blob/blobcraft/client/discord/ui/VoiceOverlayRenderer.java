package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.config.BlobcraftConfig;
import com.blob.blobcraft.client.discord.DiscordAvatarCache;
import com.blob.blobcraft.client.discord.DiscordBootstrap;
import com.blob.blobcraft.client.discord.DiscordSession;
import com.blob.blobcraft.client.discord.VoiceCallManager.CallSnapshot;
import com.blob.blobcraft.client.discord.VoiceCallManager.ParticipantSnapshot;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

/**
 * Borderless voice-call participant overlay. Shows only while a call is active
 * (or while the UI config / pause editor is previewing it).
 */
public final class VoiceOverlayRenderer {
	private static final Identifier ID = Identifier.fromNamespaceAndPath("blobcraft", "voice_overlay");
	private static final int SPEAKING_RING = 0xFF3BA55D;
	private static final int NAME_ACTIVE = 0xFFFFFFFF;
	private static final int NAME_IDLE = 0xFF9AA0A6;
	/** Red mute/deafen letters beside a participant's name. */
	private static final int STATUS_ARGB = 0xFFFF5555;
	private static final int OVERFLOW_ARGB = 0xFFAAAAAA;

	private VoiceOverlayRenderer() {
	}

	public static void register() {
		HudElementRegistry.addLast(ID, VoiceOverlayRenderer::extractRenderState);
	}

	private static void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		if (DiscordOverlayRenderer.shouldDeferHud()) {
			return;
		}
		renderAll(graphics, -1, -1, false);
	}

	public static void renderAll(GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean forcePreview) {
		CallSnapshot snapshot = currentSnapshot(forcePreview);
		if (snapshot == null || (!snapshot.active() && !forcePreview)) {
			return;
		}
		Minecraft client = Minecraft.getInstance();
		Font font = client.font;
		BlobcraftConfig config = BlobcraftConfig.get();
		float scale = VoiceOverlayLayout.clampScale(config.voiceOverlayScale);
		int logicalH = VoiceOverlayLayout.clampMaxHeight(config.voiceOverlayMaxHeight);
		int screenW = VoiceOverlayLayout.scaledLayoutWidth(scale);
		int screenH = VoiceOverlayLayout.scaledMaxHeight(scale, logicalH);
		int x = VoiceOverlayLayout.pixelX(graphics.guiWidth(), config.voiceOverlayX, screenW);
		int y = VoiceOverlayLayout.pixelY(graphics.guiHeight(), config.voiceOverlayY, screenH);

		boolean editing = isEditingChromeVisible(client.gui.screen());
		if (editing || forcePreview) {
			MessagePopupLayout.drawHolographicBox(
					graphics, x, y, screenW, screenH, true, 1f, 0xFFFFFF);
		}

		double mx = mouseX;
		double my = mouseY;
		if ((editing || forcePreview) && (mx < 0 || my < 0)) {
			mx = client.mouseHandler.xpos() * graphics.guiWidth()
					/ Math.max(1.0, client.getWindow().getWidth());
			my = client.mouseHandler.ypos() * graphics.guiHeight()
					/ Math.max(1.0, client.getWindow().getHeight());
		}

		var pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(x, y);
		pose.scale(scale, scale);
		pose.translate(-x, -y);

		int logicalX = x;
		int logicalY = y;
		drawContents(graphics, font, snapshot, logicalX, logicalY, logicalH,
				VoiceOverlayLayout.Align.parse(config.voiceOverlayAlign),
				editing || forcePreview, mx / scale + x * (1f - 1f / scale),
				my / scale + y * (1f - 1f / scale), scale);

		pose.popMatrix();
	}

	private static void drawContents(
			GuiGraphicsExtractor graphics,
			Font font,
			CallSnapshot snapshot,
			int x,
			int y,
			int logicalMaxHeight,
			VoiceOverlayLayout.Align align,
			boolean showControls,
			double mouseX,
			double mouseY,
			float scale
	) {
		List<ParticipantSnapshot> all = snapshot.participants();
		if (all.isEmpty() && snapshot.calling()) {
			all = List.of(new ParticipantSnapshot(
					snapshot.friendUserId(),
					"Calling…",
					"",
					false,
					false,
					flashOn(),
					false
			));
		}

		int capacity = VoiceOverlayLayout.visibleRowCapacity(logicalMaxHeight);
		int overflow = Math.max(0, all.size() - capacity);
		int visible = all.size() - overflow;
		int contentTop = y + VoiceOverlayLayout.PAD;
		int rowY = contentTop;

		for (int i = 0; i < visible; i++) {
			ParticipantSnapshot p = all.get(i);
			boolean flash = snapshot.calling() && !p.self() && flashOn();
			drawParticipantRow(graphics, font, p, x, rowY, VoiceOverlayLayout.LAYOUT_WIDTH, align, flash);
			rowY += VoiceOverlayLayout.ROW_HEIGHT;
		}
		if (overflow > 0) {
			String label = "+ " + overflow + " more";
			int labelX = alignedTextX(font, label, x, VoiceOverlayLayout.LAYOUT_WIDTH, align, 0);
			graphics.text(font, label, labelX, rowY + 4, OVERFLOW_ARGB, true);
		}
	}

	private static void drawParticipantRow(
			GuiGraphicsExtractor graphics,
			Font font,
			ParticipantSnapshot p,
			int boxX,
			int rowY,
			int boxW,
			VoiceOverlayLayout.Align align,
			boolean flash
	) {
		boolean speaking = p.speaking() || flash;
		float avatarAlpha = speaking ? 1f : 0.45f;
		int nameColor = speaking ? NAME_ACTIVE : NAME_IDLE;
		if (flash && (System.currentTimeMillis() / 300L) % 2 == 0) {
			nameColor = 0xFFFFFFFF;
			avatarAlpha = 1f;
		}

		String status = statusGlyphs(p);
		int statusW = status.isEmpty() ? 0 : font.width(status) + VoiceOverlayLayout.STATUS_GAP;
		int nameMax = Math.max(8, boxW - VoiceOverlayLayout.PAD * 2 - VoiceOverlayLayout.AVATAR_SIZE
				- 4 - statusW);
		String name = ellipsize(font, p.name() == null ? "User" : p.name(), nameMax);
		int nameW = font.width(name);
		int clusterW = VoiceOverlayLayout.AVATAR_SIZE + 4 + nameW + statusW;
		int clusterX = switch (align) {
			case CENTER -> boxX + (boxW - clusterW) / 2;
			case RIGHT -> boxX + boxW - VoiceOverlayLayout.PAD - clusterW;
			case LEFT -> boxX + VoiceOverlayLayout.PAD;
		};

		int avatarX = clusterX;
		int avatarY = rowY + (VoiceOverlayLayout.ROW_HEIGHT - VoiceOverlayLayout.AVATAR_SIZE) / 2;
		drawRoundAvatar(graphics, p.userId(), p.name(), avatarX, avatarY,
				VoiceOverlayLayout.AVATAR_SIZE, avatarAlpha, speaking);

		int textX = avatarX + VoiceOverlayLayout.AVATAR_SIZE + 4;
		int textY = rowY + (VoiceOverlayLayout.ROW_HEIGHT - 8) / 2;
		graphics.text(font, name, textX, textY, nameColor, true);
		if (!status.isEmpty()) {
			graphics.text(font, status, textX + nameW + VoiceOverlayLayout.STATUS_GAP, textY, STATUS_ARGB, true);
		}
	}

	public static Geometry geometry(int guiWidth, int guiHeight) {
		BlobcraftConfig config = BlobcraftConfig.get();
		float scale = VoiceOverlayLayout.clampScale(config.voiceOverlayScale);
		int logicalH = VoiceOverlayLayout.clampMaxHeight(config.voiceOverlayMaxHeight);
		int w = VoiceOverlayLayout.scaledLayoutWidth(scale);
		int h = VoiceOverlayLayout.scaledMaxHeight(scale, logicalH);
		int x = VoiceOverlayLayout.pixelX(guiWidth, config.voiceOverlayX, w);
		int y = VoiceOverlayLayout.pixelY(guiHeight, config.voiceOverlayY, h);
		return new Geometry(x, y, w, h, scale, logicalH);
	}

	public static boolean coversPoint(Screen screen, double mouseX, double mouseY) {
		if (screen == null || !BlobcraftConfig.get().voiceOverlayPauseEditing) {
			return false;
		}
		if (!(screen instanceof PauseScreen)) {
			return false;
		}
		CallSnapshot snap = currentSnapshot(false);
		if (snap == null || !snap.active()) {
			return false;
		}
		Geometry geo = geometry(screen.width, screen.height);
		return mouseX >= geo.x() && mouseX < geo.x() + geo.width()
				&& mouseY >= geo.y() && mouseY < geo.y() + geo.height();
	}

	private static boolean isEditingChromeVisible(Screen screen) {
		return screen instanceof PauseScreen && BlobcraftConfig.get().voiceOverlayPauseEditing;
	}

	private static CallSnapshot currentSnapshot(boolean forcePreview) {
		DiscordSession session = DiscordBootstrap.getSession();
		if (session == null || !session.isReady()) {
			return forcePreview ? previewSnapshot() : null;
		}
		CallSnapshot snap = session.voiceCalls().snapshot();
		if (snap.active()) {
			return snap;
		}
		return forcePreview ? previewSnapshot() : null;
	}

	private static CallSnapshot previewSnapshot() {
		List<ParticipantSnapshot> people = new ArrayList<>();
		people.add(new ParticipantSnapshot(1L, "You", "", false, false, true, true));
		people.add(new ParticipantSnapshot(2L, "Friend", "", true, false, false, false));
		people.add(new ParticipantSnapshot(3L, "Teammate", "", false, true, true, false));
		return new CallSnapshot(1L, 4, false, false, false, people, 2L);
	}

	private static String statusGlyphs(ParticipantSnapshot p) {
		// Deafened implies muted, so "D" alone covers both.
		if (p.deafened()) {
			return "D";
		}
		if (p.muted()) {
			return "M";
		}
		return "";
	}

	private static boolean flashOn() {
		return (System.currentTimeMillis() / 350L) % 2 == 0;
	}

	private static int alignedTextX(Font font, String text, int boxX, int boxW, VoiceOverlayLayout.Align align, int leftPad) {
		int w = font.width(text);
		return switch (align) {
			case CENTER -> boxX + (boxW - w) / 2;
			case RIGHT -> boxX + boxW - VoiceOverlayLayout.PAD - w;
			case LEFT -> boxX + VoiceOverlayLayout.PAD + leftPad;
		};
	}

	static void drawRoundAvatar(
			GuiGraphicsExtractor graphics,
			long userId,
			String name,
			int x,
			int y,
			int size,
			float alpha,
			boolean speakingRing
	) {
		var texture = DiscordAvatarCache.get(userId);
		int color = MessagePopupLayout.withAlpha(0xFFFFFF, alpha);
		if (texture.isPresent()) {
			DiscordAvatarCache.AvatarTexture avatar = texture.get();
			float r = size * 0.5f;
			float cx = x + r;
			for (int row = 0; row < size; row++) {
				float dy = (row + 0.5f) - r;
				float inside = r * r - dy * dy;
				if (inside <= 0f) {
					continue;
				}
				float half = (float) Math.sqrt(inside);
				int x0 = Math.round(cx - half);
				int x1 = Math.round(cx + half);
				int w = Math.max(1, x1 - x0);
				float u0 = (x0 - x) / (float) size * avatar.width();
				float v0 = row / (float) size * avatar.height();
				float uW = w / (float) size * avatar.width();
				float vH = Math.max(1f, avatar.height() / (float) size);
				graphics.blit(
						RenderPipelines.GUI_TEXTURED,
						avatar.id(),
						x0,
						y + row,
						u0,
						v0,
						w,
						1,
						Math.round(uW),
						Math.round(vH),
						avatar.width(),
						avatar.height(),
						color
				);
			}
		} else {
			int fill = MessagePopupLayout.withAlpha(0x334455 ^ (int) (userId * 0x9E3779B9L), alpha);
			fillCircle(graphics, x, y, size, fill);
			String initial = "?";
			if (name != null && !name.isBlank()) {
				initial = name.substring(0, 1).toUpperCase();
			}
			Font font = Minecraft.getInstance().font;
			graphics.text(font, initial, x + (size - font.width(initial)) / 2, y + (size - 8) / 2,
					MessagePopupLayout.withAlpha(0xFFFFFF, alpha), true);
		}
		if (speakingRing) {
			drawCircleRing(graphics, x - 1, y - 1, size + 2, SPEAKING_RING);
		}
	}

	private static void fillCircle(GuiGraphicsExtractor graphics, int x, int y, int size, int argb) {
		float r = size * 0.5f;
		float cx = x + r;
		for (int row = 0; row < size; row++) {
			float dy = (row + 0.5f) - r;
			float inside = r * r - dy * dy;
			if (inside <= 0f) {
				continue;
			}
			float half = (float) Math.sqrt(inside);
			int x0 = Math.round(cx - half);
			int x1 = Math.round(cx + half);
			graphics.fill(x0, y + row, x1, y + row + 1, argb);
		}
	}

	private static void drawCircleRing(GuiGraphicsExtractor graphics, int x, int y, int size, int argb) {
		float r = size * 0.5f;
		float outer2 = r * r;
		float inner = Math.max(1f, r - 1.5f);
		float inner2 = inner * inner;
		for (int row = 0; row < size; row++) {
			for (int col = 0; col < size; col++) {
				float dx = (col + 0.5f) - r;
				float dy = (row + 0.5f) - r;
				float d2 = dx * dx + dy * dy;
				if (d2 <= outer2 && d2 >= inner2) {
					graphics.fill(x + col, y + row, x + col + 1, y + row + 1, argb);
				}
			}
		}
	}

	private static String ellipsize(Font font, String text, int maxWidth) {
		if (font.width(text) <= maxWidth) {
			return text;
		}
		return font.plainSubstrByWidth(text, Math.max(0, maxWidth - font.width("…"))) + "…";
	}

	public record Geometry(int x, int y, int width, int height, float scale, int logicalMaxHeight) {
	}
}
