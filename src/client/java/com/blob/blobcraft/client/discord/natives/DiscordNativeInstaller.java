package com.blob.blobcraft.client.discord.natives;

import com.blob.blobcraft.Blobcraft;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Ensures {@code <gameDir>/blobcraft/discord/} exists and every expected native matches the
 * copies bundled in the mod JAR. Works for both Loom {@code run/} (dev) and {@code .minecraft} (prod)
 * because it uses {@link FabricLoader#getGameDir()}.
 */
public final class DiscordNativeInstaller {
	private DiscordNativeInstaller() {
	}

	/**
	 * Verifies or extracts all platform natives. Returns the extract directory.
	 */
	public static Path verifyOrExtract() throws IOException {
		Path gameDir = FabricLoader.getInstance().getGameDir();
		Path extractDir = gameDir
				.resolve(DiscordNativeLayout.BLOBCRAFT_DIR)
				.resolve(DiscordNativeLayout.DISCORD_DIR);

		Files.createDirectories(extractDir);

		DiscordNativeLayout.PlatformFiles layout = DiscordNativeLayout.forCurrentPlatform();
		Map<String, String> hashes = new LinkedHashMap<>();
		boolean anyExtracted = false;

		for (String fileName : layout.fileNames()) {
			String resourcePath = layout.classpathResource(fileName);
			Path target = extractDir.resolve(fileName);

			ResourceDigest expected = digestClasspathResource(resourcePath);
			hashes.put(fileName, expected.hex());

			if (Files.isRegularFile(target)) {
				String onDisk = digestFile(target);
				if (expected.hex().equalsIgnoreCase(onDisk) && Files.size(target) == expected.size()) {
					continue;
				}
				Blobcraft.LOGGER.warn(
						"Discord native mismatch or corrupt, re-extracting: {} (disk={}, expected={})",
						fileName,
						onDisk,
						expected.hex()
				);
			} else {
				Blobcraft.LOGGER.info("Discord native missing, extracting: {}", fileName);
			}

			extractResource(resourcePath, target);
			anyExtracted = true;

			String written = digestFile(target);
			if (!expected.hex().equalsIgnoreCase(written)) {
				throw new IOException("Extracted native failed hash check: " + fileName);
			}
		}

		writeManifest(extractDir, hashes);

		if (anyExtracted) {
			Blobcraft.LOGGER.info("Discord natives ready at {}", extractDir.toAbsolutePath());
		} else {
			Blobcraft.LOGGER.info("Discord natives verified at {}", extractDir.toAbsolutePath());
		}

		return extractDir;
	}

	private static void extractResource(String resourcePath, Path target) throws IOException {
		ClassLoader cl = DiscordNativeInstaller.class.getClassLoader();
		try (InputStream in = cl.getResourceAsStream(resourcePath)) {
			if (in == null) {
				throw new IOException("Missing bundled Discord native resource: " + resourcePath);
			}
			Path parent = target.getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
		}
	}

	private static ResourceDigest digestClasspathResource(String resourcePath) throws IOException {
		ClassLoader cl = DiscordNativeInstaller.class.getClassLoader();
		try (InputStream in = cl.getResourceAsStream(resourcePath)) {
			if (in == null) {
				throw new IOException("Missing bundled Discord native resource: " + resourcePath);
			}
			return digestStream(in);
		}
	}

	private static String digestFile(Path file) throws IOException {
		try (InputStream in = Files.newInputStream(file)) {
			return digestStream(in).hex();
		}
	}

	private static ResourceDigest digestStream(InputStream in) throws IOException {
		MessageDigest digest;
		try {
			digest = MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException e) {
			throw new IOException("SHA-256 not available", e);
		}

		long size = 0;
		try (DigestInputStream din = new DigestInputStream(in, digest)) {
			byte[] buf = new byte[8192];
			int read;
			while ((read = din.read(buf)) != -1) {
				size += read;
			}
		}

		return new ResourceDigest(HexFormat.of().formatHex(digest.digest()), size);
	}

	private static void writeManifest(Path extractDir, Map<String, String> hashes) throws IOException {
		Path manifest = extractDir.resolve("manifest.sha256");
		StringBuilder sb = new StringBuilder();
		sb.append("# BlobCraft Discord Social SDK natives\n");
		sb.append("# gameDir-relative: blobcraft/discord/\n");
		for (Map.Entry<String, String> entry : hashes.entrySet()) {
			sb.append(entry.getValue()).append("  ").append(entry.getKey()).append('\n');
		}
		Files.writeString(
				manifest,
				sb.toString(),
				StandardOpenOption.CREATE,
				StandardOpenOption.TRUNCATE_EXISTING,
				StandardOpenOption.WRITE
		);
	}

	private record ResourceDigest(String hex, long size) {
	}
}
