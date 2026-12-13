package cn.autoforged.module_shop_tags.core.cache;

import cn.autoforged.module_shop_tags.core.model.EffectiveTagSet;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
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
    private final LongAdder hits = new LongAdder();
    private final LongAdder misses = new LongAdder();
    private final LongAdder forced = new LongAdder();
    private final LongAdder computes = new LongAdder();
    private final LongAdder invalidations = new LongAdder();
    private final LongAdder invalidateAlls = new LongAdder();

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
     * 计数桩（任务 8.8 / 7.13）：给诊断命令与人工验收提供"命中/未命中/强制刷新/失效"的可读证据，
     * 不参与判定逻辑，也不上报到任何外部服务。
     */
    public record Stats(long hits, long misses, long forced, long computes, long invalidations, long invalidateAlls,
            long cached) {
    }

    public Stats stats() {
        return new Stats(this.hits.sum(), this.misses.sum(), this.forced.sum(), this.computes.sum(),
                this.invalidations.sum(), this.invalidateAlls.sum(), this.cache.size());
    }

    /** 清零计数（不影响缓存内容），仅用于诊断前后对照。 */
    public void resetStats() {
        this.hits.reset();
        this.misses.reset();
        this.forced.reset();
        this.computes.reset();
        this.invalidations.reset();
        this.invalidateAlls.reset();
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
                this.hits.increment();
                return entry.tags();
            }
        }
        if (forceFresh) {
            this.forced.increment();
        } else {
            this.misses.increment();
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
        this.computes.increment();
        this.cache.put(playerId, new Entry(tags, version, now + this.ttlMs));
        return tags;
    }

    public void invalidate(UUID playerId) {
        if (playerId != null) {
            this.invalidations.increment();
            this.cache.remove(playerId);
        }
    }

    public void invalidateAll() {
        this.invalidateAlls.increment();
        this.cache.clear();
    }

    public int size() {
        return this.cache.size();
    }
}
