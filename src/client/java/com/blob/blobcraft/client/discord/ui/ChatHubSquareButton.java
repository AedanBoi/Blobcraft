package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.config.BlobcraftConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Compact holographic square used as the pause/title-menu entry to the Discord chat hub.
 */
public final class ChatHubSquareButton extends AbstractWidget {
	private final Runnable onPress;

	public ChatHubSquareButton(int x, int y, int width, int height, Runnable onPress) {
		super(x, y, width, height, Component.literal("Discord Chat"));
		this.onPress = onPress;
	}

	@Override
	public void onClick(MouseButtonEvent event, boolean doubleClick) {
		onPress.run();
	}

	@Override
	protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		MessagePopupLayout.drawHolographicBox(
				graphics,
				getX(),
				getY(),
				getWidth(),
				getHeight(),
				isHoveredOrFocused()
		);
		int rgb = MessagePopupLayout.lighten(
				MessagePopupLayout.parseRgb(BlobcraftConfig.get().messagePopupColor),
				0.7f
		);
		int color = MessagePopupLayout.withAlpha(rgb, 1f);
		String glyph = "◆";
		int textX = getX() + (getWidth() - 6) / 2;
		int textY = getY() + (getHeight() - 8) / 2;
		graphics.text(Minecraft.getInstance().font, glyph, textX, textY, color, true);
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput narration) {
		defaultButtonNarrationText(narration);
	}
}
