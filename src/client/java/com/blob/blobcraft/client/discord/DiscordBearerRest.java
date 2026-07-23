package com.blob.blobcraft.client.discord;

import com.google.gson.JsonObject;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/** Minimal player-Bearer REST operations shared by public and developer builds. */
final class DiscordBearerRest {
	private static final String API = "https://discord.com/api/v10";
	private static final HttpClient HTTP = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(15))
			.build();

	private DiscordBearerRest() {
	}

	static CompletableFuture<Void> linkChannel(String accessToken, long lobbyId, long channelId) {
		JsonObject body = new JsonObject();
		body.addProperty("channel_id", Long.toString(channelId));
		HttpRequest request = HttpRequest.newBuilder()
				.uri(URI.create(API + "/lobbies/" + lobbyId + "/channel-linking"))
				.timeout(Duration.ofSeconds(30))
				.header("Authorization", "Bearer " + accessToken)
				.header("User-Agent", "BlobCraft (Minecraft Mod)")
				.header("Content-Type", "application/json")
				.method("PATCH", HttpRequest.BodyPublishers.ofString(body.toString()))
				.build();
		return HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString())
				.thenApply(response -> {
					if (response.statusCode() < 200 || response.statusCode() >= 300) {
						throw new IllegalStateException(
								"HTTP " + response.statusCode() + ": " + response.body());
					}
					return null;
				});
	}
}
