package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.Blobcraft;
import com.blob.blobcraft.client.discord.DiscordBootstrap;
import com.blob.blobcraft.client.discord.DiscordChannel;
import com.blob.blobcraft.client.discord.DiscordSession;
import com.blob.blobcraft.client.discord.bot.BotCredentialsStore;
import com.blob.blobcraft.client.discord.bot.DiscordBotRest;
import com.blob.blobcraft.client.discord.bot.UnlockedChannelStore;
import com.blob.blobcraft.client.discord.bot.UnlockedChannelStore.AllowlistedMember;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Util;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Phase 4: paste a local bot token, pick guild channels, allow-list members, provision lobbies.
 */
public class UnlockChannelsScreen extends Screen {
	private final Screen parent;

	private DiscordBotRest bot;
	private DiscordBotRest.BotUser botUser;
	private List<DiscordBotRest.BotGuild> guilds = List.of();
	private DiscordBotRest.BotGuild selectedGuild;
	private final Map<Long, List<AllowlistedMember>> allowLists = new HashMap<>();
	private final Set<Long> checkedChannels = new HashSet<>();

	private boolean tokenValidated;
	private boolean busy;
	private String statusMessage = "";
	private String gateError = "";

	private EditBox tokenBox;
	private Button confirmTokenButton;
	private Button openInviteGateButton;
	private Button changeTokenButton;
	private Button openInviteButton;
	private Button leaveServerButton;
	private Button guildButton;
	private Button unlockButton;
	private EditBox memberBox;
	private ChannelList channelList;
	private GuildPopup guildPopup;

	private String memberPreview = "Paste a Discord user ID";
	private DiscordBotRest.BotUser lookedUpUser;
	private String pendingLookupText = "";
	private long lookupReadyAtMs;
	private int lookupSeq;
	private final AtomicInteger unlockProgress = new AtomicInteger();

	public UnlockChannelsScreen(Screen parent) {
		super(Component.literal("Unlock Channels"));
		this.parent = parent;
		UnlockedChannelStore.load();
		for (UnlockedChannelStore.UnlockedChannel c : UnlockedChannelStore.all()) {
			allowLists.put(c.channelId, new ArrayList<>(c.members));
		}
	}

	@Override
	protected void init() {
		clearWidgets();
		this.tokenValidated = false;
		this.bot = null;
		this.botUser = null;
		this.guilds = List.of();
		this.selectedGuild = null;
		this.checkedChannels.clear();
		this.gateError = "";
		this.statusMessage = "";
		this.lookedUpUser = null;
		this.memberPreview = "Paste a Discord user ID";

		Optional<String> saved = BotCredentialsStore.loadToken();
		buildTokenGate();
		if (saved.isPresent()) {
			this.tokenBox.setValue(saved.get());
			validateExistingToken(saved.get());
		}
	}

	private void rebuild() {
		clearWidgets();
		this.channelList = null;
		this.guildPopup = null;
		if (tokenValidated) {
			buildMainChrome();
			layoutMain();
		} else {
			buildTokenGate();
		}
	}

	private void buildTokenGate() {
		int cx = this.width / 2;
		int y = this.height / 2 - 20;

		this.tokenBox = new EditBox(this.font, cx - 140, y, 280, 20, Component.literal("Bot token"));
		this.tokenBox.setMaxLength(200);
		this.tokenBox.setHint(Component.literal("Bot token"));
		this.tokenBox.addFormatter((text, first) ->
				FormattedCharSequence.forward("•".repeat(Math.max(0, text.length())), Style.EMPTY));
		this.addRenderableWidget(this.tokenBox);

		this.confirmTokenButton = this.addRenderableWidget(Button.builder(Component.literal("Confirm"), b -> confirmToken())
				.bounds(cx - 140, y + 28, 135, 20).build());
		this.openInviteGateButton = this.addRenderableWidget(Button.builder(Component.literal("Open Invite"), b -> openInvite())
				.bounds(cx + 5, y + 28, 135, 20).build());
		this.openInviteGateButton.visible = false;

		this.addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose())
				.bounds(cx - 100, y + 56, 200, 20).build());
	}

	private void buildMainChrome() {
		this.changeTokenButton = this.addRenderableWidget(Button.builder(Component.literal("Change token"), b -> {
			BotCredentialsStore.clear();
			this.tokenValidated = false;
			this.bot = null;
			rebuild();
		}).bounds(8, 8, 110, 20).build());

		this.openInviteButton = this.addRenderableWidget(Button.builder(Component.literal("Open Invite"), b -> openInvite())
				.bounds(122, 8, 100, 20).build());

		this.leaveServerButton = this.addRenderableWidget(Button.builder(Component.literal("Leave server"), b -> leaveSelectedGuild())
				.bounds(226, 8, 100, 20).build());

		this.guildButton = this.addRenderableWidget(Button.builder(Component.literal("Select server…"), b -> toggleGuildPopup())
				.bounds(this.width / 2 - 200, 40, 200, 20).build());

		int listH = Math.min((int) (this.height * 0.45), 180);
		int listY = (this.height - listH) / 2;
		this.channelList = new ChannelList(this.minecraft, 220, listH, listY, 20);
		this.channelList.updateSizeAndPosition(220, listH, listY, this.width / 2 - 210);
		this.addRenderableWidget(this.channelList);

		this.memberBox = new EditBox(this.font, this.width / 2 + 30, listY + listH / 2, 160, 20, Component.literal("Member ID"));
		this.memberBox.setMaxLength(32);
		this.memberBox.setHint(Component.literal("Discord user ID"));
		this.memberBox.setResponder(this::onMemberTextChanged);
		this.addRenderableWidget(this.memberBox);

		this.unlockButton = this.addRenderableWidget(Button.builder(Component.literal("Unlock Selected"), b -> unlockSelected())
				.bounds(this.width / 2 - 100, this.height - 48, 200, 20).build());

		this.addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose())
				.bounds(8, this.height - 28, 80, 20).build());
	}

	private void layoutMain() {
		if (this.guildButton != null) {
			String label = selectedGuild == null ? "Select server…" : selectedGuild.name();
			this.guildButton.setMessage(Component.literal(truncate(label, 28)));
		}
		if (this.channelList != null && selectedGuild != null) {
			refreshChannelRows();
		}
	}

	private void validateExistingToken(String token) {
		setBusy(true);
		this.statusMessage = "Validating saved bot token…";
		DiscordBotRest rest = new DiscordBotRest(token);
		rest.fetchBotUser().thenCompose(user -> rest.fetchGuilds().thenApply(g -> Map.entry(user, g)))
				.whenComplete((pair, err) -> this.minecraft.execute(() -> {
					setBusy(false);
					if (err != null || pair == null) {
						BotCredentialsStore.clear();
						this.tokenValidated = false;
						rebuild();
						this.gateError = formatBotError(err);
						return;
					}
					if (pair.getValue().isEmpty()) {
						this.tokenValidated = false;
						rebuild();
						this.gateError = "Please add your bot to a server";
						if (openInviteGateButton != null) {
							openInviteGateButton.visible = true;
						}
						return;
					}
					onTokenOk(rest, pair.getKey(), pair.getValue());
				}));
	}

	private void confirmToken() {
		if (busy || tokenBox == null) {
			return;
		}
		String token = tokenBox.getValue().trim();
		if (token.isEmpty()) {
			gateError = "Bot doesn't exist";
			return;
		}
		setBusy(true);
		gateError = "";
		DiscordBotRest rest = new DiscordBotRest(token);
		rest.fetchBotUser()
				.thenCompose(user -> rest.fetchGuilds().thenApply(g -> Map.entry(user, g)))
				.whenComplete((pair, err) -> this.minecraft.execute(() -> {
					setBusy(false);
					if (err != null || pair == null) {
						gateError = formatBotError(err);
						if (openInviteGateButton != null) {
							openInviteGateButton.visible = gateError.contains("add your bot");
						}
						return;
					}
					if (pair.getValue().isEmpty()) {
						gateError = "Please add your bot to a server";
						if (openInviteGateButton != null) {
							openInviteGateButton.visible = true;
						}
						return;
					}
					BotCredentialsStore.saveToken(token);
					onTokenOk(rest, pair.getKey(), pair.getValue());
				}));
	}

	private void onTokenOk(DiscordBotRest rest, DiscordBotRest.BotUser user, List<DiscordBotRest.BotGuild> guildList) {
		this.bot = rest;
		this.botUser = user;
		this.guilds = guildList;
		this.tokenValidated = true;
		this.gateError = "";
		this.statusMessage = "Bot ready: " + user.displayName();
		rebuild();
		if (!guilds.isEmpty()) {
			selectGuild(guilds.getFirst());
		}
	}

	private static String formatBotError(Throwable err) {
		Throwable root = err;
		while (root != null && root.getCause() != null && root.getCause() != root) {
			root = root.getCause();
		}
		if (root instanceof DiscordBotRest.DiscordHttpException http) {
			if (http.isUnauthorized() || http.isNotFound()) {
				return "Bot doesn't exist";
			}
			return "Discord error: HTTP " + http.status();
		}
		return "Bot doesn't exist";
	}

	private void selectGuild(DiscordBotRest.BotGuild guild) {
		this.selectedGuild = guild;
		this.guildPopup = null;
		layoutMain();
		if (bot == null || guild == null) {
			return;
		}
		setBusy(true);
		statusMessage = "Loading channels…";
		bot.fetchGuildChannels(guild.id()).whenComplete((channels, err) -> this.minecraft.execute(() -> {
			setBusy(false);
			if (err != null) {
				statusMessage = "Failed to load channels: " + err.getMessage();
				return;
			}
			statusMessage = channels.size() + " text channels";
			if (channelList != null) {
				List<ChannelRow> rows = new ArrayList<>();
				for (DiscordBotRest.BotChannel ch : channels) {
					allowLists.computeIfAbsent(ch.id(), id -> new ArrayList<>());
					rows.add(new ChannelRow(ch));
				}
				channelList.replaceEntries(rows);
			}
		}));
	}

	private void refreshChannelRows() {
		// no-op; rows refreshed on guild select
	}

	private void toggleGuildPopup() {
		if (guildPopup != null) {
			removeWidget(guildPopup);
			guildPopup = null;
			return;
		}
		if (guilds.isEmpty()) {
			statusMessage = "Please add your bot to a server";
			return;
		}
		int listH = Math.min(120, guilds.size() * 20 + 4);
		guildPopup = new GuildPopup(this.minecraft, 200, listH, 62, 20);
		guildPopup.updateSizeAndPosition(200, listH, 62, this.width / 2 - 200);
		List<GuildRow> rows = new ArrayList<>();
		for (DiscordBotRest.BotGuild g : guilds) {
			rows.add(new GuildRow(g));
		}
		guildPopup.replaceEntries(rows);
		this.addRenderableWidget(guildPopup);
	}

	private void onMemberTextChanged(String text) {
		pendingLookupText = text == null ? "" : text.trim();
		lookedUpUser = null;
		if (pendingLookupText.isEmpty()) {
			memberPreview = "Paste a Discord user ID";
			lookupReadyAtMs = 0;
			return;
		}
		if (!pendingLookupText.matches("\\d{5,32}")) {
			memberPreview = "No account found";
			lookupReadyAtMs = 0;
			return;
		}
		memberPreview = "Looking up…";
		lookupReadyAtMs = Util.getMillis() + 250;
	}

	@Override
	public void tick() {
		super.tick();
		if (lookupReadyAtMs > 0 && Util.getMillis() >= lookupReadyAtMs && bot != null) {
			lookupReadyAtMs = 0;
			final String idText = pendingLookupText;
			final int seq = ++lookupSeq;
			long userId;
			try {
				userId = Long.parseLong(idText);
			} catch (NumberFormatException e) {
				memberPreview = "No account found";
				return;
			}
			bot.fetchUser(userId).whenComplete((opt, err) -> this.minecraft.execute(() -> {
				if (seq != lookupSeq) {
					return;
				}
				if (opt == null || opt.isEmpty()) {
					lookedUpUser = null;
					memberPreview = "No account found";
				} else {
					lookedUpUser = opt.get();
					memberPreview = lookedUpUser.displayName() + " (@" + lookedUpUser.username() + ")";
				}
			}));
		}
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (memberBox != null && memberBox.isFocused()
				&& (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER)) {
			addLookedUpMember();
			return true;
		}
		return super.keyPressed(event);
	}

	private void addLookedUpMember() {
		if (lookedUpUser == null) {
			statusMessage = "No account found — enter a valid Discord user ID";
			return;
		}
		if (checkedChannels.isEmpty()) {
			statusMessage = "Check one or more channels first";
			return;
		}
		AllowlistedMember member = new AllowlistedMember(
				lookedUpUser.id(),
				lookedUpUser.username(),
				lookedUpUser.displayName(),
				lookedUpUser.avatarUrl()
		);
		for (Long channelId : checkedChannels) {
			List<AllowlistedMember> list = allowLists.computeIfAbsent(channelId, id -> new ArrayList<>());
			list.removeIf(m -> m.userId == member.userId);
			list.add(member);
		}
		if (memberBox != null) {
			memberBox.setValue("");
		}
		lookedUpUser = null;
		memberPreview = "Paste a Discord user ID";
		statusMessage = "Added " + member.label() + " to " + checkedChannels.size() + " channel(s)";
		if (channelList != null) {
			for (ChannelRow row : channelList.children().stream().map(e -> (ChannelRow) e).toList()) {
				row.refreshTooltip();
			}
		}
	}

	private void unlockSelected() {
		if (busy || bot == null || selectedGuild == null) {
			return;
		}
		DiscordSession session = DiscordBootstrap.getSession();
		if (session == null || !session.isReady()) {
			statusMessage = "Discord Social SDK is not ready — log in first";
			return;
		}
		long setupUserId = session.getSelfUserId();
		if (setupUserId == 0L) {
			statusMessage = "Could not resolve your Discord user id";
			return;
		}
		List<ChannelRow> selected = channelList == null ? List.of()
				: channelList.children().stream()
				.map(e -> (ChannelRow) e)
				.filter(r -> checkedChannels.contains(r.channel.id()))
				.toList();
		if (selected.isEmpty()) {
			statusMessage = "Select at least one channel";
			return;
		}
		setBusy(true);
		unlockProgress.set(0);
		statusMessage = "Unlocking 0/" + selected.size() + "…";
		unlockNext(selected, 0, setupUserId, session);
	}

	private void unlockNext(List<ChannelRow> selected, int index, long setupUserId, DiscordSession session) {
		if (index >= selected.size()) {
			setBusy(false);
			statusMessage = "Unlocked " + selected.size() + " channel(s)";
			return;
		}
		ChannelRow row = selected.get(index);
		DiscordBotRest.BotChannel channel = row.channel;
		List<AllowlistedMember> members = allowLists.getOrDefault(channel.id(), List.of());
		List<Long> memberIds = members.stream().map(m -> m.userId).toList();

		session.fetchChannels(selectedGuild.id()).thenCompose(sdkChannels -> {
			Long existingLobby = sdkChannels.stream()
					.filter(c -> c.id() == channel.id())
					.map(c -> c.linkedLobbyId())
					.filter(id -> id != null && id != 0L)
					.findFirst()
					.orElse(null);
			if (existingLobby != null) {
				Blobcraft.LOGGER.info("Channel #{} already linked to lobby {} — reclaiming", channel.name(), existingLobby);
				long lobbyId = existingLobby;
				return bot.ensureLobbyMembers(lobbyId, setupUserId, memberIds)
						.thenApply(v -> new UnlockOutcome(new DiscordBotRest.CreatedLobby(lobbyId, ""), null));
			}

			String secret = DiscordBotRest.newLobbySecret();
			return bot.createLobby(secret, setupUserId, memberIds)
					.thenCompose(created -> session.linkChannelToLobbyFuture(created.lobbyId(), channel.id())
							.thenCompose(linkErr -> {
								if (linkErr == null) {
									return CompletableFuture.completedFuture(new UnlockOutcome(created, null));
								}
								if (!linkErr.toLowerCase().contains("already linked")) {
									bot.deleteLobby(created.lobbyId()).exceptionally(e -> null);
									return CompletableFuture.completedFuture(new UnlockOutcome(created, linkErr));
								}
								// Race / prior partial unlock: discover live link and adopt it.
								return session.fetchChannels(selectedGuild.id()).thenCompose(again -> {
									Long live = again.stream()
											.filter(c -> c.id() == channel.id())
											.map(c -> c.linkedLobbyId())
											.filter(id -> id != null && id != 0L)
											.findFirst()
											.orElse(null);
									if (live == null) {
										return CompletableFuture.completedFuture(new UnlockOutcome(created, linkErr));
									}
									Blobcraft.LOGGER.info(
											"Adopting existing linked lobby {} for #{} (discarding new lobby {})",
											live, channel.name(), created.lobbyId()
									);
									CompletableFuture<Void> cleanup = bot.deleteLobby(created.lobbyId())
											.exceptionally(e -> null);
									return cleanup.thenCompose(v -> bot.ensureLobbyMembers(live, setupUserId, memberIds))
											.thenApply(v -> new UnlockOutcome(
													new DiscordBotRest.CreatedLobby(live, ""), null));
								});
							}));
		}).whenComplete((outcome, err) -> this.minecraft.execute(() -> {
			if (err != null) {
				Blobcraft.LOGGER.error("Unlock failed for #{}", channel.name(), err);
				statusMessage = "Failed on #" + channel.name() + ": " + rootMessage(err);
				setBusy(false);
				return;
			}
			if (outcome.linkError() != null) {
				statusMessage = "Failed on #" + channel.name() + ": " + outcome.linkError();
				setBusy(false);
				return;
			}
			DiscordBotRest.CreatedLobby created = outcome.lobby();
			UnlockedChannelStore.UnlockedChannel saved = new UnlockedChannelStore.UnlockedChannel();
			saved.guildId = selectedGuild.id();
			saved.guildName = selectedGuild.name();
			saved.channelId = channel.id();
			saved.channelName = channel.name();
			saved.lobbyId = created.lobbyId();
			saved.secret = created.secret() == null ? "" : created.secret();
			saved.members = new ArrayList<>(members);
			UnlockedChannelStore.upsert(saved);

			int done = unlockProgress.incrementAndGet();
			statusMessage = "Unlocking " + done + "/" + selected.size() + "…";
			unlockNext(selected, index + 1, setupUserId, session);
		}));
	}

	private record UnlockOutcome(DiscordBotRest.CreatedLobby lobby, String linkError) {
	}

	private void leaveSelectedGuild() {
		if (busy || bot == null || selectedGuild == null) {
			return;
		}
		setBusy(true);
		long guildId = selectedGuild.id();
		bot.leaveGuild(guildId).whenComplete((v, err) -> this.minecraft.execute(() -> {
			setBusy(false);
			if (err != null) {
				statusMessage = "Leave failed: " + rootMessage(err);
				return;
			}
			guilds = guilds.stream().filter(g -> g.id() != guildId).toList();
			selectedGuild = null;
			if (channelList != null) {
				channelList.replaceEntries(List.of());
			}
			if (guilds.isEmpty()) {
				statusMessage = "Please add your bot to a server";
				tokenValidated = true;
				layoutMain();
			} else {
				selectGuild(guilds.getFirst());
			}
		}));
	}

	private void openInvite() {
		Util.getPlatform().openUri(DiscordBotRest.inviteUrl());
	}

	private void setBusy(boolean value) {
		this.busy = value;
		if (confirmTokenButton != null) {
			confirmTokenButton.active = !value;
		}
		if (unlockButton != null) {
			unlockButton.active = !value;
		}
		if (guildButton != null) {
			guildButton.active = !value;
		}
	}

	private static String rootMessage(Throwable err) {
		Throwable root = err;
		while (root.getCause() != null && root.getCause() != root) {
			root = root.getCause();
		}
		return root.getMessage() == null ? root.toString() : root.getMessage();
	}

	private static String truncate(String s, int max) {
		if (s == null) {
			return "";
		}
		return s.length() <= max ? s : s.substring(0, max - 1) + "…";
	}

	private static String memberTooltip(List<AllowlistedMember> members) {
		if (members == null || members.isEmpty()) {
			return "No allow-listed members";
		}
		StringBuilder sb = new StringBuilder();
		int show = Math.min(3, members.size());
		for (int i = 0; i < show; i++) {
			if (i > 0) {
				sb.append(", ");
			}
			sb.append(members.get(i).label());
		}
		int extra = members.size() - show;
		if (extra > 0) {
			sb.append(" +").append(extra);
		}
		return sb.toString();
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		super.extractRenderState(graphics, mouseX, mouseY, delta);
		graphics.text(this.font, this.title, this.width / 2 - this.font.width(this.title) / 2, 12, 0xFFFFFFFF, true);

		if (!tokenValidated) {
			String line1 = "Create a Bot on the same Discord app as BlobCraft, then paste its token.";
			String line2 = "The bot needs Manage Server invite (Manage Channels, View, Send).";
			graphics.text(this.font, line1, this.width / 2 - this.font.width(line1) / 2, this.height / 2 - 55, 0xFFCCCCCC, true);
			graphics.text(this.font, line2, this.width / 2 - this.font.width(line2) / 2, this.height / 2 - 42, 0xFFAAAAAA, true);
			if (gateError != null && !gateError.isEmpty()) {
				graphics.text(this.font, gateError, this.width / 2 - this.font.width(gateError) / 2, this.height / 2 + 90, 0xFFFF5555, true);
			}
			return;
		}

		if (botUser != null) {
			String chip = botUser.displayName() + " · " + DiscordBotRest.maskToken(BotCredentialsStore.loadToken().orElse(""));
			graphics.text(this.font, chip, this.width - 8 - this.font.width(chip), 12, 0xFF88FF88, true);
		}

		if (memberBox != null) {
			graphics.text(this.font, "Paste Members", memberBox.getX(), memberBox.getY() - 28, 0xFFFFFFFF, true);
			graphics.text(this.font, memberPreview, memberBox.getX(), memberBox.getY() - 14, 0xFFDDDDDD, true);
			String hint = "Enter adds to checked channels";
			graphics.text(this.font, hint, memberBox.getX(), memberBox.getY() + 24, 0xFF888888, true);
		}

		if (statusMessage != null && !statusMessage.isEmpty()) {
			graphics.text(
					this.font,
					statusMessage,
					this.width / 2 - this.font.width(statusMessage) / 2,
					this.height - 68,
					0xFFCCCCCC,
					true
			);
		}
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(this.parent);
	}

	private final class ChannelList extends ObjectSelectionList<ChannelRow> {
		ChannelList(Minecraft mc, int width, int height, int y, int itemHeight) {
			super(mc, width, height, y, itemHeight);
		}

		@Override
		public int getRowWidth() {
			return this.width - 12;
		}
	}

	private final class ChannelRow extends ObjectSelectionList.Entry<ChannelRow> {
		private final DiscordBotRest.BotChannel channel;

		ChannelRow(DiscordBotRest.BotChannel channel) {
			this.channel = channel;
			refreshTooltip();
		}

		void refreshTooltip() {
			List<AllowlistedMember> members = allowLists.getOrDefault(channel.id(), List.of());
			// Tooltips on list entries: drawn via setTooltip on a phantom — use narration / hover in extract
		}

		@Override
		public Component getNarration() {
			return Component.literal(channel.name());
		}

		@Override
		public void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean hovered, float delta) {
			boolean checked = checkedChannels.contains(channel.id());
			String mark = checked ? "[x] #" : "[ ] #";
			String label = mark + channel.name();
			graphics.text(UnlockChannelsScreen.this.font, label, getContentX() + 2, getContentY() + 4, 0xFFFFFFFF, false);
			if (hovered) {
				List<AllowlistedMember> members = allowLists.getOrDefault(channel.id(), List.of());
				String tip = memberTooltip(members);
				int tipW = UnlockChannelsScreen.this.font.width(tip);
				int tx = mouseX + 8;
				int ty = mouseY - 12;
				graphics.fill(tx - 2, ty - 2, tx + tipW + 2, ty + 10, 0xCC000000);
				graphics.text(UnlockChannelsScreen.this.font, tip, tx, ty, 0xFFFFFFAA, false);
			}
		}

		@Override
		public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
			if (checkedChannels.contains(channel.id())) {
				checkedChannels.remove(channel.id());
			} else {
				checkedChannels.add(channel.id());
			}
			return true;
		}
	}

	private final class GuildPopup extends ObjectSelectionList<GuildRow> {
		GuildPopup(Minecraft mc, int width, int height, int y, int itemHeight) {
			super(mc, width, height, y, itemHeight);
		}

		@Override
		public int getRowWidth() {
			return this.width - 12;
		}
	}

	private final class GuildRow extends ObjectSelectionList.Entry<GuildRow> {
		private final DiscordBotRest.BotGuild guild;

		GuildRow(DiscordBotRest.BotGuild guild) {
			this.guild = guild;
		}

		@Override
		public Component getNarration() {
			return Component.literal(guild.name());
		}

		@Override
		public void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean hovered, float delta) {
			int color = hovered ? 0xFFFFFF55 : 0xFFFFFFFF;
			graphics.text(UnlockChannelsScreen.this.font, guild.name(), getContentX() + 4, getContentY() + 4, color, false);
		}

		@Override
		public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
			selectGuild(guild);
			if (guildPopup != null) {
				UnlockChannelsScreen.this.removeWidget(guildPopup);
				guildPopup = null;
			}
			return true;
		}
	}
}
