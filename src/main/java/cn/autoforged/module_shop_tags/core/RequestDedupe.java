package cn.autoforged.module_shop_tags.core;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 请求去重：同一玩家短时间内的重复请求（重发包、双击）只处理一次。
 *
 * <p>身份键是「玩家 + 用途 + requestId」，内容摘要用于区分「同 ID 同内容的重试」与
 * 「同 ID 不同内容的冲突」：前者可安全复用首次结果，后者必须显式拒绝。
 * 失败的请求应调用 {@link #release(UUID, String)} 撤销登记，否则客户端修好后重试会被吞掉。</p>
 *
 * <p>LRU 上限 {@link #CAPACITY} 条，超出后淘汰最久未用的；条目在 {@link #WINDOW_MS} 之后视为过期。
 * 进程重启后登记表清空，这是已知边界：跨重启的幂等性由落盘结果与审计承担，不由本类承担。</p>
 */
public final class RequestDedupe {

    /** 去重窗口：同一 requestId 在这段时间内只生效一次。 */
    public static final long WINDOW_MS = 30_000L;
    public static final int CAPACITY = 128;

    /** 登记结果。 */
    public enum Claim {
        /** 首次出现，调用方继续执行。 */
        NEW,
        /** 同 ID 同内容且仍在窗口内：调用方应复用首次结果或直接丢弃。 */
        DUPLICATE,
        /** 同 ID 但内容摘要不同：调用方必须拒绝并提示冲突。 */
        CONFLICT
    }

    private record Entry(long time, String digest) {
    }

    private final Map<String, Entry> seen = new LinkedHashMap<>(CAPACITY, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Entry> eldest) {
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

    /**
     * 登记一次请求。
     *
     * @param digest 内容摘要；{@code null}/空 表示不比较内容（只看 ID）
     */
    public synchronized Claim claim(UUID player, String requestId, String digest, long nowMs) {
        if (player == null || requestId == null || requestId.isBlank()) {
            return Claim.NEW;
        }
        String key = player + "|" + requestId;
        Entry last = this.seen.get(key);
        if (last != null && nowMs - last.time() < this.windowMs) {
            if (digest == null || digest.isBlank() || digest.equals(last.digest())) {
                return Claim.DUPLICATE;
            }
            return Claim.CONFLICT;
        }
        this.seen.put(key, new Entry(nowMs, digest == null ? "" : digest));
        return Claim.NEW;
    }

    /** 撤销登记：执行失败时调用，让客户端重试能真正再跑一次。 */
    public synchronized void release(UUID player, String requestId) {
        if (player == null || requestId == null || requestId.isBlank()) {
            return;
        }
        this.seen.remove(player + "|" + requestId);
    }

    /** 首次出现返回 false（放行），重复返回 true（丢弃）；不比较内容。 */
    public synchronized boolean duplicate(UUID player, String requestId, long nowMs) {
        return claim(player, requestId, null, nowMs) == Claim.DUPLICATE;
    }

    public synchronized int size() {
        return this.seen.size();
    }

    public synchronized void clear() {
        this.seen.clear();
    }
}
