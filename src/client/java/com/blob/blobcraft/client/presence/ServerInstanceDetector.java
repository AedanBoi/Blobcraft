package com.blob.blobcraft.client.presence;

import com.blob.blobcraft.Blobcraft;
import com.blob.blobcraft.client.mixin.PlayerTabOverlayAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Detects the current Minecraft server address and (when available) a Hypixel-style
 * sub-instance label from the sidebar scoreboard / tab header-footer.
 *
 * <h2>Investigation notes (Part 2 item 1)</h2>
 * <ul>
 *   <li><b>Sidebar scoreboard is readable</b> on Minecraft 26.2 via
 *       {@code level.getScoreboard()} → {@code getDisplayObjective(SIDEBAR)} →
 *       {@code listPlayerScores}, formatting each entry with team prefix/suffix
 *       (same approach Hypixel QoL mods have used for years).</li>
 *   <li><b>Typical Hypixel signals</b> include technical IDs like {@code mini67A} /
 *       {@code mega21B}, {@code Server: …} lines, and human labels like
 *       {@code Hub #7} / {@code Lobby 12}. Exact wording varies by game mode and
 *       Hypixel can change the sidebar layout without notice.</li>
 *   <li><b>Tab header/footer</b> sometimes carry related text, but
 *       {@link PlayerTabOverlay} only exposes setters publicly — fields are private.
 *       A tiny accessor mixin bridges that when useful as a secondary signal.</li>
 *   <li><b>Timing:</b> the sidebar is often empty for a short period after join.
 *       Callers should poll (not one-shot on JOIN).</li>
 *   <li><b>Reliability verdict:</b> good enough for room bucketing with fallback to
 *       raw server address, but <i>not</i> as authoritative as Hypixel's Mod API
 *       {@code ClientboundLocationPacket}. Pattern matching may need updates if
 *       Hypixel reshuffles sidebar copy. Do not treat missed sub-instance text as a
 *       hard failure — fall back to address-only rooms.</li>
 * </ul>
 */
public final class ServerInstanceDetector {
	/**
	 * Hypixel technical instance ids (mini67A, mega21B, m67A, etc.).
	 * Often appear on the date line or a dedicated "Server:" row.
	 */
	private static final Pattern HYPIXEL_TECH_ID = Pattern.compile(
			"(?i)\\b((?:mini|mega|mini[a-z]?)\\d+[a-z]?|m\\d+[a-z])\\b");

	/** Explicit "Server: xxx" row. */
	private static final Pattern SERVER_LABEL = Pattern.compile(
			"(?i)\\bserver\\s*[:：]\\s*(\\S+)");

	/** Human hub/lobby labels: "Hub Mini 7", "Hub #7", "Lobby 12", "Dungeon Hub 3". */
	private static final Pattern HUMAN_HUB = Pattern.compile(
			"(?i)\\b((?:dungeon\\s+)?hub(?:\\s*mini)?|lobby)\\s*#?\\s*(\\d+)\\b");

	/** Session cache: hostname → resolved room address (IP or fallback host). */
	private static final Map<String, String> ADDRESS_CACHE = new ConcurrentHashMap<>();

	private ServerInstanceDetector() {
	}

	/**
	 * @return room key {@code address} or {@code address|subInstance}; never null/blank
	 *         while connected to a remote server. Empty when not on a multiplayer server.
	 */
	public static String detectRoomKey(Minecraft client) {
		String address = resolveServerAddress(client);
		if (address.isBlank()) {
			return "";
		}
		Optional<String> sub = detectSubInstance(client);
		return sub.map(s -> address + "|" + s).orElse(address);
	}

	public static String resolveServerAddress(Minecraft client) {
		if (client == null) {
			return "";
		}
		ServerData data = client.getCurrentServer();
		if (data != null && data.ip != null && !data.ip.isBlank()) {
			return normalizeAddress(data.ip);
		}
		ClientPacketListener handler = client.getConnection();
		if (handler != null) {
			ServerData fromListener = handler.getServerData();
			if (fromListener != null && fromListener.ip != null && !fromListener.ip.isBlank()) {
				return normalizeAddress(fromListener.ip);
			}
			Connection connection = handler.getConnection();
			if (connection != null) {
				String remote = normalizeConnectionAddress(connection.getLoggableAddress(false));
				if (!remote.isBlank()) {
					return remote;
				}
			}
		}
		return "";
	}

	private static String normalizeAddress(String raw) {
		if (raw == null) {
			return "";
		}
		String host = stripPort(raw.trim().toLowerCase(Locale.ROOT));
		if (host.isBlank()) {
			return "";
		}
		String canonical = canonicalizeHostname(host);
		return resolveToStableAddress(canonical);
	}

	/**
	 * Collapse common Minecraft hostname aliases so {@code www./mc./play.} prefixes
	 * resolve against the same apex name before DNS lookup.
	 */
	static String canonicalizeHostname(String host) {
		if (host == null || host.isBlank()) {
			return "";
		}
		String h = host.trim().toLowerCase(Locale.ROOT);
		while (h.endsWith(".")) {
			h = h.substring(0, h.length() - 1);
		}
		if (h.startsWith("www.")) {
			h = h.substring(4);
		}
		// mc.hypixel.net / play.example.com → hypixel.net / example.com
		if (h.startsWith("mc.") && h.indexOf('.', 3) > 0) {
			h = h.substring(3);
		} else if (h.startsWith("play.") && h.indexOf('.', 5) > 0) {
			h = h.substring(5);
		}
		return h;
	}

	/**
	 * Resolve hostname → stable IP for room keying. Falls back to the hostname on any failure.
	 * Uses a session cache so one client does not flap between CDN A-records mid-session.
	 */
	static String resolveToStableAddress(String hostname) {
		if (hostname == null || hostname.isBlank()) {
			return "";
		}
		if (isIpLiteral(hostname)) {
			return hostname;
		}
		String cached = ADDRESS_CACHE.get(hostname);
		if (cached != null) {
			return cached;
		}
		try {
			InetAddress[] all = InetAddress.getAllByName(hostname);
			String picked = pickStableIp(all);
			if (picked == null || picked.isBlank()) {
				Blobcraft.LOGGER.debug("Presence DNS: no usable address for {} — using hostname", hostname);
				ADDRESS_CACHE.put(hostname, hostname);
				return hostname;
			}
			Blobcraft.LOGGER.info("Presence DNS: {} → {} (room address)", hostname, picked);
			ADDRESS_CACHE.put(hostname, picked);
			return picked;
		} catch (UnknownHostException e) {
			Blobcraft.LOGGER.warn("Presence DNS: resolve failed for {} — using hostname ({})", hostname, e.toString());
			ADDRESS_CACHE.put(hostname, hostname);
			return hostname;
		} catch (Exception e) {
			Blobcraft.LOGGER.warn("Presence DNS: unexpected error for {} — using hostname", hostname, e);
			ADDRESS_CACHE.put(hostname, hostname);
			return hostname;
		}
	}

	/** Prefer lexicographically-first IPv4; else first IPv6. */
	static String pickStableIp(InetAddress[] addresses) {
		if (addresses == null || addresses.length == 0) {
			return null;
		}
		return Arrays.stream(addresses)
				.filter(a -> a != null && !a.isAnyLocalAddress())
				.map(InetAddress::getHostAddress)
				.map(ServerInstanceDetector::stripScopeId)
				.sorted(Comparator
						.comparing((String ip) -> ip.indexOf(':') >= 0) // IPv4 first
						.thenComparing(s -> s))
				.findFirst()
				.orElse(null);
	}

	private static String stripScopeId(String ip) {
		if (ip == null) {
			return "";
		}
		int pct = ip.indexOf('%');
		return pct >= 0 ? ip.substring(0, pct) : ip;
	}

	private static boolean isIpLiteral(String host) {
		if (host.indexOf(':') >= 0) {
			return true; // rough IPv6
		}
		String[] parts = host.split("\\.");
		if (parts.length != 4) {
			return false;
		}
		for (String p : parts) {
			try {
				int n = Integer.parseInt(p);
				if (n < 0 || n > 255) {
					return false;
				}
			} catch (NumberFormatException e) {
				return false;
			}
		}
		return true;
	}

	private static String stripPort(String hostPort) {
		if (hostPort == null || hostPort.isBlank()) {
			return "";
		}
		String h = hostPort.trim();
		if (h.startsWith("[")) {
			int end = h.indexOf(']');
			if (end > 0) {
				return h.substring(1, end);
			}
		}
		// hostname:port (single colon) — not IPv6
		int colon = h.lastIndexOf(':');
		if (colon > 0 && h.indexOf(':') == colon) {
			return h.substring(0, colon);
		}
		return h;
	}

	private static String normalizeConnectionAddress(String raw) {
		if (raw == null || raw.isBlank()) {
			return "";
		}
		String trimmed = raw.trim().toLowerCase(Locale.ROOT);
		if (trimmed.startsWith("/")) {
			trimmed = trimmed.substring(1);
		}
		return normalizeAddress(trimmed);
	}

	public static Optional<String> detectSubInstance(Minecraft client) {
		List<String> lines = new ArrayList<>();
		lines.addAll(readSidebarLines(client));
		lines.addAll(readTabHeaderFooter(client));
		return extractSubInstance(lines);
	}

	static Optional<String> extractSubInstance(List<String> lines) {
		if (lines == null || lines.isEmpty()) {
			return Optional.empty();
		}

		for (String raw : lines) {
			String line = clean(raw);
			if (line.isBlank()) {
				continue;
			}
			Matcher server = SERVER_LABEL.matcher(line);
			if (server.find()) {
				return Optional.of(normalize(server.group(1)));
			}
		}

		for (String raw : lines) {
			String line = clean(raw);
			Matcher tech = HYPIXEL_TECH_ID.matcher(line);
			if (tech.find()) {
				return Optional.of(normalize(tech.group(1)));
			}
		}

		for (String raw : lines) {
			String line = clean(raw);
			Matcher hub = HUMAN_HUB.matcher(line);
			if (hub.find()) {
				String label = hub.group(1).replaceAll("\\s+", " ").trim();
				String num = hub.group(2);
				return Optional.of(normalize(label + " " + num));
			}
		}

		return Optional.empty();
	}

	public static List<String> readSidebarLines(Minecraft client) {
		List<String> out = new ArrayList<>();
		if (client == null) {
			return out;
		}
		ClientLevel level = client.level;
		if (level == null) {
			return out;
		}
		Scoreboard scoreboard = level.getScoreboard();
		Objective objective = scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR);
		if (objective == null) {
			return out;
		}

		Collection<PlayerScoreEntry> scores = scoreboard.listPlayerScores(objective);
		List<PlayerScoreEntry> sorted = new ArrayList<>();
		for (PlayerScoreEntry entry : scores) {
			if (entry != null && !entry.isHidden()) {
				sorted.add(entry);
			}
		}
		sorted.sort(Comparator.comparingInt(PlayerScoreEntry::value).reversed());

		for (PlayerScoreEntry entry : sorted) {
			String owner = entry.owner();
			Component display = entry.display();
			Component name = display != null ? display : Component.literal(owner == null ? "" : owner);
			PlayerTeam team = owner == null ? null : scoreboard.getPlayersTeam(owner);
			Component formatted = PlayerTeam.formatNameForTeam(team, name);
			out.add(formatted.getString());
		}
		return out;
	}

	public static List<String> readTabHeaderFooter(Minecraft client) {
		List<String> out = new ArrayList<>();
		if (client == null || client.gui == null || client.gui.hud == null) {
			return out;
		}
		PlayerTabOverlay tab = client.gui.hud.getTabList();
		if (tab == null) {
			return out;
		}
		PlayerTabOverlayAccessor access = (PlayerTabOverlayAccessor) (Object) tab;
		Component header = access.blobcraft$getHeader();
		Component footer = access.blobcraft$getFooter();
		if (header != null) {
			String s = header.getString();
			if (s != null && !s.isBlank()) {
				out.add(s);
			}
		}
		if (footer != null) {
			String s = footer.getString();
			if (s != null && !s.isBlank()) {
				out.add(s);
			}
		}
		return out;
	}

	private static String clean(String input) {
		if (input == null) {
			return "";
		}
		// Strip legacy § formatting if any leaked through, keep printable ASCII-ish.
		String noCodes = input.replaceAll("§.", "");
		StringBuilder sb = new StringBuilder(noCodes.length());
		for (int i = 0; i < noCodes.length(); i++) {
			char c = noCodes.charAt(i);
			if (c >= 32 && c != 127) {
				sb.append(c);
			}
		}
		return sb.toString().trim();
	}

	private static String normalize(String value) {
		return value.trim().replaceAll("\\s+", " ");
	}
}
