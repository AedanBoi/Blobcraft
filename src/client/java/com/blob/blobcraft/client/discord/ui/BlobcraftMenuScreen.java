package com.blob.blobcraft.client.discord.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Root BlobCraft menu opened from the pause screen.
 */
public class BlobcraftMenuScreen extends Screen {
	private final Screen parent;

	public BlobcraftMenuScreen(Screen parent) {
		super(Component.literal("Blobcraft"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		int cx = this.width / 2;
		int cy = this.height / 2;

		this.addRenderableWidget(Button.builder(Component.literal("Discord"), button ->
				this.minecraft.gui.setScreen(new DiscordSettingsScreen(this))
		).bounds(cx - 100, cy - 10, 200, 20).build());

		this.addRenderableWidget(Button.builder(Component.literal("Done"), button -> onClose())
				.bounds(cx - 100, cy + 20, 200, 20).build());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		super.extractRenderState(graphics, mouseX, mouseY, delta);
		graphics.text(this.font, this.title, this.width / 2 - this.font.width(this.title) / 2, 40, 0xFFFFFFFF, true);
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(this.parent);
	}
}
