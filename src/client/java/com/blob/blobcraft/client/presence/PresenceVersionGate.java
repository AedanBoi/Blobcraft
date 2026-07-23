package com.blob.blobcraft.client.presence;

import com.blob.blobcraft.Blobcraft;
import com.blob.blobcraft.client.config.BlobcraftConfig;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Fetches a remote presence compatibility manifest and gates the feature fail-open.
 *
 * <pre>
 * {
 *   "minVersion": "1.0.0",
 *   "disabledVersions": ["0.9.0"],
 *   "presenceEnabled": true
 * }
 * </pre>
 */
public final class PresenceVersionGate {
	private static final HttpClient HTTP = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(8))
			.build();

	private static final AtomicBoolean FETCH_STARTED = new AtomicBoolean(false);
	/** Fail-open: allow until a successful fetch says otherwise. */
	private static final AtomicBoolean ALLOWED = new AtomicBoolean(true);
	private static final AtomicReference<String> DISABLE_REASON = new AtomicReference<>("");

	private PresenceVersionGate() {
	}

	public static boolean isPresenceAllowed() {
		return ALLOWED.get();
	}

	public static String disableReason() {
		return DISABLE_REASON.get();
	}

	/** Non-blocking; safe to call once from client init. */
	public static void startFetch() {
		if (!FETCH_STARTED.compareAndSet(false, true)) {
			return;
		}
		BlobcraftConfig config = BlobcraftConfig.get();
		String url = config.presenceManifestUrl;
		if (url == null || url.isBlank()) {
			Blobcraft.LOGGER.info("Presence version gate: no manifest URL configured — feature stays enabled");
			return;
		}
		String modVersion = resolveModVersion();
		Blobcraft.LOGGER.info("Presence version gate: fetching {} (running={})", url, modVersion);
		CompletableFuture.runAsync(() -> fetchAndApply(url.trim(), modVersion));
	}

	private static void fetchAndApply(String url, String modVersion) {
		try {
			HttpRequest request = HttpRequest.newBuilder(URI.create(url))
					.timeout(Duration.ofSeconds(12))
					.header("User-Agent", "BlobCraft/" + modVersion)
					.GET()
					.build();
			HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() < 200 || response.statusCode() >= 300) {
				Blobcraft.LOGGER.warn(
						"Presence version gate: HTTP {} — keeping presence enabled (fail-open)",
						response.statusCode()
				);
				return;
			}
			applyManifest(response.body(), modVersion);
		} catch (Exception e) {
			Blobcraft.LOGGER.warn(
					"Presence version gate: fetch failed — keeping presence enabled (fail-open): {}",
					e.toString()
			);
		}
	}

	static void applyManifest(String json, String modVersion) {
		JsonObject root = JsonParser.parseString(json).getAsJsonObject();
		if (root.has("presenceEnabled") && root.get("presenceEnabled").isJsonPrimitive()
				&& !root.get("presenceEnabled").getAsBoolean()) {
			disable("manifest presenceEnabled=false");
			return;
		}

		Set<String> disabled = new HashSet<>();
		if (root.has("disabledVersions") && root.get("disabledVersions").isJsonArray()) {
			JsonArray arr = root.getAsJsonArray("disabledVersions");
			for (JsonElement el : arr) {
				if (el != null && el.isJsonPrimitive()) {
					disabled.add(el.getAsString().trim().toLowerCase(Locale.ROOT));
				}
			}
		}
		if (disabled.contains(modVersion.toLowerCase(Locale.ROOT))) {
			disable("running version " + modVersion + " is listed in disabledVersions");
			return;
		}

		if (root.has("minVersion") && root.get("minVersion").isJsonPrimitive()) {
			String min = root.get("minVersion").getAsString().trim();
			if (!min.isBlank() && compareSemVer(modVersion, min) < 0) {
				disable("running version " + modVersion + " is below minVersion " + min);
				return;
			}
		}

		ALLOWED.set(true);
		DISABLE_REASON.set("");
		Blobcraft.LOGGER.info("Presence version gate: OK for version {}", modVersion);
	}

	private static void disable(String reason) {
		ALLOWED.set(false);
		DISABLE_REASON.set(reason);
		Blobcraft.LOGGER.warn("Presence feature disabled by version gate: {}", reason);
	}

	private static String resolveModVersion() {
		return FabricLoader.getInstance()
				.getModContainer(Blobcraft.MOD_ID)
				.map(c -> c.getMetadata().getVersion().getFriendlyString())
				.orElse("0.0.0");
	}

	/**
	 * Simple dotted numeric compare: returns &lt;0 if a&lt;b, 0 if equal, &gt;0 if a&gt;b.
	 * Non-numeric suffixes are ignored after the numeric core.
	 */
	static int compareSemVer(String a, String b) {
		int[] pa = parseVersionParts(a);
		int[] pb = parseVersionParts(b);
		int n = Math.max(pa.length, pb.length);
		for (int i = 0; i < n; i++) {
			int va = i < pa.length ? pa[i] : 0;
			int vb = i < pb.length ? pb[i] : 0;
			if (va != vb) {
				return Integer.compare(va, vb);
			}
		}
		return 0;
	}

	private static int[] parseVersionParts(String raw) {
		if (raw == null || raw.isBlank()) {
			return new int[]{0};
		}
		String core = raw.trim();
		int cut = core.indexOf('-');
		if (cut > 0) {
			core = core.substring(0, cut);
		}
		cut = core.indexOf('+');
		if (cut > 0) {
			core = core.substring(0, cut);
		}
		String[] bits = core.split("\\.");
		int[] out = new int[bits.length];
		for (int i = 0; i < bits.length; i++) {
			String digits = bits[i].replaceAll("[^0-9].*$", "");
			if (digits.isBlank()) {
				out[i] = 0;
			} else {
				try {
					out[i] = Integer.parseInt(digits);
				} catch (NumberFormatException e) {
					out[i] = 0;
				}
			}
		}
		return out;
	}
}
