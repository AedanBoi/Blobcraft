package com.blob.blobcraft.client.mixin;

import com.blob.blobcraft.client.discord.DiscordBootstrap;
import com.blob.blobcraft.client.discord.DiscordSession;
import com.blob.blobcraft.client.discord.VoiceCallManager;
import com.blob.blobcraft.client.discord.ui.BlobcraftMenuScreen;
import com.blob.blobcraft.client.discord.ui.ChatHubScreen;
import com.blob.blobcraft.client.discord.ui.ChatHubSquareButton;
import com.blob.blobcraft.client.presence.ProvisionalLobbySession;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PauseScreen.class)
public abstract class PauseScreenMixin extends Screen {
	protected PauseScreenMixin(Component title) {
		super(title);
	}

	@Inject(method = "init", at = @At("RETURN"))
	private void blobcraft$addMenuButton(CallbackInfo ci) {
		int x = this.width / 2 - 102;
		int y = this.height / 4 + 144;
		this.addRenderableWidget(Button.builder(Component.literal("Blobcraft"), button ->
				this.minecraft.gui.setScreen(new BlobcraftMenuScreen(this))
		).bounds(x, y, 204, 20).build());

		Screen pause = this;
		this.addRenderableWidget(new ChatHubSquareButton(8, this.height - 28, 20, 20, () ->
				this.minecraft.gui.setScreen(new ChatHubScreen(pause, true))
		));

		if (ProvisionalLobbySession.isInLobby()) {
			this.addRenderableWidget(Button.builder(Component.literal("Leave Lobby"), button -> {
				ProvisionalLobbySession.leaveLobby("pause menu");
				this.minecraft.gui.setScreen(new PauseScreen(true));
			}).bounds(this.width - 110, this.height - 28, 100, 20).build());
		}

		DiscordSession session = DiscordBootstrap.getSession();
		if (session != null && session.isReady() && session.voiceCalls().hasActiveCall()) {
			VoiceCallManager voice = session.voiceCalls();
			int centerX = this.width / 2;
			int buttonY = this.height - 28;
			// Deafen toggles both states, so refresh both labels after either click.
			Button[] buttons = new Button[2];
			buttons[0] = Button.builder(blobcraft$muteLabel(voice), b -> {
				voice.toggleSelfMute();
				blobcraft$refreshVoiceLabels(voice, buttons);
			}).bounds(centerX - 85, buttonY, 80, 20).build();
			buttons[1] = Button.builder(blobcraft$deafenLabel(voice), b -> {
				voice.toggleSelfDeaf();
				blobcraft$refreshVoiceLabels(voice, buttons);
			}).bounds(centerX + 5, buttonY, 80, 20).build();
			this.addRenderableWidget(buttons[0]);
			this.addRenderableWidget(buttons[1]);
		}
	}

	@Unique
	private static void blobcraft$refreshVoiceLabels(VoiceCallManager voice, Button[] buttons) {
		buttons[0].setMessage(blobcraft$muteLabel(voice));
		buttons[1].setMessage(blobcraft$deafenLabel(voice));
	}

	@Unique
	private static Component blobcraft$muteLabel(VoiceCallManager voice) {
		return Component.literal(voice.snapshot().selfMute() ? "Unmute" : "Mute");
	}

	@Unique
	private static Component blobcraft$deafenLabel(VoiceCallManager voice) {
		return Component.literal(voice.snapshot().selfDeaf() ? "Undeafen" : "Deafen");
	}
}
