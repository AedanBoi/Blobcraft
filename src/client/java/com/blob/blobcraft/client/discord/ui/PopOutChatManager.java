package com.blob.blobcraft.client.discord.ui;

import com.blob.blobcraft.client.config.BlobcraftConfig;
import com.blob.blobcraft.client.discord.ChatMessage;
import com.blob.blobcraft.client.discord.DiscordBootstrap;
import com.blob.blobcraft.client.discord.DiscordSession;
import com.blob.blobcraft.client.discord.PopOutChatPrefs;
import com.blob.blobcraft.client.discord.ReplyTarget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Runtime state for persistent pop-out chat panels (DMs and linked lobbies).
 * Layouts persist via {@link PopOutChatPrefs}; message bodies are reloaded from Discord.
 */
public final class PopOutChatManager {
	public static final int MIN_WIDTH = 120;
	public static final int MAX_WIDTH = 480;
	public static final int MIN_HEIGHT = 72;
	public static final int DEFAULT_HEIGHT = 120;
	public static final int HEADER_CONTROLS_WIDTH = 34;
	public static final int MAX_RETAINED_MESSAGES = 200;
	public static final int HISTORY_SEED = 40;

	private static final Object LOCK = new Object();
	private static final Map<String, PopOutPanel> PANELS = new LinkedHashMap<>();
	private static boolean restored;
	private static volatile String notice;

	private PopOutChatManager() {
	}

	public static void loadPersisted() {
		PopOutChatPrefs.load();
	}

	/** Restores empty panel shells from disk; history is fetched once Discord is ready. */
	public static void restoreIfNeeded() {
		if (restored) {
			return;
		}
		restored = true;
		List<PopOutChatPrefs.PanelRecord> records = PopOutChatPrefs.panels();
		records.sort(Comparator.comparingInt(r -> r.order));
		synchronized (LOCK) {
			PANELS.clear();
			for (PopOutChatPrefs.PanelRecord record : records) {
				ReplyTarget target = PopOutChatPrefs.toTarget(record);
				if (target == null) {
					continue;
				}
				PopOutPanel panel = new PopOutPanel(target, record.title, record.avatarUserId);
				panel.normalizedX = record.normalizedX;
				panel.normalizedY = record.normalizedY;
				panel.width = record.width > 0
						? clampWidth(record.width)
						: MessagePopupLayout.configuredBoxWidth();
				panel.height = record.manualSize
						? Math.max(MIN_HEIGHT, record.height)
						: DEFAULT_HEIGHT;
				panel.manualSize = record.manualSize;
				panel.order = record.order;
				PANELS.put(key(target), panel);
			}
		}
		for (PopOutPanel panel : panelsSnapshot()) {
			fetchHistory(panel);
		}
	}

	public static boolean hasPanels() {
		synchronized (LOCK) {
			return !PANELS.isEmpty();
		}
	}

	public static boolean isOpen(ReplyTarget target) {
		if (target == null) {
			return false;
		}
		synchronized (LOCK) {
			return PANELS.containsKey(key(target));
		}
	}

	public static List<PopOutPanel> panelsSnapshot() {
		synchronized (LOCK) {
			return new ArrayList<>(PANELS.values());
		}
	}

	public static PopOutPanel panel(ReplyTarget target) {
		if (target == null) {
			return null;
		}
		synchronized (LOCK) {
			return PANELS.get(key(target));
		}
	}

	public static String consumeNotice() {
		String value = notice;
		notice = null;
		return value;
	}

	public static String peekNotice() {
		return notice;
	}

	/**
	 * Opens a pop-out for {@code target}. Returns false when no non-overlapping slot exists.
	 */
	public static boolean open(
			ReplyTarget target,
			String title,
			long avatarUserId,
			List<ChatMessage> seedMessages
	) {
		if (target == null || !target.isValid()) {
			return false;
		}
		restoreIfNeeded();
		synchronized (LOCK) {
			if (PANELS.containsKey(key(target))) {
				return true;
			}
		}

		Minecraft client = Minecraft.getInstance();
		int screenW = Math.max(1, client.getWindow().getGuiScaledWidth());
		int screenH = Math.max(1, client.getWindow().getGuiScaledHeight());
		int width = MessagePopupLayout.configuredBoxWidth();
		int height = DEFAULT_HEIGHT;
		List<Rect> blockers = blockerRects(null, screenW, screenH);
		int[] slot = findFreeSlot(screenW, screenH, width, height, blockers);
		if (slot == null) {
			setNotice("No available pop-out space");
			return false;
		}

		PopOutPanel panel = new PopOutPanel(target, safeTitle(title), avatarUserId);
		panel.width = width;
		panel.height = height;
		panel.manualSize = false;
		panel.normalizedX = MessagePopupLayout.normalizeX(screenW, slot[0], width);
		panel.normalizedY = MessagePopupLayout.normalizeY(screenH, slot[1], height);
		if (seedMessages != null) {
			for (ChatMessage message : seedMessages) {
				panel.append(message, false);
			}
		}
		synchronized (LOCK) {
			panel.order = PANELS.size();
			PANELS.put(key(target), panel);
		}
		persistAll();
		if (seedMessages == null || seedMessages.isEmpty()) {
			fetchHistory(panel);
		}
		return true;
	}

	public static void close(ReplyTarget target) {
		if (target == null) {
			return;
		}
		synchronized (LOCK) {
			PANELS.remove(key(target));
		}
		PopOutChatPrefs.remove(target);
		persistAll();
	}

	public static void resetSize(ReplyTarget target) {
		PopOutPanel panel = panel(target);
		if (panel == null) {
			return;
		}
		panel.manualSize = false;
		panel.width = MessagePopupLayout.configuredBoxWidth();
		panel.height = DEFAULT_HEIGHT;
		persistPanel(panel);
	}

	public static void setLayout(
			ReplyTarget target,
			float normalizedX,
			float normalizedY,
			int width,
			int height,
			boolean manualSize
	) {
		PopOutPanel panel = panel(target);
		if (panel == null) {
			return;
		}
		panel.normalizedX = MessagePopupLayout.clamp01(normalizedX);
		panel.normalizedY = MessagePopupLayout.clamp01(normalizedY);
		panel.width = clampWidth(width);
		panel.height = Math.max(MIN_HEIGHT, height);
		panel.manualSize = manualSize;
		persistPanel(panel);
	}

	public static void appendLive(ReplyTarget target, ChatMessage message) {
		if (target == null || message == null) {
			return;
		}
		restoreIfNeeded();
		PopOutPanel panel = panel(target);
		if (panel == null) {
			return;
		}
		Minecraft.getInstance().execute(() -> panel.append(message, true));
	}

	public static void appendSelf(ReplyTarget target, ChatMessage message) {
		appendLive(target, message);
	}

	public static PanelGeometry geometry(PopOutPanel panel, int screenW, int screenH) {
		if (panel == null) {
			return null;
		}
		Font font = Minecraft.getInstance().font;
		int width = clampWidth(panel.width > 0 ? panel.width : MessagePopupLayout.configuredBoxWidth());
		int preferredLimit = MessagePopupLayout.clampVisibleMessageLimit(
				BlobcraftConfig.get().messagePopupVisibleMessageLimit);

		List<Rect> blockers = new ArrayList<>();
		for (PopOutPanel other : panelsSnapshot()) {
			if (other == panel) {
				continue;
			}
			PanelGeometry otherGeo = geometryWithoutCollision(other, screenW, screenH, preferredLimit, font);
			if (otherGeo != null) {
				blockers.add(new Rect(otherGeo.x(), otherGeo.y(), otherGeo.width(), otherGeo.totalHeight()));
			}
		}

		MessagePopupLayout.FitResult fit;
		int x;
		int y;
		int totalHeight;
		if (panel.manualSize) {
			int height = Math.clamp(panel.height, MIN_HEIGHT, Math.max(MIN_HEIGHT, screenH));
			int messageBudget = Math.max(
					MessagePopupLayout.MESSAGE_ROW_HEIGHT,
					height - MessagePopupLayout.popOutChromeHeight(true));
			fit = MessagePopupLayout.fitMessages(
					font,
					panel.messagesView(),
					width,
					messageBudget,
					Integer.MAX_VALUE
			);
			totalHeight = height;
			x = MessagePopupLayout.pixelX(screenW, panel.normalizedX, width);
			y = MessagePopupLayout.pixelY(screenH, panel.normalizedY, totalHeight);
			int[] placed = resolvePlacement(x, y, width, totalHeight, screenW, screenH, blockers);
			x = placed[0];
			y = placed[1];
		} else {
			fit = MessagePopupLayout.fitMessages(
					font,
					panel.messagesView(),
					width,
					Math.max(MessagePopupLayout.MESSAGE_ROW_HEIGHT, screenH - MessagePopupLayout.popOutChromeHeight(true)),
					preferredLimit
			);
			totalHeight = MessagePopupLayout.popOutChromeHeight(true) + fit.contentHeight();
			totalHeight = Math.min(totalHeight, screenH);
			if (totalHeight < MIN_HEIGHT) {
				totalHeight = Math.min(MIN_HEIGHT, screenH);
			}
			x = MessagePopupLayout.pixelX(screenW, panel.normalizedX, width);
			y = MessagePopupLayout.pixelY(screenH, panel.normalizedY, totalHeight);

			// Prefer growing downward from the stored top; if clipped, grow upward.
			int preferredTop = y;
			if (preferredTop + totalHeight > screenH) {
				preferredTop = Math.max(0, screenH - totalHeight);
			}
			if (preferredTop < 0) {
				preferredTop = 0;
			}
			int[] placed = resolvePlacement(x, preferredTop, width, totalHeight, screenW, screenH, blockers);
			x = placed[0];
			y = placed[1];

			// If collisions or screen force a smaller footprint, refit messages.
			int available = Math.max(
					MessagePopupLayout.MESSAGE_ROW_HEIGHT,
					Math.min(totalHeight, screenH - y) - MessagePopupLayout.popOutChromeHeight(true));
			fit = MessagePopupLayout.fitMessages(
					font,
					panel.messagesView(),
					width,
					available,
					preferredLimit
			);
			totalHeight = Math.min(screenH - y, MessagePopupLayout.popOutChromeHeight(true) + fit.contentHeight());
			totalHeight = Math.max(Math.min(MIN_HEIGHT, screenH), totalHeight);
		}

		int contentHeight = Math.max(0, totalHeight - MessagePopupLayout.popOutChromeHeight(true)
				+ MessagePopupLayout.PADDING + MessagePopupLayout.TIMER_BAR_HEIGHT + 1);
		// content region inside chrome: from below header to above bottom padding
		int headerBottom = MessagePopupLayout.PADDING + MessagePopupLayout.HEADER_HEIGHT + MessagePopupLayout.CONTENT_GAP;
		int bottomPad = MessagePopupLayout.PADDING;
		contentHeight = Math.max(0, totalHeight - headerBottom - bottomPad);

		return new PanelGeometry(x, y, width, totalHeight, contentHeight, fit.visibleMessages(), fit.hiddenMessages());
	}

	private static PanelGeometry geometryWithoutCollision(
			PopOutPanel panel,
			int screenW,
			int screenH,
			int preferredLimit,
			Font font
	) {
		int width = clampWidth(panel.width > 0 ? panel.width : MessagePopupLayout.configuredBoxWidth());
		MessagePopupLayout.FitResult fit;
		int totalHeight;
		if (panel.manualSize) {
			totalHeight = Math.clamp(panel.height, MIN_HEIGHT, Math.max(MIN_HEIGHT, screenH));
			int messageBudget = Math.max(
					MessagePopupLayout.MESSAGE_ROW_HEIGHT,
					totalHeight - MessagePopupLayout.popOutChromeHeight(true));
			fit = MessagePopupLayout.fitMessages(
					font, panel.messagesView(), width, messageBudget, Integer.MAX_VALUE);
		} else {
			fit = MessagePopupLayout.fitMessages(
					font,
					panel.messagesView(),
					width,
					Math.max(MessagePopupLayout.MESSAGE_ROW_HEIGHT, screenH - MessagePopupLayout.popOutChromeHeight(true)),
					preferredLimit
			);
			totalHeight = Math.min(screenH, MessagePopupLayout.popOutChromeHeight(true) + fit.contentHeight());
			totalHeight = Math.max(Math.min(MIN_HEIGHT, screenH), totalHeight);
		}
		int x = MessagePopupLayout.clampX(screenW, MessagePopupLayout.pixelX(screenW, panel.normalizedX, width), width);
		int y = MessagePopupLayout.clampY(screenH, MessagePopupLayout.pixelY(screenH, panel.normalizedY, totalHeight), totalHeight);
		int headerBottom = MessagePopupLayout.PADDING + MessagePopupLayout.HEADER_HEIGHT + MessagePopupLayout.CONTENT_GAP;
		int contentHeight = Math.max(0, totalHeight - headerBottom - MessagePopupLayout.PADDING);
		return new PanelGeometry(x, y, width, totalHeight, contentHeight, fit.visibleMessages(), fit.hiddenMessages());
	}

	public static int[] resolvePlacement(
			int x,
			int y,
			int w,
			int h,
			int screenW,
			int screenH,
			List<Rect> blockers
	) {
		x = MessagePopupLayout.clampX(screenW, x, w);
		y = MessagePopupLayout.clampY(screenH, y, h);
		if (blockers == null || blockers.isEmpty()) {
			return new int[]{x, y};
		}
		for (int pass = 0; pass < 24; pass++) {
			boolean moved = false;
			for (Rect other : blockers) {
				if (!intersects(x, y, w, h, other.x, other.y, other.w, other.h)) {
					continue;
				}
				int moveRight = other.x + other.w - x;
				int moveLeft = x + w - other.x;
				int moveDown = other.y + other.h - y;
				int moveUp = y + h - other.y;
				int best = Math.min(Math.min(moveRight, moveLeft), Math.min(moveDown, moveUp));
				if (best == moveRight) {
					x += moveRight;
				} else if (best == moveLeft) {
					x -= moveLeft;
				} else if (best == moveDown) {
					y += moveDown;
				} else {
					y -= moveUp;
				}
				x = MessagePopupLayout.clampX(screenW, x, w);
				y = MessagePopupLayout.clampY(screenH, y, h);
				moved = true;
			}
			if (!moved) {
				break;
			}
		}
		// Final hard reject overlap by shoving to the first free candidate near the desired point.
		if (overlapsAny(x, y, w, h, blockers)) {
			int[] free = findFreeSlot(screenW, screenH, w, h, blockers);
			if (free != null) {
				return free;
			}
		}
		return new int[]{x, y};
	}

	public static int[] findFreeSlot(int screenW, int screenH, int w, int h, List<Rect> blockers) {
		w = Math.min(w, screenW);
		h = Math.min(h, screenH);
		if (w <= 0 || h <= 0) {
			return null;
		}
		int stepX = Math.max(8, w / 4);
		int stepY = Math.max(8, h / 4);
		for (int y = 0; y <= screenH - h; y += stepY) {
			for (int x = 0; x <= screenW - w; x += stepX) {
				if (!overlapsAny(x, y, w, h, blockers)) {
					return new int[]{x, y};
				}
			}
		}
		// Exact corners / edges as a last pass.
		int[][] candidates = {
				{0, 0},
				{Math.max(0, screenW - w), 0},
				{0, Math.max(0, screenH - h)},
				{Math.max(0, screenW - w), Math.max(0, screenH - h)},
				{Math.max(0, (screenW - w) / 2), Math.max(0, (screenH - h) / 2)}
		};
		for (int[] candidate : candidates) {
			if (!overlapsAny(candidate[0], candidate[1], w, h, blockers)) {
				return candidate;
			}
		}
		return null;
	}

	public static boolean canPlaceDefault(int screenW, int screenH) {
		List<Rect> blockers = new ArrayList<>();
		for (PopOutPanel panel : panelsSnapshot()) {
			PanelGeometry geo = geometry(panel, screenW, screenH);
			if (geo != null) {
				blockers.add(new Rect(geo.x(), geo.y(), geo.width(), geo.totalHeight()));
			}
		}
		return findFreeSlot(
				screenW,
				screenH,
				MessagePopupLayout.configuredBoxWidth(),
				DEFAULT_HEIGHT,
				blockers
		) != null;
	}

	public static List<Rect> blockerRects(PopOutPanel except, int screenW, int screenH) {
		List<Rect> blockers = new ArrayList<>();
		Font font = Minecraft.getInstance().font;
		int preferredLimit = MessagePopupLayout.clampVisibleMessageLimit(
				BlobcraftConfig.get().messagePopupVisibleMessageLimit);
		for (PopOutPanel other : panelsSnapshot()) {
			if (other == except) {
				continue;
			}
			PanelGeometry geo = geometryWithoutCollision(other, screenW, screenH, preferredLimit, font);
			if (geo != null) {
				blockers.add(new Rect(geo.x(), geo.y(), geo.width(), geo.totalHeight()));
			}
		}
		return blockers;
	}

	private static void fetchHistory(PopOutPanel panel) {
		DiscordSession session = DiscordBootstrap.getSession();
		if (session == null || !session.isReady()) {
			return;
		}
		CompletableHistory(panel, session);
	}

	private static void CompletableHistory(PopOutPanel panel, DiscordSession session) {
		var future = panel.target.kind() == ReplyTarget.Kind.DM
				? session.fetchDmHistory(panel.target.id(), HISTORY_SEED)
				: session.fetchLobbyHistory(panel.target.id(), HISTORY_SEED);
		future.whenComplete((list, error) -> Minecraft.getInstance().execute(() -> {
			if (error != null || list == null || panel(panel.target) != panel) {
				return;
			}
			panel.replaceHistory(list);
		}));
	}

	/** Called when Discord becomes ready so restored panels can load history. */
	public static void onDiscordReady() {
		restoreIfNeeded();
		DiscordSession session = DiscordBootstrap.getSession();
		if (session == null) {
			return;
		}
		for (PopOutPanel panel : panelsSnapshot()) {
			if (panel.messageCount() == 0) {
				CompletableHistory(panel, session);
			}
		}
	}

	private static void persistPanel(PopOutPanel panel) {
		PopOutChatPrefs.upsert(toRecord(panel));
	}

	private static void persistAll() {
		List<PopOutChatPrefs.PanelRecord> records = new ArrayList<>();
		int order = 0;
		for (PopOutPanel panel : panelsSnapshot()) {
			panel.order = order++;
			records.add(toRecord(panel));
		}
		PopOutChatPrefs.replaceAll(records);
	}

	private static PopOutChatPrefs.PanelRecord toRecord(PopOutPanel panel) {
		PopOutChatPrefs.PanelRecord record = new PopOutChatPrefs.PanelRecord();
		record.kind = panel.target.kind().name();
		record.id = Long.toString(panel.target.id());
		record.title = panel.title;
		record.avatarUserId = panel.avatarUserId;
		record.normalizedX = panel.normalizedX;
		record.normalizedY = panel.normalizedY;
		record.width = panel.width;
		record.height = panel.height;
		record.manualSize = panel.manualSize;
		record.order = panel.order;
		return record;
	}

	private static void setNotice(String text) {
		notice = text;
		DiscordOverlayRenderer.showNotice(
				text == null || text.isBlank() ? "No available pop-out space" : text
		);
	}

	public static int clampWidth(int width) {
		int configured = MessagePopupLayout.configuredBoxWidth();
		int min = MIN_WIDTH;
		int max = Math.max(min, MAX_WIDTH);
		if (width <= 0) {
			return configured;
		}
		return Math.clamp(width, min, max);
	}

	public static String key(ReplyTarget target) {
		return target.kind().name() + ":" + target.id();
	}

	private static String safeTitle(String title) {
		return title == null || title.isBlank() ? "Discord" : title.trim();
	}

	public static boolean overlapsAny(int x, int y, int w, int h, List<Rect> blockers) {
		if (blockers == null) {
			return false;
		}
		for (Rect other : blockers) {
			if (intersects(x, y, w, h, other.x, other.y, other.w, other.h)) {
				return true;
			}
		}
		return false;
	}

	public static boolean intersects(int x1, int y1, int w1, int h1, int x2, int y2, int w2, int h2) {
		return x1 < x2 + w2 && x1 + w1 > x2 && y1 < y2 + h2 && y1 + h1 > y2;
	}

	public record PanelGeometry(
			int x,
			int y,
			int width,
			int totalHeight,
			int contentHeight,
			int visibleMessages,
			int hiddenMessages
	) {
	}

	public record Rect(int x, int y, int w, int h) {
	}

	public static final class PopOutPanel {
		public final ReplyTarget target;
		public String title;
		public long avatarUserId;
		public float normalizedX;
		public float normalizedY;
		public int width;
		public int height;
		public boolean manualSize;
		public int order;
		private final List<ChatMessage> messages = new ArrayList<>();
		private final Object messageLock = new Object();

		PopOutPanel(ReplyTarget target, String title, long avatarUserId) {
			this.target = target;
			this.title = title;
			this.avatarUserId = avatarUserId;
		}

		public List<ChatMessage> messagesView() {
			synchronized (messageLock) {
				return List.copyOf(messages);
			}
		}

		public int messageCount() {
			synchronized (messageLock) {
				return messages.size();
			}
		}

		void replaceHistory(List<ChatMessage> history) {
			ChatMessage last = null;
			synchronized (messageLock) {
				messages.clear();
				if (history != null) {
					messages.addAll(history);
					trimLocked();
				}
				if (!messages.isEmpty()) {
					last = messages.getLast();
				}
			}
			if (last != null && !last.self() && target.kind() == ReplyTarget.Kind.DM) {
				avatarUserId = last.authorId();
				title = last.authorName();
			}
		}

		void append(ChatMessage message, boolean dedupe) {
			if (message == null) {
				return;
			}
			synchronized (messageLock) {
				if (dedupe) {
					// Scan newest-first so self-message reconciliation targets the latest send.
					for (int i = messages.size() - 1; i >= 0; i--) {
						ChatMessage existing = messages.get(i);
						if (message.id() != 0L && existing.id() == message.id()) {
							messages.set(i, message);
							return;
						}
						if (!existing.self() || !message.self()
								|| !existing.content().equals(message.content())) {
							continue;
						}
						// Discord echo of a message we already show locally: upgrade in place.
						if (message.id() > 0L && existing.id() <= 0L) {
							messages.set(i, message);
							return;
						}
						// Late local send-state update whose entry was already upgraded to the echo.
						if (message.id() <= 0L && existing.id() > 0L
								&& message.sendState() != ChatMessage.SendState.PENDING) {
							return;
						}
					}
				}
				messages.add(message);
				trimLocked();
			}
			if (!message.self()) {
				if (target.kind() == ReplyTarget.Kind.DM) {
					avatarUserId = message.authorId();
					title = message.authorName();
				}
			}
		}

		private void trimLocked() {
			while (messages.size() > MAX_RETAINED_MESSAGES) {
				messages.removeFirst();
			}
		}
	}
}
