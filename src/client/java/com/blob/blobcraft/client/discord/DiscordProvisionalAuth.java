package com.blob.blobcraft.client.discord;

import com.blob.blobcraft.client.config.BlobcraftConfig;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/**
 * Fetches provisional (guest) Discord tokens from the BlobCraft Cloudflare Worker.
 * <p>
 * The Worker holds the application's bot token and calls Discord's
 * {@code POST /partner-sdk/token/bot} endpoint with the player's Minecraft UUID as the
 * {@code external_user_id}. Tokens are short-lived by design and are never persisted —
 * {@link DiscordSession} refreshes them in memory as needed.
 */
public final class DiscordProvisionalAuth {
	private static final HttpClient HTTP = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(15))
			.build();

	private DiscordProvisionalAuth() {
	}

	public record TokenResponse(String accessToken, long expiresInSeconds) {
	}

	/** Derives the Worker's HTTPS base URL from the configured presence WebSocket URL. */
	public static String httpBaseFromConfig() {
		String ws = BlobcraftConfig.get().presenceWsUrl;
		if (ws == null || ws.isBlank()) {
			return "";
		}
		String base = ws.trim();
		if (base.regionMatches(true, 0, "wss://", 0, 6)) {
			base = "https://" + base.substring(6);
		} else if (base.regionMatches(true, 0, "ws://", 0, 5)) {
			base = "http://" + base.substring(5);
		}
		while (base.endsWith("/")) {
			base = base.substring(0, base.length() - 1);
		}
		return base;
	}

	public static CompletableFuture<TokenResponse> fetchToken(String httpBase, String externalUserId, String displayName) {
		JsonObject body = new JsonObject();
		body.addProperty("externalUserId", externalUserId);
		body.addProperty("displayName", displayName == null ? "" : displayName);

		HttpRequest request = HttpRequest.newBuilder()
				.uri(URI.create(httpBase + "/provisional-token"))
				.timeout(Duration.ofSeconds(30))
				.header("Content-Type", "application/json")
				.header("User-Agent", "BlobCraft (Minecraft Mod)")
				.POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
				.build();

		return HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString())
				.thenApply(response -> {
					if (response.statusCode() < 200 || response.statusCode() >= 300) {
						throw new IllegalStateException("HTTP " + response.statusCode() + ": " + trim(response.body()));
					}
					JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
					String token = json.has("access_token") ? json.get("access_token").getAsString() : "";
					long expiresIn = json.has("expires_in") ? json.get("expires_in").getAsLong() : 3600L;
					return new TokenResponse(token, expiresIn);
				});
	}

	private static String trim(String body) {
		if (body == null) {
			return "";
		}
		return body.length() > 200 ? body.substring(0, 200) + "…" : body;
	}
}
