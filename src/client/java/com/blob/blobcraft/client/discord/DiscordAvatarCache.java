package com.blob.blobcraft.client.discord;

import com.blob.blobcraft.Blobcraft;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Downloads Discord CDN avatars off-thread and registers them as dynamic textures.
 */
public final class DiscordAvatarCache {
	private static final HttpClient HTTP = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(8))
			.followRedirects(HttpClient.Redirect.NORMAL)
			.build();

	private static final Map<Long, AvatarTexture> TEXTURES = new ConcurrentHashMap<>();
	private static final Set<Long> IN_FLIGHT = ConcurrentHashMap.newKeySet();
	private static final Set<Long> FAILED = ConcurrentHashMap.newKeySet();

	private DiscordAvatarCache() {
	}

	public static Optional<AvatarTexture> get(long userId) {
		return Optional.ofNullable(TEXTURES.get(userId));
	}

	/**
	 * Ensures an avatar texture for {@code userId} is loading or already available.
	 * Safe to call repeatedly; downloads only once per user.
	 */
	public static void request(long userId, String avatarUrl) {
		if (userId == 0L || avatarUrl == null || avatarUrl.isBlank()) {
			return;
		}
		if (TEXTURES.containsKey(userId) || FAILED.contains(userId) || !IN_FLIGHT.add(userId)) {
			return;
		}
		Thread.startVirtualThread(() -> downloadAndRegister(userId, avatarUrl));
	}

	private static void downloadAndRegister(long userId, String avatarUrl) {
		try {
			HttpRequest request = HttpRequest.newBuilder(URI.create(avatarUrl))
					.timeout(Duration.ofSeconds(12))
					.header("User-Agent", "BlobCraft/1.0")
					.GET()
					.build();
			HttpResponse<byte[]> response = HTTP.send(request, HttpResponse.BodyHandlers.ofByteArray());
			if (response.statusCode() < 200 || response.statusCode() >= 300) {
				Blobcraft.LOGGER.warn("Avatar download for {} failed: HTTP {}", userId, response.statusCode());
				FAILED.add(userId);
				return;
			}
			byte[] body = response.body();
			if (body == null || body.length == 0) {
				FAILED.add(userId);
				return;
			}
			NativeImage image = NativeImage.read(body);
			int imageWidth = image.getWidth();
			int imageHeight = image.getHeight();
			Minecraft mc = Minecraft.getInstance();
			mc.execute(() -> {
				try {
					Identifier id = Identifier.fromNamespaceAndPath("blobcraft", "avatar/" + Long.toUnsignedString(userId));
					DynamicTexture texture = new DynamicTexture(() -> "blobcraft-avatar-" + userId, image);
					mc.getTextureManager().register(id, texture);
					TEXTURES.put(userId, new AvatarTexture(id, imageWidth, imageHeight));
					FAILED.remove(userId);
				} catch (RuntimeException error) {
					image.close();
					FAILED.add(userId);
					Blobcraft.LOGGER.warn("Failed to register avatar texture for {}", userId, error);
				} finally {
					IN_FLIGHT.remove(userId);
				}
			});
		} catch (IOException | InterruptedException | RuntimeException error) {
			IN_FLIGHT.remove(userId);
			FAILED.add(userId);
			Blobcraft.LOGGER.warn("Failed to download avatar for {}", userId, error);
			if (error instanceof InterruptedException) {
				Thread.currentThread().interrupt();
			}
		}
	}

	public record AvatarTexture(Identifier id, int width, int height) {
	}
}
