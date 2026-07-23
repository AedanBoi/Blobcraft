import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Standalone Java HttpClient WebSocket hold test — mimics Minecraft's presence client.
 *
 * Usage:
 *   javac JavaWsHoldTest.java
 *   set PRESENCE_WS_URL=wss://your-worker.example.workers.dev/ws
 *   java JavaWsHoldTest <userId> <accessToken> [holdSeconds=300] [pingSeconds=5]
 */
public class JavaWsHoldTest implements WebSocket.Listener {
	private static final String DEFAULT_WS =
			"wss://blobcraft-presence.example.workers.dev/ws";

	private final AtomicBoolean open = new AtomicBoolean(false);
	private final AtomicInteger closes = new AtomicInteger(0);
	private final AtomicLong lastMsgAt = new AtomicLong(0);
	private final AtomicReference<WebSocket> socket = new AtomicReference<>();
	private final CountDownLatch done = new CountDownLatch(1);
	private final long started = System.currentTimeMillis();
	private ScheduledExecutorService heartbeat;

	public static void main(String[] args) throws Exception {
		if (args.length < 2) {
			System.err.println("Usage: JavaWsHoldTest <userId> <token> [holdSeconds] [pingSeconds]");
			System.exit(1);
		}
		String userId = args[0];
		String token = args[1];
		long holdSec = args.length > 2 ? Long.parseLong(args[2]) : 300L;
		long pingSec = args.length > 3 ? Long.parseLong(args[3]) : 5L;

		String base = System.getenv().getOrDefault("PRESENCE_WS_URL", DEFAULT_WS);
		String url = base
				+ "?room=" + enc("java-hold-test")
				+ "&userId=" + enc(userId)
				+ "&displayName=" + enc("JavaHoldTest")
				+ "&token=" + enc(token);

		System.out.println("Java " + System.getProperty("java.version")
				+ " hold=" + holdSec + "s ping=" + pingSec + "s");
		System.out.println("Connecting...");

		JavaWsHoldTest listener = new JavaWsHoldTest();
		HttpClient client = HttpClient.newBuilder()
				.connectTimeout(Duration.ofSeconds(15))
				.build();

		AtomicBoolean connectFailed = new AtomicBoolean(false);
		client.newWebSocketBuilder()
				.connectTimeout(Duration.ofSeconds(20))
				.buildAsync(URI.create(url), listener)
				.whenComplete((ws, err) -> {
					if (err != null) {
						System.err.println("CONNECT FAIL: " + err);
						connectFailed.set(true);
						listener.done.countDown();
					} else {
						listener.startHeartbeat(pingSec);
					}
				});

		// Wait until hold window, then request clean close if still open.
		boolean earlyClose = listener.done.await(holdSec, TimeUnit.SECONDS);
		if (connectFailed.get()) {
			System.err.println("FAIL: could not connect");
			System.exit(5);
		}
		if (!earlyClose) {
			System.out.println("Hold window elapsed — closing cleanly");
			WebSocket ws = listener.socket.get();
			if (ws != null && listener.open.get()) {
				ws.sendClose(WebSocket.NORMAL_CLOSURE, "test-done");
			}
			listener.done.await(30, TimeUnit.SECONDS);
		} else if (!connectFailed.get()) {
			System.err.println("FAIL: closed before hold window finished");
			System.exit(3);
		}

		long elapsed = (System.currentTimeMillis() - listener.started) / 1000L;
		int closeCount = listener.closes.get();
		System.out.println("RESULT elapsed=" + elapsed + "s closes=" + closeCount
				+ " open=" + listener.open.get());
		if (closeCount > 0 && elapsed < holdSec - 5) {
			System.err.println("FAIL: unexpected early close(s)");
			System.exit(2);
		}
		if (elapsed < holdSec - 10 && closeCount > 0) {
			System.err.println("FAIL: did not survive hold window");
			System.exit(3);
		}
		System.out.println("PASS: survived ~" + holdSec + "s with " + closeCount + " unexpected closes during hold");
		System.exit(closeCount == 0 || elapsed >= holdSec - 5 ? 0 : 4);
	}

	private void startHeartbeat(long pingSec) {
		heartbeat = Executors.newSingleThreadScheduledExecutor(r -> {
			Thread t = new Thread(r, "java-ws-hold-hb");
			t.setDaemon(true);
			return t;
		});
		heartbeat.scheduleAtFixedRate(() -> {
			WebSocket ws = socket.get();
			if (!open.get() || ws == null) {
				return;
			}
			try {
				// Protocol-level ping only (matches production PresenceWebSocketClient).
				ws.sendPing(ByteBuffer.wrap(new byte[]{'b', 'c'}));
				System.out.println("PING(protocol) t+" + ((System.currentTimeMillis() - started) / 1000) + "s");
			} catch (Exception e) {
				System.err.println("PING fail: " + e);
			}
		}, 0L, pingSec, TimeUnit.SECONDS);
	}

	@Override
	public void onOpen(WebSocket webSocket) {
		socket.set(webSocket);
		open.set(true);
		lastMsgAt.set(System.currentTimeMillis());
		System.out.println("OPEN t+0s");
		webSocket.request(1);
	}

	@Override
	public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
		lastMsgAt.set(System.currentTimeMillis());
		if (last) {
			System.out.println("MSG t+" + ((System.currentTimeMillis() - started) / 1000) + "s " + data);
		}
		webSocket.request(1);
		return null;
	}

	@Override
	public CompletionStage<?> onPong(WebSocket webSocket, ByteBuffer message) {
		System.out.println("PONG(protocol) t+" + ((System.currentTimeMillis() - started) / 1000) + "s");
		webSocket.request(1);
		return null;
	}

	@Override
	public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
		open.set(false);
		closes.incrementAndGet();
		long elapsed = (System.currentTimeMillis() - started) / 1000;
		System.out.println("CLOSE code=" + statusCode + " reason=" + reason + " t+" + elapsed + "s");
		if (heartbeat != null) {
			heartbeat.shutdownNow();
		}
		done.countDown();
		return null;
	}

	@Override
	public void onError(WebSocket webSocket, Throwable error) {
		System.err.println("ERROR: " + error);
		error.printStackTrace();
	}

	private static String enc(String v) {
		return URLEncoder.encode(v, StandardCharsets.UTF_8);
	}
}
