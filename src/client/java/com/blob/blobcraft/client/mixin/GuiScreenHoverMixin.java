package com.blob.blobcraft.client.mixin;

import com.blob.blobcraft.client.discord.ui.PopOutMouseInteraction;
import com.blob.blobcraft.client.discord.ui.VoiceOverlayRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

/**
 * While the direct-mouse-interaction toggle is on, menus should not show hover feedback
 * (slot highlights, button hover, tooltips) for areas covered by a pop-out chat panel.
 * Also masks hover under the voice overlay while pause-screen editing is active.
 * Feeds the screen an off-screen cursor position during rendering when the real cursor
 * sits over a panel; the Discord overlays still receive the real position.
 */
@Mixin(Gui.class)
public abstract class GuiScreenHoverMixin {
	@ModifyArgs(
			method = "extractRenderState",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/client/gui/screens/Screen;extractRenderStateWithTooltipAndSubtitles(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V"
			)
	)
	private void blobcraft$maskHoverUnderPopOuts(Args args) {
		Screen screen = Minecraft.getInstance().gui.screen();
		int mouseX = args.get(1);
		int mouseY = args.get(2);
		if (PopOutMouseInteraction.coversPoint(screen, mouseX, mouseY)
				|| VoiceOverlayRenderer.coversPoint(screen, mouseX, mouseY)) {
			args.set(1, -10000);
			args.set(2, -10000);
		}
	}
}
