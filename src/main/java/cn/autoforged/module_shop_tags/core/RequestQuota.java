package cn.autoforged.module_shop_tags.core;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 每玩家请求配额（固定窗口计数）。
 *
 * <p>网络层本身已限制单片与整体压缩字节，但一个玩家仍可能高频重发合法大小的包；
 * 这里按「玩家 + 用途」做第二道闸门，避免标签/批改请求把主线程拖死。
 * 纯 Java、可注入时钟，便于单测。</p>
 *
 * <p>计数只存在内存，重启即清零——这是限流而非计费，不需要持久化。</p>
 */
public final class RequestQuota {

    /** 写操作：10 秒内最多 40 次（正常人类操作远低于此）。 */
    public static final int WRITE_LIMIT = 40;
    /** 读操作：10 秒内最多 240 次（面板刷新/滚动不会触发这么多）。 */
    public static final int READ_LIMIT = 240;
    public static final long WINDOW_MS = 10_000L;
    /** 记录上限：超出淘汰最久未用的玩家桶，防止大量小号撑爆内存。 */
    public static final int CAPACITY = 512;

    private record Bucket(long windowStart, int count) {
    }

    private final Map<String, Bucket> buckets = new LinkedHashMap<>(CAPACITY, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Bucket> eldest) {
            return size() > CAPACITY;
        }
    };
    private final int limit;
    private final long windowMs;

    public RequestQuota() {
        this(WRITE_LIMIT, WINDOW_MS);
    }

    public RequestQuota(int limit, long windowMs) {
        this.limit = Math.max(1, limit);
        this.windowMs = Math.max(1L, windowMs);
    }

    /**
     * 尝试消耗一次配额。
     *
     * @param bucket 用途（如 {@code write}），不同用途互不挤占
     * @return {@code true} 放行；{@code false} 超限（调用方应丢弃并记日志）
     */
    public synchronized boolean allow(UUID player, String bucket, long nowMs) {
        if (player == null) {
            return false;
        }
        String key = player + "|" + (bucket == null ? "" : bucket);
        Bucket current = this.buckets.get(key);
        if (current == null || nowMs - current.windowStart() >= this.windowMs || nowMs < current.windowStart()) {
            this.buckets.put(key, new Bucket(nowMs, 1));
            return true;
        }
        if (current.count() >= this.limit) {
            return false;
        }
        this.buckets.put(key, new Bucket(current.windowStart(), current.count() + 1));
        return true;
    }

    /** 玩家当前窗口内已用次数（诊断/测试用）。 */
    public synchronized int used(UUID player, String bucket) {
        if (player == null) {
            return 0;
        }
        Bucket current = this.buckets.get(player + "|" + (bucket == null ? "" : bucket));
        return current == null ? 0 : current.count();
    }

    public synchronized int size() {
        return this.buckets.size();
    }

    public synchronized void clear() {
        this.buckets.clear();
    }
}
