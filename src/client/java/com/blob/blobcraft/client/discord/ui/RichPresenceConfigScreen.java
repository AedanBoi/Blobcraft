package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.config.BlobcraftConfig;
import com.blob.blobcraft.client.discord.RichPresenceManager;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Rich Presence detail settings. Presence itself is always on — these toggles
 * only control how much the status reveals (game mode / server address).
 */
public class RichPresenceConfigScreen extends Screen {
	private final Screen parent;
	private Button gameModeButton;
	private Button serverButton;
	private int previewY;

	public RichPresenceConfigScreen(Screen parent) {
		super(Component.literal("Rich Presence"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		BlobcraftConfig config = BlobcraftConfig.get();
		int cx = this.width / 2;
		int y = this.height / 2 - 60;

		gameModeButton = this.addRenderableWidget(Button.builder(gameModeLabel(config), button -> {
			config.presenceShowGameMode = !config.presenceShowGameMode;
			BlobcraftConfig.save();
			button.setMessage(gameModeLabel(config));
		}).bounds(cx - 120, y, 240, 20).build());
		y += 32;

		serverButton = this.addRenderableWidget(Button.builder(serverLabel(config), button -> {
			config.presenceShowServerAddress = !config.presenceShowServerAddress;
			BlobcraftConfig.save();
			button.setMessage(serverLabel(config));
		}).bounds(cx - 120, y, 240, 20).build());
		y += 34;

		previewY = y;
		y += 24;

		this.addRenderableWidget(Button.builder(Component.literal("Done"), button -> onClose())
				.bounds(cx - 100, y, 200, 20).build());
	}

	private static Component gameModeLabel(BlobcraftConfig config) {
		return Component.literal("Show Game Mode: " + (config.presenceShowGameMode ? "ON" : "OFF"));
	}

	private static Component serverLabel(BlobcraftConfig config) {
		return Component.literal("Show Server Address: " + (config.presenceShowServerAddress ? "ON" : "OFF"));
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		super.extractRenderState(graphics, mouseX, mouseY, delta);
		graphics.text(this.font, this.title, this.width / 2 - this.font.width(this.title) / 2, 40, 0xFFFFFFFF, true);

		String always = "Rich Presence is always on while Discord is connected.";
		graphics.text(this.font, always, this.width / 2 - this.font.width(always) / 2, 58, 0xFFB5BAC1, true);
		String choose = "Choose how much detail your status shows:";
		graphics.text(this.font, choose, this.width / 2 - this.font.width(choose) / 2, 70, 0xFFB5BAC1, true);

		if (gameModeButton != null) {
			String desc = "Singleplayer: \"Playing in Survival Mode\", Creative, etc.";
			graphics.text(this.font, desc,
					this.width / 2 - this.font.width(desc) / 2, gameModeButton.getY() + 22, 0xFF9A9CA3, true);
		}
		if (serverButton != null) {
			String desc = "Multiplayer: \"Playing on <address>\" exactly as you typed it";
			graphics.text(this.font, desc,
					this.width / 2 - this.font.width(desc) / 2, serverButton.getY() + 22, 0xFF9A9CA3, true);
		}

		String preview = "Right now it says: \"" + RichPresenceManager.computeDetailsLine() + "\"";
		graphics.text(this.font, preview,
				this.width / 2 - this.font.width(preview) / 2, previewY, 0xFF57F287, true);
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(this.parent);
	}
}
