package com.blob.blobcraft.client.mixin;

import com.blob.blobcraft.client.presence.PresenceBootstrap;
import com.blob.blobcraft.client.presence.PresenceRoster;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Marks tab-list entries that match a BlobCraft presence room member by Minecraft username.
 */
@Mixin(PlayerTabOverlay.class)
public abstract class PlayerTabOverlayPresenceMixin {
	private static final int MARKER_COLOR = 0x55FF55;

	@ModifyReturnValue(method = "getNameForDisplay", at = @At("RETURN"))
	private Component blobcraft$markPresenceMembers(Component original, PlayerInfo playerInfo) {
		if (original == null || playerInfo == null || playerInfo.getProfile() == null) {
			return original;
		}
		PresenceRoster roster = PresenceBootstrap.roster();
		if (roster == null || !roster.isConnected() || roster.size() == 0) {
			return original;
		}
		String username = playerInfo.getProfile().name();
		if (username == null || username.isBlank() || !roster.hasMinecraftUsername(username)) {
			return original;
		}
		MutableComponent marker = Component.literal("● ")
				.setStyle(Style.EMPTY.withColor(TextColor.fromRgb(MARKER_COLOR)));
		return marker.append(original.copy());
	}
}
