package com.blob.blobcraft.client.discord;

import com.blob.blobcraft.Blobcraft;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Cached Discord access snapshot (servers + linked channels) used by command completion.
 * Only channels with a live SDK LinkedLobby are retained.
 * <p>
 * Friend data is deliberately NOT cached here (or anywhere on disk): the friends list
 * is always fetched live from {@code GetRelationships}.
 */
public final class DiscordAccessCache {
	public static final long REFRESH_INTERVAL_MILLIS = 120_000L;
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final AtomicBoolean REFRESHING = new AtomicBoolean();
	private static final int MAX_GUILD_RETRIES = 2;
	private static final long MIN_RETRY_DELAY_MILLIS = 250L;
	private static final long MAX_RETRY_DELAY_MILLIS = 10_000L;
	/** Safety margin added on top of the server-suggested retry_after. */
	private static final long RETRY_BUFFER_MILLIS = 250L;
	/** Baseline spacing between consecutive guild channel fetches so we never burst the bucket. */
	private static final long GUILD_PACING_MILLIS = 500L;

	private static volatile Snapshot snapshot = Snapshot.empty();
	private static volatile long lastRefreshStartedAt;
	/** -1 while the guild list itself is still loading. */
	private static volatile int refreshGuildTotal = -1;
	private static volatile int refreshGuildsCompleted;

	private DiscordAccessCache() {
	}

	public static Path path() {
		return FabricLoader.getInstance().getGameDir()
				.resolve("blobcraft")
				.resolve("discord")
				.resolve("access-cache.json");
	}

	public static void load() {
		Path file = path();
		if (!Files.isRegularFile(file)) {
			snapshot = Snapshot.empty();
			return;
		}
		try {
			String raw = Files.readString(file, StandardCharsets.UTF_8);
			CacheData data = GSON.fromJson(raw, CacheData.class);
			snapshot = data == null ? Snapshot.empty() : data.toSnapshot();
			// Files written by older versions still carry a "friends" array on disk;
			// rewrite once so no friend data lingers there.
			if (raw.contains("\"friends\"")) {
				Blobcraft.LOGGER.info("Stripping legacy friend data from access-cache.json");
				save(snapshot);
			}
		} catch (IOException | RuntimeException error) {
			Blobcraft.LOGGER.warn("Failed to load Discord access cache", error);
			snapshot = Snapshot.empty();
		}
	}

	public static List<DiscordGuild> cachedGuilds() {
		return snapshot.guilds().stream().map(CachedGuild::guild).toList();
	}

	public static List<DiscordChannel> cachedChannels(long guildId) {
		return snapshot.guilds().stream()
				.filter(entry -> entry.guild().id() == guildId)
				.findFirst()
				.map(CachedGuild::channels)
				.orElse(List.of());
	}

	public static Optional<DiscordGuild> findGuild(String name) {
		List<DiscordGuild> matches = cachedGuilds().stream().filter(guild -> guild.matches(name)).toList();
		if (matches.size() == 1) {
			return Optional.of(matches.getFirst());
		}
		return cachedGuilds().stream()
				.filter(guild -> guild.name() != null && guild.name().equalsIgnoreCase(name))
				.findFirst();
	}

	public static Optional<DiscordChannel> findChannel(long guildId, String name) {
		List<DiscordChannel> matches = cachedChannels(guildId).stream()
				.filter(channel -> channel.matches(name))
				.toList();
		if (matches.size() == 1) {
			return Optional.of(matches.getFirst());
		}
		return cachedChannels(guildId).stream()
				.filter(channel -> channel.name() != null && channel.name().equalsIgnoreCase(name))
				.findFirst();
	}

	/** Conversation title ("Server · #channel") for the channel linked to the given lobby, if cached. */
	public static Optional<String> channelTitleForLobby(long lobbyId) {
		for (CachedGuild entry : snapshot.guilds()) {
			for (DiscordChannel channel : entry.channels()) {
				if (channel.linkedLobbyId() != null && channel.linkedLobbyId() == lobbyId) {
					String guildName = entry.guild().name();
					String titlePrefix = guildName == null || guildName.isBlank() ? "#" : guildName + " · #";
					return Optional.of(titlePrefix + channel.name());
				}
			}
		}
		return Optional.empty();
	}

	public static void refreshIfDue(DiscordSession session) {
		if (System.currentTimeMillis() - lastRefreshStartedAt >= REFRESH_INTERVAL_MILLIS) {
			refresh(session);
		}
	}

	/** True while a refresh is actively fetching guilds/channels. */
	public static boolean isRefreshInProgress() {
		return REFRESHING.get();
	}

	/** Total guild count for the in-progress refresh, or -1 while the guild list is still loading. */
	public static int refreshGuildTotal() {
		return refreshGuildTotal;
	}

	/** How many guilds of the in-progress refresh have had their channel fetch complete. */
	public static int refreshGuildsCompleted() {
		return refreshGuildsCompleted;
	}

	public static CompletableFuture<Void> refresh(DiscordSession session) {
		if (session == null || !session.isReady() || !REFRESHING.compareAndSet(false, true)) {
			return CompletableFuture.completedFuture(null);
		}
		lastRefreshStartedAt = System.currentTimeMillis();
		refreshGuildTotal = -1;
		refreshGuildsCompleted = 0;
		Blobcraft.LOGGER.info("Refreshing Discord access cache");

		Snapshot previous = snapshot;
		CompletableFuture<Void> done = session.fetchGuildsDetailed().thenCompose(guildResult -> {
			if (!guildResult.success()) {
				Blobcraft.LOGGER.warn(
						"Discord access cache refresh aborted (GetUserGuilds failed: {}) — keeping previous cache",
						guildResult.error());
				return CompletableFuture.completedFuture(null);
			}
			List<DiscordGuild> guilds = guildResult.value();
			refreshGuildTotal = guilds.size();

			List<CachedGuild> collected = new ArrayList<>();
			List<DiscordGuild> failed = new ArrayList<>();
			return fetchGuildsSequentially(session, guilds, 0, collected, failed)
					.thenApply(unused -> {
						finishRefresh(session, previous, collected, failed);
						return (Void) null;
					});
		});
		return done.whenComplete((unused, error) -> {
			REFRESHING.set(false);
			refreshGuildTotal = -1;
			refreshGuildsCompleted = 0;
			if (error != null) {
				Blobcraft.LOGGER.warn("Discord access cache refresh failed — keeping previous cache", error);
			}
		});
	}

	/**
	 * Fetches one guild's channels at a time (with rate-limit retries) so we don't burst
	 * every GetGuildChannels call at once and trip Discord's 429s.
	 */
	private static CompletableFuture<Void> fetchGuildsSequentially(
			DiscordSession session,
			List<DiscordGuild> guilds,
			int index,
			List<CachedGuild> collected,
			List<DiscordGuild> failed
	) {
		if (index >= guilds.size()) {
			return CompletableFuture.completedFuture(null);
		}
		DiscordGuild guild = guilds.get(index);
		return fetchChannelsWithRetry(session, guild, MAX_GUILD_RETRIES).thenCompose(result -> {
			if (result.success()) {
				List<DiscordChannel> linked = result.value().stream()
						.filter(channel -> channel.linkedLobbyId() != null)
						.toList();
				if (!linked.isEmpty()) {
					collected.add(new CachedGuild(guild, linked));
				}
			} else {
				failed.add(guild);
			}
			refreshGuildsCompleted = index + 1;
			if (index + 1 >= guilds.size()) {
				return CompletableFuture.completedFuture(null);
			}
			// Pace the next guild: baseline spacing normally, or the server-suggested
			// cooldown if this guild just exhausted its retries on a rate limit.
			long pause = result.success() || !result.retryable()
					? GUILD_PACING_MILLIS
					: Math.max(GUILD_PACING_MILLIS, retryDelayMillis(result.retryAfterSeconds()));
			return delayOnRenderThread(pause)
					.thenCompose(unused -> fetchGuildsSequentially(session, guilds, index + 1, collected, failed));
		});
	}

	private static long retryDelayMillis(float retryAfterSeconds) {
		return Math.clamp(
				(long) Math.ceil(retryAfterSeconds * 1000f) + RETRY_BUFFER_MILLIS,
				MIN_RETRY_DELAY_MILLIS,
				MAX_RETRY_DELAY_MILLIS);
	}

	/** Delay off-thread, then hop back to the render thread: SDK calls happen where runCallbacks runs. */
	private static CompletableFuture<Void> delayOnRenderThread(long millis) {
		Executor executor = CompletableFuture.delayedExecutor(millis, TimeUnit.MILLISECONDS, Minecraft.getInstance());
		return CompletableFuture.supplyAsync(() -> null, executor);
	}

	private static CompletableFuture<DiscordSession.FetchResult<List<DiscordChannel>>> fetchChannelsWithRetry(
			DiscordSession session,
			DiscordGuild guild,
			int retriesLeft
	) {
		return session.fetchChannelsDetailed(guild.id()).thenCompose(result -> {
			if (result.success() || !result.retryable() || retriesLeft <= 0) {
				return CompletableFuture.completedFuture(result);
			}
			long delayMillis = retryDelayMillis(result.retryAfterSeconds());
			Blobcraft.LOGGER.info(
					"GetGuildChannels for \"{}\" is retryable ({}) — retrying in {} ms ({} attempt(s) left)",
					guild.name(), result.error(), delayMillis, retriesLeft);
			return delayOnRenderThread(delayMillis)
					.thenCompose(unused -> fetchChannelsWithRetry(session, guild, retriesLeft - 1));
		});
	}

	private static void finishRefresh(
			DiscordSession session,
			Snapshot previous,
			List<CachedGuild> collected,
			List<DiscordGuild> failed
	) {
		// A guild whose fetch failed even after retries keeps its previous cached entry
		// so a transient failure never degrades a good on-disk cache.
		int reused = 0;
		for (DiscordGuild guild : failed) {
			Optional<CachedGuild> previousEntry = previous.guilds().stream()
					.filter(entry -> entry.guild().id() == guild.id())
					.findFirst();
			if (previousEntry.isPresent()) {
				Blobcraft.LOGGER.warn(
						"Channel fetch for \"{}\" failed after retries — keeping its previous cached channels",
						guild.name());
				collected.add(previousEntry.get());
				reused++;
			} else {
				Blobcraft.LOGGER.warn(
						"Channel fetch for \"{}\" failed after retries and it has no previous cache entry — skipped this refresh",
						guild.name());
			}
		}
		Snapshot refreshed = new Snapshot(System.currentTimeMillis(), collected);
		snapshot = refreshed;
		save(refreshed);
		Blobcraft.LOGGER.info(
				"Discord access cache ready: {} servers, {} linked channels{}",
				refreshed.guilds().size(),
				refreshed.guilds().stream().mapToInt(entry -> entry.channels().size()).sum(),
				failed.isEmpty() ? ""
						: " (" + failed.size() + " guild(s) failed; " + reused + " reused previous data)"
		);
	}

	private static void save(Snapshot value) {
		Path file = path();
		try {
			Files.createDirectories(file.getParent());
			try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
				GSON.toJson(CacheData.fromSnapshot(value), writer);
			}
		} catch (IOException error) {
			Blobcraft.LOGGER.warn("Failed to save Discord access cache", error);
		}
	}

	private record Snapshot(long updatedAt, List<CachedGuild> guilds) {
		private Snapshot {
			guilds = List.copyOf(guilds);
		}

		static Snapshot empty() {
			return new Snapshot(0L, List.of());
		}
	}

	private record CachedGuild(DiscordGuild guild, List<DiscordChannel> channels) {
		private CachedGuild {
			channels = List.copyOf(channels);
		}
	}

	private static final class CacheData {
		long updatedAt;
		List<GuildData> guilds = new ArrayList<>();

		static CacheData fromSnapshot(Snapshot snapshot) {
			CacheData data = new CacheData();
			data.updatedAt = snapshot.updatedAt();
			data.guilds = snapshot.guilds().stream().map(GuildData::fromCached).toList();
			return data;
		}

		Snapshot toSnapshot() {
			List<CachedGuild> cachedGuilds = guilds == null ? List.of()
					: guilds.stream().map(GuildData::toCached).toList();
			return new Snapshot(updatedAt, cachedGuilds);
		}
	}

	private static final class GuildData {
		long id;
		String name = "";
		List<ChannelData> channels = new ArrayList<>();

		static GuildData fromCached(CachedGuild cached) {
			GuildData data = new GuildData();
			data.id = cached.guild().id();
			data.name = cached.guild().name();
			data.channels = cached.channels().stream().map(ChannelData::fromChannel).toList();
			return data;
		}

		CachedGuild toCached() {
			List<DiscordChannel> cachedChannels = channels == null ? List.of()
					: channels.stream().map(ChannelData::toChannel).toList();
			return new CachedGuild(new DiscordGuild(id, name), cachedChannels);
		}
	}

	private static final class ChannelData {
		long id;
		String name = "";
		int type;
		boolean linkable;
		boolean publicWritable;
		Long linkedLobbyId;

		static ChannelData fromChannel(DiscordChannel channel) {
			ChannelData data = new ChannelData();
			data.id = channel.id();
			data.name = channel.name();
			data.type = channel.type();
			data.linkable = channel.linkable();
			data.publicWritable = channel.publicWritable();
			data.linkedLobbyId = channel.linkedLobbyId();
			return data;
		}

		DiscordChannel toChannel() {
			return new DiscordChannel(id, name, type, linkable, publicWritable, linkedLobbyId);
		}
	}

}
