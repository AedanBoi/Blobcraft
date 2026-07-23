package com.blob.blobcraft.client.discord.bot;

import com.blob.blobcraft.client.discord.DiscordClientId;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Discord REST client authenticated with a bot token (same application as Social SDK Client ID).
 */
public final class DiscordBotRest {
	private static final String API = "https://discord.com/api/v10";
	/** View Channel | Send Messages | Manage Channels */
	public static final long BOT_INVITE_PERMISSIONS = 16L | 2048L | 1024L;

	private static final HttpClient HTTP = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(15))
			.build();
	private static final ExecutorService EXEC = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "blobcraft-discord-bot-http");
		t.setDaemon(true);
		return t;
	});

	private final String botToken;

	public DiscordBotRest(String botToken) {
		this.botToken = botToken == null ? "" : botToken.trim();
	}

	public static String inviteUrl() {
		return "https://discord.com/api/oauth2/authorize?client_id="
				+ DiscordClientId.CLIENT_ID
				+ "&scope=bot&permissions="
				+ BOT_INVITE_PERMISSIONS;
	}

	public CompletableFuture<BotUser> fetchBotUser() {
		return getAsync("/users/@me").thenApply(body -> {
			JsonObject o = JsonParser.parseString(body).getAsJsonObject();
			return parseUser(o);
		});
	}

	public CompletableFuture<List<BotGuild>> fetchGuilds() {
		return getAsync("/users/@me/guilds").thenApply(body -> {
			JsonArray arr = JsonParser.parseString(body).getAsJsonArray();
			List<BotGuild> list = new ArrayList<>();
			for (JsonElement el : arr) {
				JsonObject o = el.getAsJsonObject();
				list.add(new BotGuild(
						parseLong(o.get("id")),
						text(o, "name")
				));
			}
			return list;
		});
	}

	public CompletableFuture<List<BotChannel>> fetchGuildChannels(long guildId) {
		return getAsync("/guilds/" + guildId + "/channels").thenApply(body -> {
			JsonArray arr = JsonParser.parseString(body).getAsJsonArray();
			List<BotChannel> list = new ArrayList<>();
			for (JsonElement el : arr) {
				JsonObject o = el.getAsJsonObject();
				int type = o.has("type") ? o.get("type").getAsInt() : -1;
				// 0 = GUILD_TEXT, 5 = GUILD_ANNOUNCEMENT
				if (type != 0 && type != 5) {
					continue;
				}
				list.add(new BotChannel(
						parseLong(o.get("id")),
						text(o, "name"),
						type
				));
			}
			list.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
			return list;
		});
	}

	public CompletableFuture<Optional<BotUser>> fetchUser(long userId) {
		return getAsync("/users/" + userId)
				.thenApply(body -> Optional.of(parseUser(JsonParser.parseString(body).getAsJsonObject())))
				.exceptionally(ex -> Optional.empty());
	}

	public CompletableFuture<CreatedLobby> createLobby(
			String secret,
			long setupUserId,
			List<Long> memberIds
	) {
		JsonObject body = new JsonObject();
		JsonObject metadata = new JsonObject();
		metadata.addProperty("blobcraft", "1");
		metadata.addProperty("secret", secret);
		body.add("metadata", metadata);
		body.addProperty("idle_timeout_seconds", 604800);

		JsonArray members = new JsonArray();
		JsonObject setup = new JsonObject();
		setup.addProperty("id", Long.toString(setupUserId));
		setup.addProperty("flags", 1); // CanLinkLobby
		members.add(setup);
		if (memberIds != null) {
			for (Long id : memberIds) {
				if (id == null || id == setupUserId) {
					continue;
				}
				JsonObject m = new JsonObject();
				m.addProperty("id", Long.toString(id));
				m.addProperty("flags", 0);
				members.add(m);
			}
		}
		body.add("members", members);

		return postAsync("/lobbies", body.toString()).thenCompose(resp -> {
			JsonObject o = JsonParser.parseString(resp).getAsJsonObject();
			long lobbyId = parseLong(o.get("id"));
			CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
			// Ensure members exist (create body may be capped)
			List<Long> all = new ArrayList<>();
			all.add(setupUserId);
			if (memberIds != null) {
				all.addAll(memberIds);
			}
			for (Long id : all) {
				if (id == null) {
					continue;
				}
				int flags = id == setupUserId ? 1 : 0;
				chain = chain.thenCompose(v -> putMember(lobbyId, id, flags));
			}
			return chain.thenApply(v -> new CreatedLobby(lobbyId, secret));
		});
	}

	public CompletableFuture<Void> putMember(long lobbyId, long userId, int flags) {
		JsonObject body = new JsonObject();
		body.addProperty("flags", flags);
		return putAsync("/lobbies/" + lobbyId + "/members/" + userId, body.toString())
				.thenApply(r -> null);
	}

	/** Ensure setup user (CanLinkLobby) and friends are members of an existing lobby. */
	public CompletableFuture<Void> ensureLobbyMembers(long lobbyId, long setupUserId, List<Long> memberIds) {
		CompletableFuture<Void> chain = putMember(lobbyId, setupUserId, 1);
		if (memberIds != null) {
			for (Long id : memberIds) {
				if (id == null || id == setupUserId) {
					continue;
				}
				chain = chain.thenCompose(v -> putMember(lobbyId, id, 0));
			}
		}
		return chain;
	}

	public CompletableFuture<Void> deleteLobby(long lobbyId) {
		return requestAsync("DELETE", "/lobbies/" + lobbyId, null, "Bot " + botToken)
				.thenApply(r -> null);
	}

	public CompletableFuture<Void> linkChannelBearer(String bearerAccessToken, long lobbyId, long channelId) {
		JsonObject body = new JsonObject();
		body.addProperty("channel_id", Long.toString(channelId));
		return requestAsync(
				"PATCH",
				"/lobbies/" + lobbyId + "/channel-linking",
				body.toString(),
				"Bearer " + bearerAccessToken
		).thenApply(r -> null);
	}

	public CompletableFuture<Void> leaveGuild(long guildId) {
		return requestAsync("DELETE", "/users/@me/guilds/" + guildId, null, "Bot " + botToken)
				.thenApply(r -> null);
	}

	private CompletableFuture<String> getAsync(String path) {
		return requestAsync("GET", path, null, "Bot " + botToken);
	}

	private CompletableFuture<String> postAsync(String path, String jsonBody) {
		return requestAsync("POST", path, jsonBody, "Bot " + botToken);
	}

	private CompletableFuture<String> putAsync(String path, String jsonBody) {
		return requestAsync("PUT", path, jsonBody, "Bot " + botToken);
	}

	private CompletableFuture<String> requestAsync(String method, String path, String jsonBody, String authHeader) {
		return CompletableFuture.supplyAsync(() -> {
			try {
				HttpRequest.Builder b = HttpRequest.newBuilder()
						.uri(URI.create(API + path))
						.timeout(Duration.ofSeconds(30))
						.header("Authorization", authHeader)
						.header("User-Agent", "BlobCraft (Minecraft Mod)")
						.header("Content-Type", "application/json");
				if (jsonBody == null || method.equals("GET") || method.equals("DELETE")) {
					b.method(method, HttpRequest.BodyPublishers.noBody());
				} else {
					b.method(method, HttpRequest.BodyPublishers.ofString(jsonBody));
				}
				HttpResponse<String> resp = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
				if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
					throw new DiscordHttpException(resp.statusCode(), resp.body());
				}
				return resp.body() == null ? "" : resp.body();
			} catch (DiscordHttpException e) {
				throw e;
			} catch (IOException | InterruptedException e) {
				if (e instanceof InterruptedException) {
					Thread.currentThread().interrupt();
				}
				throw new RuntimeException(e);
			}
		}, EXEC);
	}

	private static BotUser parseUser(JsonObject o) {
		long id = parseLong(o.get("id"));
		String username = text(o, "username");
		String globalName = o.has("global_name") && !o.get("global_name").isJsonNull()
				? o.get("global_name").getAsString()
				: "";
		String avatar = o.has("avatar") && !o.get("avatar").isJsonNull()
				? o.get("avatar").getAsString()
				: null;
		String avatarUrl = avatar == null
				? ""
				: "https://cdn.discordapp.com/avatars/" + id + "/" + avatar + ".png?size=64";
		String display = globalName.isBlank() ? username : globalName;
		return new BotUser(id, username, display, avatarUrl);
	}

	private static String text(JsonObject o, String key) {
		return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : "";
	}

	private static long parseLong(JsonElement el) {
		if (el == null || el.isJsonNull()) {
			return 0L;
		}
		return Long.parseLong(el.getAsString());
	}

	public static String newLobbySecret() {
		return "blobcraft-" + UUID.randomUUID().toString().replace("-", "");
	}

	public static String maskToken(String token) {
		if (token == null || token.length() < 12) {
			return "****";
		}
		return token.substring(0, 6) + "…" + token.substring(token.length() - 4);
	}

	public record BotUser(long id, String username, String displayName, String avatarUrl) {
	}

	public record BotGuild(long id, String name) {
	}

	public record BotChannel(long id, String name, int type) {
	}

	public record CreatedLobby(long lobbyId, String secret) {
	}

	public static final class DiscordHttpException extends RuntimeException {
		private final int status;

		public DiscordHttpException(int status, String body) {
			super("HTTP " + status + ": " + (body == null ? "" : body));
			this.status = status;
		}

		public int status() {
			return status;
		}

		public boolean isUnauthorized() {
			return status == 401 || status == 403;
		}

		public boolean isNotFound() {
			return status == 404;
		}
	}
}
