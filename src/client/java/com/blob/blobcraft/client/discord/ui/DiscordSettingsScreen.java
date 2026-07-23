package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.config.BlobcraftConfig;
import com.blob.blobcraft.client.discord.DiscordBootstrap;
import com.blob.blobcraft.client.discord.DiscordSession;
import com.blob.blobcraft.client.discord.variant.DiscordDevFeatures;
import com.blob.blobcraft.client.presence.ProvisionalLobbySession;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Discord settings shell (Phase 2). Later phases add more entries here.
 */
public class DiscordSettingsScreen extends Screen {
	private final Screen parent;
	private final AtomicReference<List<DiscordSession.AudioDeviceInfo>> devices =
			new AtomicReference<>(List.of());
	private final AtomicReference<String> currentDeviceId = new AtomicReference<>("");
	private Button micButton;
	private Button unlinkButton;
	private int micIndex;
	private int accountStatusY;
	private final List<SectionHeader> sectionHeaders = new ArrayList<>();

	private record SectionHeader(int y, String text) {
	}

	public DiscordSettingsScreen(Screen parent) {
		super(Component.literal("Discord"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		BlobcraftConfig config = BlobcraftConfig.get();
		sectionHeaders.clear();
		int cx = this.width / 2;
		int y = this.height / 2 - (DiscordDevFeatures.isAvailable() ? 128 : 116);

		// --- Account: persistent link/unlink controls, before and after linking ---
		sectionHeaders.add(new SectionHeader(y, "Account"));
		y += 12;
		accountStatusY = y;
		y += 13;
		this.addRenderableWidget(Button.builder(Component.literal("Link Discord Account…"), button ->
				this.minecraft.gui.setScreen(new DiscordLinkScreen(this))
		).bounds(cx - 120, y, 118, 20).build());
		unlinkButton = this.addRenderableWidget(Button.builder(Component.literal("Unlink Account"), button -> {
			DiscordSession session = DiscordBootstrap.getSession();
			if (session != null) {
				session.unlink();
				DiscordOverlayRenderer.showNotice("Discord account unlinked");
			}
		}).bounds(cx + 2, y, 118, 20).build());
		y += 30;

		// --- General ---
		sectionHeaders.add(new SectionHeader(y, "General"));
		y += 12;
		this.addRenderableWidget(Button.builder(Component.literal("Rich Presence Config…"), button ->
				this.minecraft.gui.setScreen(new RichPresenceConfigScreen(this))
		).bounds(cx - 120, y, 240, 20).build());
		y += 24;

		this.addRenderableWidget(Button.builder(refreshIndicatorLabel(config), button -> {
			config.refreshIndicatorEnabled = !config.refreshIndicatorEnabled;
			BlobcraftConfig.save();
			button.setMessage(refreshIndicatorLabel(config));
		}).bounds(cx - 120, y, 240, 20).build());
		y += 24;

		this.addRenderableWidget(Button.builder(Component.literal("UI Config…"), button ->
				this.minecraft.gui.setScreen(new UiConfigScreen(this))
		).bounds(cx - 120, y, 240, 20).build());
		y += 30;

		// --- Voice ---
		sectionHeaders.add(new SectionHeader(y, "Voice"));
		y += 12;
		micButton = this.addRenderableWidget(Button.builder(Component.literal("Microphone: …"), button -> cycleMic())
				.bounds(cx - 120, y, 240, 20).build());
		y += 34;

		if (DiscordDevFeatures.isAvailable()) {
			sectionHeaders.add(new SectionHeader(y, "Developer"));
			y += 12;
			this.addRenderableWidget(Button.builder(Component.literal("Unlock Channels…"), button ->
					DiscordDevFeatures.openUnlockChannels(this.minecraft, this)
			).bounds(cx - 120, y, 240, 20).build());
			y += 26;
		}
		y += 6;

		this.addRenderableWidget(Button.builder(Component.literal("Done"), button -> onClose())
				.bounds(cx - 100, y, 200, 20).build());

		refreshDevices();
	}

	private void refreshDevices() {
		DiscordSession session = DiscordBootstrap.getSession();
		if (session == null || !session.isReady()) {
			micButton.setMessage(Component.literal("Microphone: Discord offline"));
			return;
		}
		session.getInputDevices(list -> this.minecraft.execute(() -> {
			List<DiscordSession.AudioDeviceInfo> next = new ArrayList<>();
			String defaultId = session.getDefaultAudioDeviceId();
			next.add(new DiscordSession.AudioDeviceInfo(
					defaultId == null || defaultId.isBlank() ? "default" : defaultId,
					"Default",
					true
			));
			if (list != null) {
				for (DiscordSession.AudioDeviceInfo d : list) {
					if (d == null || d.id() == null || d.id().isBlank()) {
						continue;
					}
					next.add(d);
				}
			}
			devices.set(next);
			session.getCurrentInputDevice(current -> this.minecraft.execute(() -> {
				String id = current != null ? current.id() : BlobcraftConfig.get().preferredInputDeviceId;
				currentDeviceId.set(id == null ? "" : id);
				micIndex = indexOfDevice(id);
				updateMicLabel();
			}));
		}));
	}

	private int indexOfDevice(String id) {
		List<DiscordSession.AudioDeviceInfo> list = devices.get();
		if (list.isEmpty()) {
			return 0;
		}
		if (id == null || id.isBlank()) {
			return 0;
		}
		for (int i = 0; i < list.size(); i++) {
			if (id.equals(list.get(i).id())) {
				return i;
			}
		}
		return 0;
	}

	private void cycleMic() {
		List<DiscordSession.AudioDeviceInfo> list = devices.get();
		if (list.isEmpty()) {
			refreshDevices();
			return;
		}
		micIndex = (micIndex + 1) % list.size();
		DiscordSession.AudioDeviceInfo chosen = list.get(micIndex);
		DiscordSession session = DiscordBootstrap.getSession();
		if (session == null || !session.isReady()) {
			return;
		}
		session.setInputDevice(chosen.id(), ok -> this.minecraft.execute(() -> {
			if (ok) {
				BlobcraftConfig.get().preferredInputDeviceId = chosen.id();
				BlobcraftConfig.save();
				currentDeviceId.set(chosen.id());
				updateMicLabel();
				DiscordOverlayRenderer.showNotice("Microphone: " + chosen.name());
			} else {
				DiscordOverlayRenderer.showNotice("Failed to set microphone");
				refreshDevices();
			}
		}));
	}

	private void updateMicLabel() {
		List<DiscordSession.AudioDeviceInfo> list = devices.get();
		if (list.isEmpty() || micIndex < 0 || micIndex >= list.size()) {
			micButton.setMessage(Component.literal("Microphone: …"));
			return;
		}
		DiscordSession.AudioDeviceInfo d = list.get(micIndex);
		String name = d.name() == null || d.name().isBlank() ? d.id() : d.name();
		if (name.length() > 28) {
			name = name.substring(0, 27) + "…";
		}
		micButton.setMessage(Component.literal("Mic: " + name));
	}

	private static Component refreshIndicatorLabel(BlobcraftConfig config) {
		return Component.literal("Server Check Indicator: " + (config.refreshIndicatorEnabled ? "ON" : "OFF"));
	}

	@Override
	public void tick() {
		super.tick();
		if (unlinkButton != null) {
			DiscordSession session = DiscordBootstrap.getSession();
			unlinkButton.active = session != null
					&& session.accountMode() != DiscordSession.AccountMode.NONE;
		}
	}

	private String accountStatusText() {
		DiscordSession session = DiscordBootstrap.getSession();
		if (session == null) {
			return "Account: Discord unavailable";
		}
		return switch (session.authPhase()) {
			case WORKING -> "Account: connecting…";
			case FAILED -> "Account: sign-in failed — " + session.authError();
			case READY -> session.accountMode() == DiscordSession.AccountMode.PROVISIONAL
					? "Account: Guest (" + session.getSelfDisplayName() + ")"
					: "Account: Linked as " + session.getSelfDisplayName();
			default -> "Account: not linked";
		};
	}

	private int accountStatusColor() {
		DiscordSession session = DiscordBootstrap.getSession();
		if (session == null) {
			return 0xFFED4245;
		}
		return switch (session.authPhase()) {
			case WORKING -> 0xFFFEE75C;
			case FAILED -> 0xFFED4245;
			case READY -> 0xFF57F287;
			default -> 0xFFB5BAC1;
		};
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		super.extractRenderState(graphics, mouseX, mouseY, delta);
		graphics.text(this.font, this.title, this.width / 2 - this.font.width(this.title) / 2, 40, 0xFFFFFFFF, true);

		for (SectionHeader header : sectionHeaders) {
			int textW = this.font.width(header.text());
			int tx = this.width / 2 - textW / 2;
			graphics.text(this.font, header.text(), tx, header.y(), 0xFF808790, true);
			int lineY = header.y() + 4;
			graphics.fill(this.width / 2 - 120, lineY, tx - 6, lineY + 1, 0x40FFFFFF);
			graphics.fill(tx + textW + 6, lineY, this.width / 2 + 120, lineY + 1, 0x40FFFFFF);
		}

		String status = accountStatusText();
		if (this.font.width(status) > 300) {
			status = status.substring(0, Math.min(status.length(), 90)) + "…";
		}
		graphics.text(this.font, status,
				this.width / 2 - this.font.width(status) / 2, accountStatusY, accountStatusColor(), true);
		if (DiscordDevFeatures.isAvailable()) {
			String hint = "Test: /send friend <name> <msg>  |  /send server <server> <channel> <msg>";
			graphics.text(this.font, Component.literal(hint),
					this.width / 2 - this.font.width(hint) / 2, this.height - 14, 0xFFAAAAAA, true);
		}

		// Mic level bar under the mic button.
		if (micButton != null) {
			int bx = micButton.getX();
			int by = micButton.getY() + 22;
			int bw = micButton.getWidth();
			int bh = 6;
			graphics.fill(bx, by, bx + bw, by + bh, 0xFF222222);
			float level = ProvisionalLobbySession.micLevel();
			int fill = Math.round(bw * Math.clamp(level, 0f, 1f));
			int color = level > 0.02f ? 0xFF55FF55 : 0xFF555555;
			graphics.fill(bx, by, bx + fill, by + bh, color);
		}
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(this.parent);
	}
}
