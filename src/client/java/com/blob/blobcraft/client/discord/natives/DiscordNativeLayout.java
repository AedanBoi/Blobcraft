package com.blob.blobcraft.client.discord.natives;

import com.sun.jna.Platform;

import java.util.List;

/**
 * Maps the current OS to the Discord Social SDK release natives we ship and extract.
 */
public final class DiscordNativeLayout {
	public static final String RESOURCE_ROOT = "discordSDK/discord_social_sdk";
	public static final String BLOBCRAFT_DIR = "blobcraft";
	public static final String DISCORD_DIR = "discord";

	private DiscordNativeLayout() {
	}

	public static PlatformFiles forCurrentPlatform() {
		if (Platform.isWindows()) {
			return new PlatformFiles(
					"discord_partner_sdk.dll",
					"discord_krisp.dll",
					RESOURCE_ROOT + "/bin/release",
					List.of(
							"discord_partner_sdk.dll",
							"discord_krisp.dll",
							"krisp-bvc-o-pro-v3.kef",
							"krisp-nc-o-lite-v1.kef",
							"krisp-nc-o-med-v7.kef",
							"krisp-nc-o-nb-v2.kef",
							"krisp-vad-o-v2.kef"
					)
			);
		}
		if (Platform.isMac()) {
			return new PlatformFiles(
					"libdiscord_partner_sdk.dylib",
					"libdiscord_krisp.dylib",
					RESOURCE_ROOT + "/lib/release",
					List.of(
							"libdiscord_partner_sdk.dylib",
							"libdiscord_krisp.dylib",
							"krisp-bvc-o-pro-v3.kef",
							"krisp-nc-o-lite-v1.kef",
							"krisp-nc-o-med-v7.kef",
							"krisp-nc-o-nb-v2.kef",
							"krisp-vad-o-v2.kef"
					)
			);
		}
		if (Platform.isLinux()) {
			return new PlatformFiles(
					"libdiscord_partner_sdk.so",
					null,
					RESOURCE_ROOT + "/lib/release",
					List.of("libdiscord_partner_sdk.so")
			);
		}
		throw new UnsupportedOperationException("Discord Social SDK natives are not bundled for this OS");
	}

	public record PlatformFiles(
			String mainLibraryFileName,
			String dependencyLibraryFileName,
			String classpathDirectory,
			List<String> fileNames
	) {
		public String classpathResource(String fileName) {
			return classpathDirectory + "/" + fileName;
		}
	}
}
