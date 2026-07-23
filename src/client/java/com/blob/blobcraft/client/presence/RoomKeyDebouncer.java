package com.blob.blobcraft.client.presence;

/**
 * Debounces Minecraft room-key detection so scoreboard flicker (especially
 * Hypixel sub-instance suffixes appearing/disappearing) does not trigger
 * reconnect storms.
 */
final class RoomKeyDebouncer {
	static final int CONFIRM_POLLS = 3;

	private String stableKey = "";
	private String candidateKey = "";
	private int candidateStreak;

	void reset() {
		stableKey = "";
		candidateKey = "";
		candidateStreak = 0;
	}

	String stableKey() {
		return stableKey;
	}

	/**
	 * Feed one poll result. Returns the current stable key (may still be empty
	 * until {@link #CONFIRM_POLLS} identical readings confirm the first value).
	 */
	String observe(String detected) {
		if (detected == null || detected.isBlank()) {
			return stableKey;
		}

		// Sticky: a one-off miss of the sub-instance suffix must not drop us
		// from address|suffix back to address-only.
		if (!stableKey.isEmpty() && isBareAddressOf(detected, stableKey)) {
			detected = stableKey;
		}

		if (detected.equals(stableKey)) {
			candidateKey = "";
			candidateStreak = 0;
			return stableKey;
		}

		if (detected.equals(candidateKey)) {
			candidateStreak++;
		} else {
			candidateKey = detected;
			candidateStreak = 1;
		}

		if (candidateStreak >= CONFIRM_POLLS) {
			stableKey = candidateKey;
			candidateKey = "";
			candidateStreak = 0;
		}

		return stableKey;
	}

	/** True when {@code detected} is the address portion of a suffixed {@code stable}. */
	static boolean isBareAddressOf(String detected, String stable) {
		int pipe = stable.indexOf('|');
		if (pipe <= 0) {
			return false;
		}
		return detected.equals(stable.substring(0, pipe));
	}

	int candidateStreak() {
		return candidateStreak;
	}

	String candidateKey() {
		return candidateKey;
	}
}
