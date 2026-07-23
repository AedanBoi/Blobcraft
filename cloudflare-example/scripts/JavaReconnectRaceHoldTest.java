import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

/**
 * Reproduces the in-game reconnect path the standalone first-connect hold test missed.
 *
 * Usage:
 *   java JavaReconnectRaceHoldTest <userId> <token> [holdSeconds=120]
 */
public class JavaReconnectRaceHoldTest implements WebSocket.Listener {
	private static final long PING_NANOS = TimeUnit.SECONDS.toNanos(5);

	private final AtomicReference<WebSocket> socket = new AtomicReference<>();
	private final AtomicBoolean open = new AtomicBoolean(false);
	private final AtomicBoolean connecting = new AtomicBoolean(false);
	private final AtomicLong epoch = new AtomicLong(0);
	private final AtomicInteger unexpectedCloses = new AtomicInteger(0);
	private final AtomicLong pingSeq = new AtomicLong(0);
	private final AtomicLong lastPingAt = new AtomicLong(0);
	private final CountDownLatch firstOpen = new CountDownLatch(1);
	private final CountDownLatch secondOpen = new CountDownLatch(1);
	private final CountDownLatch done = new CountDownLatch(1);
	private final long started = System.currentTimeMillis();
	private volatile boolean holdSecond;
	private volatile Thread heartbeat;

	public static void main(String[] args) throws Exception {
		if (args.length < 2) {
			System.err.println("Usage: JavaReconnectRaceHoldTest <userId> <token> [holdSeconds]");
			System.exit(1);
		}
		String userId = args[0];
		String token = args[1];
		long holdSec = args.length > 2 ? Long.parseLong(args[2]) : 120L;

		JavaReconnectRaceHoldTest listener = new JavaReconnectRaceHoldTest();
		HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

		System.out.println("Connecting first socket...");
		listener.connecting.set(true);
		client.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(20))
				.buildAsync(URI.create(wsUrl(userId, token, "race-hold-1")), listener).join();
		if (!listener.firstOpen.await(20, TimeUnit.SECONDS)) {
			fail("first open timeout");
		}
		System.out.println("First OPEN — forcing reconnect (same room / DO replace)...");
		Thread.sleep(2000);

		listener.connecting.set(true);
		WebSocket old = listener.socket.get();
		if (old != null) {
			try {
				old.sendClose(WebSocket.NORMAL_CLOSURE, "bye");
			} catch (Exception ignored) {
			}
		}
		listener.socket.set(null);
		listener.open.set(false);

		client.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(20))
				.buildAsync(URI.create(wsUrl(userId, token, "race-hold-1")), listener).join();
		if (!listener.secondOpen.await(20, TimeUnit.SECONDS)) {
			fail("second open timeout");
		}
		listener.holdSecond = true;
		System.out.println("Second OPEN — holding " + holdSec + "s");

		boolean early = listener.done.await(holdSec, TimeUnit.SECONDS);
		if (early) {
			fail("second socket closed early after " + ((System.currentTimeMillis() - listener.started) / 1000) + "s");
		}

		WebSocket ws = listener.socket.get();
		if (ws != null && listener.open.get()) {
			ws.sendClose(WebSocket.NORMAL_CLOSURE, "test-done");
		}
		listener.done.await(20, TimeUnit.SECONDS);
		System.out.println("RESULT unexpectedCloses=" + listener.unexpectedCloses.get()
				+ " elapsed=" + ((System.currentTimeMillis() - listener.started) / 1000) + "s");
		if (listener.unexpectedCloses.get() > 0) {
			fail("unexpected closes during hold");
		}
		System.out.println("PASS: survived reconnect-race hold ~" + holdSec + "s");
	}

	private static void fail(String msg) {
		System.err.println("FAIL: " + msg);
		System.exit(2);
	}

	private static String wsUrl(String userId, String token, String room) {
		String base = System.getenv().getOrDefault(
				"PRESENCE_WS_URL",
				"wss://blobcraft-presence.example.workers.dev/ws");
		return base
				+ "?room=" + enc(room)
				+ "&userId=" + enc(userId)
				+ "&displayName=" + enc("RaceHold")
				+ "&token=" + enc(token);
	}

	private void startHeartbeat(WebSocket webSocket) {
		long e = epoch.incrementAndGet();
		Thread old = heartbeat;
		if (old != null) {
			old.interrupt();
			LockSupport.unpark(old);
		}
		Thread t = new Thread(() -> {
			while (epoch.get() == e && !Thread.currentThread().isInterrupted()) {
				try {
					if (open.get() && socket.get() == webSocket) {
						long now = System.currentTimeMillis();
						long prev = lastPingAt.getAndSet(now);
						long gap = prev > 0 ? now - prev : 0;
						long n = pingSeq.incrementAndGet();
						webSocket.sendPing(ByteBuffer.wrap(new byte[]{'b', 'c'}));
						System.out.println("PING #" + n + " gapMs=" + gap + " t+" + ((now - started) / 1000) + "s");
					}
				} catch (Exception ex) {
					System.err.println("PING fail: " + ex);
				}
				LockSupport.parkNanos(PING_NANOS);
			}
		}, "race-hold-heartbeat");
		t.setDaemon(true);
		heartbeat = t;
		t.start();
	}

	@Override
	public void onOpen(WebSocket webSocket) {
		socket.set(webSocket);
		open.set(true);
		connecting.set(false);
		startHeartbeat(webSocket);
		long t = (System.currentTimeMillis() - started) / 1000;
		System.out.println("OPEN t+" + t + "s");
		if (firstOpen.getCount() > 0) {
			firstOpen.countDown();
		} else {
			secondOpen.countDown();
		}
		webSocket.request(1);
	}

	@Override
	public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
		webSocket.request(1);
		return CompletableFuture.completedFuture(null);
	}

	@Override
	public CompletionStage<?> onPong(WebSocket webSocket, ByteBuffer message) {
		webSocket.request(1);
		return CompletableFuture.completedFuture(null);
	}

	@Override
	public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
		long t = (System.currentTimeMillis() - started) / 1000;
		if (statusCode == 4000) {
			System.out.println("REPLACED 4000 ignored t+" + t + "s");
			if (socket.get() == webSocket) {
				socket.compareAndSet(webSocket, null);
				open.set(false);
			}
			return CompletableFuture.completedFuture(null);
		}
		if (socket.get() != webSocket) {
			System.out.println("STALE CLOSE ignored code=" + statusCode + " t+" + t + "s");
			return CompletableFuture.completedFuture(null);
		}
		if (connecting.get()) {
			System.out.println("CLOSE during connecting ignored code=" + statusCode + " t+" + t + "s");
			socket.compareAndSet(webSocket, null);
			return CompletableFuture.completedFuture(null);
		}
		System.out.println("CURRENT CLOSE code=" + statusCode + " reason=" + reason + " t+" + t + "s");
		open.set(false);
		epoch.incrementAndGet();
		socket.compareAndSet(webSocket, null);
		if (holdSecond && statusCode != 1000) {
			unexpectedCloses.incrementAndGet();
			done.countDown();
		} else if (holdSecond) {
			done.countDown();
		}
		return CompletableFuture.completedFuture(null);
	}

	@Override
	public void onError(WebSocket webSocket, Throwable error) {
		System.err.println("ERROR: " + error);
	}

	private static String enc(String v) {
		return URLEncoder.encode(v, StandardCharsets.UTF_8);
	}
}
