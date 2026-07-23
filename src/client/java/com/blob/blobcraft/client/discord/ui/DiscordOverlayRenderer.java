package com.blob.blobcraft.client.discord.ui;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

/**
 * Draws Discord HUD overlays on top of every screen and wires title-screen entry + global keybinds.
 */
public final class DiscordOverlayRenderer {
	private static final long NOTICE_MILLIS = 3_000L;
	private static final long NOTICE_FADE_MILLIS = 400L;

	private static volatile String noticeText;
	private static volatile long noticeUntilMillis;

	private DiscordOverlayRenderer() {
	}

	public static void register() {
		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (screen instanceof TitleScreen) {
				Screens.getWidgets(screen).add(new ChatHubSquareButton(
						8,
						scaledHeight - 28,
						20,
						20,
						() -> client.gui.setScreen(new ChatHubScreen(screen, false))
				));
				Screens.getWidgets(screen).add(Button.builder(Component.literal("Blobcraft"), button ->
						client.gui.setScreen(new BlobcraftMenuScreen(screen))
				).bounds(8, scaledHeight - 52, 70, 20).build());
				Screens.getWidgets(screen).add(Button.builder(Component.literal("Reset Mod"), button ->
						com.blob.blobcraft.client.BlobcraftReset.resetToFirstLaunch(client, screen)
				).bounds(8, scaledHeight - 76, 70, 20).build());

				if (DiscordLinkScreen.shouldShowFirstLaunch()) {
					DiscordLinkScreen.markFirstLaunchShown();
					client.gui.setScreen(new DiscordLinkScreen(screen));
				}
			}

			// Draw Discord overlays on every screen except the full chat hub. BlobCraft's own
			// interaction screens draw them beneath their widgets so text inputs stay on top.
			if (!(screen instanceof ChatHubScreen)) {
				if (isBlobcraftInteractionScreen(screen)) {
					ScreenEvents.afterBackground(screen).register((s, graphics, mouseX, mouseY, delta) ->
							drawSurfaces(graphics, mouseX, mouseY));
					ScreenEvents.afterExtract(screen).register((s, graphics, mouseX, mouseY, delta) ->
							drawNotice(graphics));
				} else {
					ScreenEvents.afterExtract(screen).register((s, graphics, mouseX, mouseY, delta) ->
							draw(graphics, mouseX, mouseY, true));
				}
			}

			// Global keybinds while any non-BlobCraft screen is open.
			if (!isBlobcraftInteractionScreen(screen)) {
				ScreenKeyboardEvents.allowKeyPress(screen).register((s, event) -> {
					if (isTypingInTextField(s)) {
						return true;
					}
					return !com.blob.blobcraft.client.BlobcraftKeybinds.handleScreenKey(client, event);
				});
				PopOutMouseInteraction.attach(screen);
				VoiceOverlayMouseInteraction.attach(screen);
			}
		});
	}

	/** True while a normal Screen is open — HUD elements should defer to {@link #draw}. */
	public static boolean shouldDeferHud() {
		Screen screen = Minecraft.getInstance().gui.screen();
		return screen != null && !(screen instanceof ChatHubScreen);
	}

	public static void showNotice(String text) {
		noticeText = text == null ? "" : text;
		noticeUntilMillis = System.currentTimeMillis() + NOTICE_MILLIS;
	}

	public static void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean overScreen) {
		drawSurfaces(graphics, mouseX, mouseY);
		drawNotice(graphics);
	}

	private static void drawSurfaces(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		Minecraft client = Minecraft.getInstance();
		if (client.gui.screen() instanceof ChatHubScreen) {
			return;
		}
		MessagePopupOverlay.renderAll(graphics, mouseX, mouseY);
		PopOutChatOverlay.renderAll(graphics, mouseX, mouseY);
		VoiceOverlayRenderer.renderAll(graphics, mouseX, mouseY, false);
		LobbyChatOverlay.renderAll(graphics, mouseX, mouseY);
	}

	private static void drawNotice(GuiGraphicsExtractor graphics) {
		String text = noticeText;
		long until = noticeUntilMillis;
		if (text == null || text.isBlank()) {
			return;
		}
		long now = System.currentTimeMillis();
		if (now >= until) {
			noticeText = null;
			return;
		}
		float alpha = 1f;
		long remaining = until - now;
		if (remaining < NOTICE_FADE_MILLIS) {
			alpha = remaining / (float) NOTICE_FADE_MILLIS;
		}
		Font font = Minecraft.getInstance().font;
		int width = font.width(text);
		int x = (graphics.guiWidth() - width) / 2;
		int y = 18;
		int bg = MessagePopupLayout.withAlpha(0x000000, 0.45f * alpha);
		graphics.fill(x - 6, y - 4, x + width + 6, y + 12, bg);
		graphics.text(font, text, x, y, MessagePopupLayout.withAlpha(0xFFFFFF, alpha), true);
	}

	static boolean isBlobcraftInteractionScreen(Screen screen) {
		if (screen instanceof ChatHubScreen
				|| screen instanceof MessageReplyScreen
				|| screen instanceof PopOutChatScreen
				|| screen instanceof MessagePopupPositionScreen
				|| screen instanceof UiConfigScreen
				|| screen instanceof BlobcraftMenuScreen
				|| screen instanceof DiscordSettingsScreen) {
			return true;
		}
		// Dev-only UnlockChannelsScreen is excluded from the public sourceset.
		String name = screen.getClass().getName();
		return name.startsWith("com.blob.blobcraft.client.discord.ui.");
	}

	private static boolean isTypingInTextField(Screen screen) {
		var focused = screen.getFocused();
		return focused instanceof EditBox || focused instanceof MultiLineEditBox;
	}
}
