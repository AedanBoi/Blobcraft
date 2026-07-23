/**
 * Hold a presence WebSocket open for a long window with frequent pings.
 * Usage (PowerShell):
 *   $env:PRESENCE_WS_URL="wss://your-worker.example.workers.dev/ws"
 *   $env:PRESENCE_USER_ID="..."
 *   $env:PRESENCE_TOKEN="..."
 *   $env:HOLD_MS="300000"   # optional, default 5 min
 *   $env:PING_MS="5000"     # optional, default 5s
 *   node scripts/ws-hold-test.mjs
 */
const WS_URL = process.env.PRESENCE_WS_URL || "wss://blobcraft-presence.example.workers.dev/ws";
const ROOM = process.env.ROOM || "test-room-hold";
const HOLD_MS = Number(process.env.HOLD_MS || 300_000);
const PING_MS = Number(process.env.PING_MS || 5_000);

const userId = process.env.PRESENCE_USER_ID;
const token = process.env.PRESENCE_TOKEN;
if (!userId || !token) {
	console.error("Set PRESENCE_USER_ID and PRESENCE_TOKEN env vars.");
	process.exit(1);
}

const url =
	`${WS_URL}?room=${encodeURIComponent(ROOM)}` +
	`&userId=${encodeURIComponent(userId)}` +
	`&displayName=${encodeURIComponent("HoldTest")}` +
	`&token=${encodeURIComponent(token)}`;

console.log(`Connecting to room=${ROOM} for ${HOLD_MS / 1000}s (ping every ${PING_MS / 1000}s)...`);
const started = Date.now();
let pingTimer;
let closed = false;
let unexpectedClose = false;

const ws = new WebSocket(url);

ws.addEventListener("open", () => {
	console.log("OPEN", new Date().toISOString());
	pingTimer = setInterval(() => {
		if (ws.readyState === WebSocket.OPEN) {
			ws.send(JSON.stringify({ type: "ping" }));
			const t = ((Date.now() - started) / 1000).toFixed(0);
			console.log(`PING t+${t}s`);
		}
	}, PING_MS);
	setTimeout(() => {
		console.log("Closing after hold window...");
		ws.close(1000, "test-done");
	}, HOLD_MS);
});

ws.addEventListener("message", (ev) => {
	const t = ((Date.now() - started) / 1000).toFixed(0);
	const text = typeof ev.data === "string" ? ev.data : String(ev.data);
	if (text.includes('"pong"')) {
		console.log(`PONG t+${t}s`);
	} else {
		console.log(`MSG t+${t}s`, text.slice(0, 120));
	}
});

ws.addEventListener("close", (ev) => {
	closed = true;
	clearInterval(pingTimer);
	const elapsed = ((Date.now() - started) / 1000).toFixed(1);
	console.log(`CLOSE code=${ev.code} reason=${ev.reason} elapsed=${elapsed}s`);
	if (Date.now() - started < HOLD_MS - 2000) {
		unexpectedClose = true;
		console.error(`FAIL: closed too early (${elapsed}s < ${HOLD_MS / 1000}s)`);
		process.exit(3);
	}
	console.log("PASS: connection survived hold window");
	process.exit(0);
});

ws.addEventListener("error", (ev) => {
	console.error("ERROR", ev.message ?? ev);
});

setTimeout(() => {
	if (!closed) {
		console.error("TIMEOUT waiting for close");
		process.exit(4);
	}
}, HOLD_MS + 30_000);
