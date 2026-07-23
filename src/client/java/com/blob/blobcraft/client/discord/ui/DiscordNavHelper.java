package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.discord.ReplyTarget;
import com.blob.blobcraft.client.discord.ui.PopOutChatManager.PanelGeometry;
import com.blob.blobcraft.client.discord.ui.PopOutChatManager.PopOutPanel;

import java.util.ArrayList;
import java.util.List;

/**
 * Spatial navigation between open Discord chat surfaces (pop-out panels + notification stack).
 */
public final class DiscordNavHelper {
	public enum Direction {
		LEFT,
		RIGHT,
		UP,
		DOWN
	}

	public enum SurfaceKind {
		PANEL,
		NOTIFICATION
	}

	private DiscordNavHelper() {
	}

	public record Surface(SurfaceKind kind, ReplyTarget target, float centerX, float centerY) {
	}

	public static List<Surface> collect(int screenW, int screenH) {
		List<Surface> surfaces = new ArrayList<>();
		for (PopOutPanel panel : PopOutChatManager.panelsSnapshot()) {
			PanelGeometry geo = PopOutChatManager.geometry(panel, screenW, screenH);
			if (geo == null) {
				continue;
			}
			surfaces.add(new Surface(
					SurfaceKind.PANEL,
					panel.target,
					geo.x() + geo.width() * 0.5f,
					geo.y() + geo.totalHeight() * 0.5f
			));
		}
		for (MessagePopupOverlay.PopupGeometry geo : MessagePopupOverlay.stackGeometries(screenW, screenH)) {
			surfaces.add(new Surface(
					SurfaceKind.NOTIFICATION,
					geo.target(),
					geo.x() + geo.width() * 0.5f,
					geo.y() + geo.totalHeight() * 0.5f
			));
		}
		return surfaces;
	}

	public static Surface nearest(Surface from, Direction direction, List<Surface> candidates) {
		if (from == null || candidates == null || candidates.isEmpty()) {
			return null;
		}
		Surface best = null;
		float bestScore = Float.MAX_VALUE;
		for (Surface candidate : candidates) {
			if (same(from, candidate)) {
				continue;
			}
			float dx = candidate.centerX - from.centerX;
			float dy = candidate.centerY - from.centerY;
			boolean ok = switch (direction) {
				case LEFT -> dx < -2f;
				case RIGHT -> dx > 2f;
				case UP -> dy < -2f;
				case DOWN -> dy > 2f;
			};
			if (!ok) {
				continue;
			}
			float primary = switch (direction) {
				case LEFT, RIGHT -> Math.abs(dx);
				case UP, DOWN -> Math.abs(dy);
			};
			float secondary = switch (direction) {
				case LEFT, RIGHT -> Math.abs(dy);
				case UP, DOWN -> Math.abs(dx);
			};
			float score = primary * 2f + secondary;
			if (score < bestScore) {
				bestScore = score;
				best = candidate;
			}
		}
		return best;
	}

	public static Surface current(SurfaceKind kind, ReplyTarget target, int screenW, int screenH) {
		for (Surface surface : collect(screenW, screenH)) {
			if (surface.kind == kind && sameTarget(surface.target, target)) {
				return surface;
			}
		}
		return null;
	}

	private static boolean same(Surface a, Surface b) {
		return a.kind == b.kind && sameTarget(a.target, b.target);
	}

	private static boolean sameTarget(ReplyTarget a, ReplyTarget b) {
		if (a == null || b == null) {
			return a == b;
		}
		return a.kind() == b.kind() && a.id() == b.id();
	}
}
