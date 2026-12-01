package cn.autoforged.module_shop_tags.core.cache;

import cn.autoforged.module_shop_tags.core.model.EffectiveTagSet;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * 玩家有效标签缓存内核（纯 Java，时钟可注入）。
 *
 * <p>默认 TTL 5 秒；{@code forceFresh}（权威判定）必须绕过缓存重新计算（需求 12.4）。
 * 缓存键是玩家 UUID，值同时记录"数据版本"，版本变化立即失效，避免配置改动后读到旧结果。</p>
 */
public final class TagCacheCore {

    public static final long DEFAULT_TTL_MS = 5_000L;

    private final long ttlMs;
    private final LongSupplier clock;
    private final Map<UUID, Entry> cache = new ConcurrentHashMap<>();

    private record Entry(EffectiveTagSet tags, long version, long expiresAt) {
    }

    public TagCacheCore() {
        this(DEFAULT_TTL_MS, System::currentTimeMillis);
    }

    public TagCacheCore(long ttlMs, LongSupplier clock) {
        this.ttlMs = Math.max(0L, ttlMs);
        this.clock = clock == null ? System::currentTimeMillis : clock;
    }

    public long ttlMs() {
        return this.ttlMs;
    }

    /**
     * 取玩家有效标签。
     *
     * @param playerId   玩家
     * @param version    数据版本（阶段顺序/职业映射/仓库变化的组合）
     * @param forceFresh true 表示权威判定，忽略缓存
     * @param loader     真正的计算逻辑
     */
    public EffectiveTagSet get(UUID playerId, long version, boolean forceFresh, Supplier<EffectiveTagSet> loader) {
        if (playerId == null) {
            return EffectiveTagSet.empty();
        }
        long now = this.clock.getAsLong();
        if (!forceFresh) {
            Entry entry = this.cache.get(playerId);
            if (entry != null && entry.version() == version && now < entry.expiresAt()) {
                return entry.tags();
            }
        }
        EffectiveTagSet tags;
        try {
            tags = loader == null ? EffectiveTagSet.empty() : loader.get();
        } catch (RuntimeException exception) {
            tags = EffectiveTagSet.empty();
        }
        if (tags == null) {
            tags = EffectiveTagSet.empty();
        }
        this.cache.put(playerId, new Entry(tags, version, now + this.ttlMs));
        return tags;
    }

    public void invalidate(UUID playerId) {
        if (playerId != null) {
            this.cache.remove(playerId);
        }
    }

    public void invalidateAll() {
        this.cache.clear();
    }

    public int size() {
        return this.cache.size();
    }
}
