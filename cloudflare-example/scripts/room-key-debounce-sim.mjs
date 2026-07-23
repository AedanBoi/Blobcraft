/**
 * Quick sanity check for RoomKeyDebouncer flicker behavior.
 * Run: node scripts/room-key-debounce-sim.mjs
 */
function isBareAddressOf(detected, stable) {
	const pipe = stable.indexOf("|");
	if (pipe <= 0) return false;
	return detected === stable.slice(0, pipe);
}

class RoomKeyDebouncer {
	constructor(confirm = 3) {
		this.confirm = confirm;
		this.stableKey = "";
		this.candidateKey = "";
		this.candidateStreak = 0;
		this.switches = [];
	}
	observe(detected) {
		if (!detected) return this.stableKey;
		if (this.stableKey && isBareAddressOf(detected, this.stableKey)) {
			detected = this.stableKey;
		}
		if (detected === this.stableKey) {
			this.candidateKey = "";
			this.candidateStreak = 0;
			return this.stableKey;
		}
		if (detected === this.candidateKey) this.candidateStreak++;
		else {
			this.candidateKey = detected;
			this.candidateStreak = 1;
		}
		if (this.candidateStreak >= this.confirm) {
			const prev = this.stableKey;
			this.stableKey = this.candidateKey;
			this.candidateKey = "";
			this.candidateStreak = 0;
			this.switches.push([prev || "(none)", this.stableKey]);
		}
		return this.stableKey;
	}
}

const d = new RoomKeyDebouncer(3);
const flicker = [
	"hypixel.net",
	"hypixel.net",
	"hypixel.net", // confirm base
	"hypixel.net|m62H",
	"hypixel.net", // bare flicker — must NOT switch
	"hypixel.net|m62H",
	"hypixel.net|m62H",
	"hypixel.net|m62H", // confirm suffix
	"hypixel.net", // bare again — sticky
	"hypixel.net|m99A",
	"hypixel.net|m99A",
	"hypixel.net|m99A", // genuine lobby change
];

console.log("Poll simulation:");
for (const [i, v] of flicker.entries()) {
	const before = d.stableKey;
	const after = d.observe(v);
	console.log(`  ${i + 1}. detected=${v.padEnd(20)} stable=${after || "(pending)"}`);
	if (before !== after && after) {
		console.log(`     >> SWITCH ${before || "(none)"} -> ${after}`);
	}
}

const expectedSwitches = [
	["(none)", "hypixel.net"],
	["hypixel.net", "hypixel.net|m62H"],
	["hypixel.net|m62H", "hypixel.net|m99A"],
];
const ok =
	d.switches.length === expectedSwitches.length &&
	d.switches.every((s, i) => s[0] === expectedSwitches[i][0] && s[1] === expectedSwitches[i][1]);

if (!ok) {
	console.error("FAIL switches=", d.switches);
	process.exit(1);
}
console.log("PASS: debounce + sticky bare-address behavior");
