/**
 * Best-effort per-isolate IP rate limiter (counter + sliding window).
 * Not shared across Worker isolates — still blunts burst abuse from a single edge.
 */

const WINDOW_MS = 60_000;
const MAX_HITS = 40;

/** @type {Map<string, { count: number, windowStart: number }>} */
const buckets = new Map();

/**
 * @param {string} ip
 * @returns {{ allowed: boolean, remaining: number }}
 */
export function checkRateLimit(ip) {
	const key = ip || "unknown";
	const now = Date.now();
	let bucket = buckets.get(key);
	if (!bucket || now - bucket.windowStart >= WINDOW_MS) {
		bucket = { count: 0, windowStart: now };
		buckets.set(key, bucket);
	}
	bucket.count += 1;

	// Opportunistic cleanup so the Map does not grow without bound in long-lived isolates.
	if (buckets.size > 5_000) {
		for (const [k, v] of buckets) {
			if (now - v.windowStart >= WINDOW_MS) {
				buckets.delete(k);
			}
		}
	}

	return {
		allowed: bucket.count <= MAX_HITS,
		remaining: Math.max(0, MAX_HITS - bucket.count),
	};
}
