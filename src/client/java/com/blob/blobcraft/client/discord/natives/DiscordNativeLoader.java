package com.blob.blobcraft.client.discord.natives;

import com.blob.blobcraft.Blobcraft;
import com.blob.blobcraft.client.discord.jna.CDiscord;
import com.sun.jna.Native;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Loads the extracted Discord partner SDK into the current JVM via JNA.
 */
public final class DiscordNativeLoader {
	private static CDiscord library;

	private DiscordNativeLoader() {
	}

	public static synchronized CDiscord load(Path extractDir) {
		if (library != null) {
			return library;
		}

		DiscordNativeLayout.PlatformFiles layout = DiscordNativeLayout.forCurrentPlatform();

		String dependency = layout.dependencyLibraryFileName();
		if (dependency != null) {
			Path depPath = extractDir.resolve(dependency).toAbsolutePath().normalize();
			if (!Files.isRegularFile(depPath)) {
				throw new IllegalStateException("Missing Discord dependency native: " + depPath);
			}
			System.load(depPath.toString());
			Blobcraft.LOGGER.info("Loaded Discord dependency native: {}", depPath.getFileName());
		}

		Path mainPath = extractDir.resolve(layout.mainLibraryFileName()).toAbsolutePath().normalize();
		if (!Files.isRegularFile(mainPath)) {
			throw new IllegalStateException("Missing Discord main native: " + mainPath);
		}

		library = Native.load(mainPath.toString(), CDiscord.class);
		Blobcraft.LOGGER.info("Loaded Discord Social SDK via JNA: {}", mainPath.getFileName());
		return library;
	}

	public static synchronized CDiscord get() {
		if (library == null) {
			throw new IllegalStateException("Discord Social SDK has not been loaded yet");
		}
		return library;
	}

	public static synchronized boolean isLoaded() {
		return library != null;
	}
}
