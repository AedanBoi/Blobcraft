package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.config.BlobcraftConfig;
import com.blob.blobcraft.client.discord.DiscordAccessCache;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

/**
 * Small top-right corner indicator shown only while the Discord access cache
 * is actively refreshing (e.g. "Checking Discord servers... 4 / 17").
 * Can be disabled via {@link BlobcraftConfig#refreshIndicatorEnabled}.
 */
public final class DiscordRefreshHud {
	private static final Identifier ID = Identifier.fromNamespaceAndPath("blobcraft", "discord_refresh_indicator");
	private static final int MARGIN = 4;
	private static final int PADDING = 2;
	private static final int BACKGROUND_ARGB = 0x66000000;
	private static final int TEXT_ARGB = 0xFFFFFFFF;

	private DiscordRefreshHud() {
	}

	public static void register() {
		HudElementRegistry.addLast(ID, DiscordRefreshHud::extractRenderState);
	}

	private static void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		if (!BlobcraftConfig.get().refreshIndicatorEnabled || !DiscordAccessCache.isRefreshInProgress()) {
			return;
		}
		int total = DiscordAccessCache.refreshGuildTotal();
		String text = total >= 0
				? "Checking Discord servers... " + DiscordAccessCache.refreshGuildsCompleted() + " / " + total
				: "Checking Discord servers...";

		Font font = Minecraft.getInstance().font;
		int width = font.width(text);
		int x = graphics.guiWidth() - width - MARGIN;
		int y = MARGIN;
		graphics.fill(x - PADDING, y - PADDING, x + width + PADDING, y + font.lineHeight + PADDING, BACKGROUND_ARGB);
		graphics.text(font, text, x, y, TEXT_ARGB, true);
	}
}
