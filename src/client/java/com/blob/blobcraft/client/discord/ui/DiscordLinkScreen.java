package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.config.BlobcraftConfig;
import com.blob.blobcraft.client.discord.DiscordBootstrap;
import com.blob.blobcraft.client.discord.DiscordSession;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * "Link Discord Account" popup: a fully opaque gray card with a colorful accent,
 * shown on first launch and reachable any time from Discord settings.
 * <p>
 * Offers the OAuth link flow, the guest (provisional account) fallback, and the
 * error/retry state for failed or timed-out authorization attempts.
 */
public class DiscordLinkScreen extends Screen {
	private static final int PANEL_W = 288;
	private static final int PANEL_H = 206;

	private static final int PANEL_FILL = 0xFF2B2D31;
	private static final int PANEL_EDGE = 0xFF1E1F22;
	private static final int PANEL_INNER = 0xFF3F4147;
	private static final int BLURPLE = 0xFF5865F2;
	private static final int BLURPLE_HOVER = 0xFF4752C4;
	private static final int GRAY_BUTTON = 0xFF4E5058;
	private static final int GRAY_BUTTON_HOVER = 0xFF6D6F78;
	private static final int TEXT_MUTED = 0xFFB5BAC1;
	private static final int TEXT_GREEN = 0xFF57F287;
	private static final int TEXT_YELLOW = 0xFFFEE75C;
	private static final int TEXT_RED = 0xFFED4245;
	private static final int PINK = 0xFFEB459E;

	private static boolean promptShownThisSession;

	private final Screen parent;
	private PanelButton linkButton;
	private PanelButton guestButton;
	private PanelButton laterButton;
	private DiscordSession.AuthPhase lastPhase;

	public DiscordLinkScreen(Screen parent) {
		super(Component.literal("Link Discord Account"));
		this.parent = parent;
	}

	/** True when the first-launch popup should auto-open on the title screen. */
	public static boolean shouldShowFirstLaunch() {
		return !promptShownThisSession
				&& "unset".equals(BlobcraftConfig.get().discordAccountMode)
				&& DiscordBootstrap.getSession() != null;
	}

	public static void markFirstLaunchShown() {
		promptShownThisSession = true;
	}

	/** Lets the Reset Mod flow re-arm the first-launch popup. */
	public static void resetFirstLaunchPrompt() {
		promptShownThisSession = false;
	}

	private int panelX() {
		return (this.width - PANEL_W) / 2;
	}

	private int panelY() {
		return (this.height - PANEL_H) / 2;
	}

	@Override
	protected void init() {
		int px = panelX();
		int py = panelY();
		int bw = PANEL_W - 48;

		linkButton = this.addRenderableWidget(new PanelButton(
				px + 24, py + 134, bw, 22,
				"Link Discord Account", BLURPLE, BLURPLE_HOVER, () -> {
			DiscordSession session = DiscordBootstrap.getSession();
			if (session != null) {
				session.beginLinkDiscord();
			}
		}));
		guestButton = this.addRenderableWidget(new PanelButton(
				px + 24, py + 160, bw - 76, 20,
				"Continue as Guest", GRAY_BUTTON, GRAY_BUTTON_HOVER, () -> {
			DiscordSession session = DiscordBootstrap.getSession();
			if (session != null) {
				session.beginProvisional();
			}
		}));
		laterButton = this.addRenderableWidget(new PanelButton(
				px + 24 + bw - 70, py + 160, 70, 20,
				"Not Now", GRAY_BUTTON, GRAY_BUTTON_HOVER, this::onClose));
		syncToPhase();
	}

	@Override
	public void tick() {
		super.tick();
		syncToPhase();
	}

	private void syncToPhase() {
		DiscordSession session = DiscordBootstrap.getSession();
		DiscordSession.AuthPhase phase = session == null ? null : session.authPhase();
		if (phase == lastPhase) {
			return;
		}
		lastPhase = phase;
		boolean working = phase == DiscordSession.AuthPhase.WORKING;
		boolean ready = phase == DiscordSession.AuthPhase.READY;
		linkButton.active = session != null && !working && !ready;
		guestButton.active = session != null && !working && !ready;
		linkButton.setLabel(phase == DiscordSession.AuthPhase.FAILED ? "Retry" : "Link Discord Account");
		laterButton.setLabel(ready ? "Done" : "Not Now");
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		// Dim whatever is behind, then draw the fully opaque card.
		graphics.fill(0, 0, this.width, this.height, 0x90000000);

		int px = panelX();
		int py = panelY();

		graphics.fill(px - 2, py - 2, px + PANEL_W + 2, py + PANEL_H + 2, PANEL_EDGE);
		graphics.fill(px, py, px + PANEL_W, py + PANEL_H, PANEL_FILL);
		graphics.fill(px + 1, py + PANEL_H - 1, px + PANEL_W - 1, py + PANEL_H, PANEL_INNER);

		// Colorful accent strip along the top (blurple -> pink).
		int strips = 24;
		int stripW = PANEL_W / strips;
		for (int i = 0; i < strips; i++) {
			int color = blend(BLURPLE, PINK, i / (float) (strips - 1));
			int x0 = px + i * stripW;
			int x1 = i == strips - 1 ? px + PANEL_W : x0 + stripW;
			graphics.fill(x0, py, x1, py + 5, color);
		}

		String titleText = "Link Discord Account";
		graphics.text(this.font, titleText, px + (PANEL_W - this.font.width(titleText)) / 2, py + 16, 0xFFFFFFFF, true);

		String subtitle = "Bring your Discord friends into Minecraft.";
		graphics.text(this.font, subtitle, px + (PANEL_W - this.font.width(subtitle)) / 2, py + 32, TEXT_MUTED, true);

		int bulletX = px + 40;
		drawBullet(graphics, bulletX, py + 52, TEXT_GREEN, "Friends list & direct messages");
		drawBullet(graphics, bulletX, py + 66, BLURPLE, "Lobby chat with nearby players");
		drawBullet(graphics, bulletX, py + 80, PINK, "Voice calls in shared lobbies");

		String guestNote = "No Discord? Guest mode keeps all of the above.";
		graphics.text(this.font, guestNote, px + (PANEL_W - this.font.width(guestNote)) / 2, py + 98, TEXT_MUTED, true);

		drawStatusLine(graphics, px, py + 116);

		super.extractRenderState(graphics, mouseX, mouseY, delta);

		String footer = "You can link or unlink anytime in BlobCraft settings.";
		graphics.text(this.font, footer, px + (PANEL_W - this.font.width(footer)) / 2, py + PANEL_H - 16, 0xFF80848E, true);
	}

	private void drawBullet(GuiGraphicsExtractor graphics, int x, int y, int dotColor, String text) {
		graphics.fill(x, y + 1, x + 6, y + 7, dotColor);
		graphics.text(this.font, text, x + 12, y, 0xFFE8EAED, true);
	}

	private void drawStatusLine(GuiGraphicsExtractor graphics, int px, int y) {
		DiscordSession session = DiscordBootstrap.getSession();
		String text;
		int color;
		if (session == null) {
			text = "Discord is unavailable in this session.";
			color = TEXT_RED;
		} else {
			switch (session.authPhase()) {
				case WORKING -> {
					text = "Connecting to Discord… check your browser.";
					color = TEXT_YELLOW;
				}
				case READY -> {
					text = session.accountMode() == DiscordSession.AccountMode.PROVISIONAL
							? "Connected as guest: " + session.getSelfDisplayName()
							: "Linked as " + session.getSelfDisplayName();
					color = TEXT_GREEN;
				}
				case FAILED -> {
					text = truncateToWidth(session.authError(), PANEL_W - 24);
					color = TEXT_RED;
				}
				default -> {
					text = "Not connected yet.";
					color = TEXT_MUTED;
				}
			}
		}
		graphics.text(this.font, text, px + (PANEL_W - this.font.width(text)) / 2, y, color, true);
	}

	private String truncateToWidth(String text, int maxWidth) {
		if (text == null) {
			return "";
		}
		if (this.font.width(text) <= maxWidth) {
			return text;
		}
		String out = text;
		while (out.length() > 1 && this.font.width(out + "…") > maxWidth) {
			out = out.substring(0, out.length() - 1);
		}
		return out + "…";
	}

	private static int blend(int a, int b, float t) {
		int ar = (a >> 16) & 0xFF;
		int ag = (a >> 8) & 0xFF;
		int ab = a & 0xFF;
		int br = (b >> 16) & 0xFF;
		int bg = (b >> 8) & 0xFF;
		int bb = b & 0xFF;
		int r = Math.round(ar + (br - ar) * t);
		int g = Math.round(ag + (bg - ag) * t);
		int bl = Math.round(ab + (bb - ab) * t);
		return 0xFF000000 | (r << 16) | (g << 8) | bl;
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(this.parent);
	}

	/** Flat, opaque, colored button matching the card style. */
	private final class PanelButton extends AbstractWidget {
		private final int fill;
		private final int hoverFill;
		private final Runnable onPress;
		private String label;

		PanelButton(int x, int y, int width, int height, String label, int fill, int hoverFill, Runnable onPress) {
			super(x, y, width, height, Component.literal(label));
			this.label = label;
			this.fill = fill;
			this.hoverFill = hoverFill;
			this.onPress = onPress;
		}

		void setLabel(String label) {
			this.label = label;
			setMessage(Component.literal(label));
		}

		@Override
		public void onClick(MouseButtonEvent event, boolean doubleClick) {
			if (this.active) {
				onPress.run();
			}
		}

		@Override
		protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
			int color = !this.active ? 0xFF3A3C42 : isHoveredOrFocused() ? hoverFill : fill;
			graphics.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), 0xFF1E1F22);
			graphics.fill(getX() + 1, getY() + 1, getX() + getWidth() - 1, getY() + getHeight() - 1, color);
			int textColor = this.active ? 0xFFFFFFFF : 0xFF9A9CA3;
			int tx = getX() + (getWidth() - DiscordLinkScreen.this.font.width(label)) / 2;
			int ty = getY() + (getHeight() - 8) / 2;
			graphics.text(DiscordLinkScreen.this.font, label, tx, ty, textColor, true);
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput narration) {
			defaultButtonNarrationText(narration);
		}
	}
}
