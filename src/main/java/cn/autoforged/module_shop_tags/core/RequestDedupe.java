package cn.autoforged.module_shop_tags.core;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 请求去重：同一玩家短时间内的重复请求（重发包、双击）只处理一次。
 *
 * <p>LRU 上限 128 条，超出后淘汰最久未用的；条目在 {@link #WINDOW_MS} 之后视为过期。</p>
 */
public final class RequestDedupe {

    /** 去重窗口：同一 requestId 在这段时间内只生效一次。 */
    public static final long WINDOW_MS = 30_000L;
    public static final int CAPACITY = 128;

    private final Map<String, Long> seen = new LinkedHashMap<>(CAPACITY, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
            return size() > CAPACITY;
        }
    };
    private final long windowMs;

    public RequestDedupe() {
        this(WINDOW_MS);
    }

    public RequestDedupe(long windowMs) {
        this.windowMs = windowMs;
    }

    /** 首次出现返回 false（放行），重复返回 true（丢弃）。 */
    public synchronized boolean duplicate(UUID player, String requestId, long nowMs) {
        if (player == null || requestId == null || requestId.isBlank()) {
            return false;
        }
        String key = player + "|" + requestId;
        Long last = this.seen.get(key);
        if (last != null && nowMs - last < this.windowMs) {
            return true;
        }
        this.seen.put(key, nowMs);
        return false;
    }

    public synchronized int size() {
        return this.seen.size();
    }

    public synchronized void clear() {
        this.seen.clear();
    }
}
