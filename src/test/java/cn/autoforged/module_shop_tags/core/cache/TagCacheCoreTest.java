package cn.autoforged.module_shop_tags.core.cache;

import cn.autoforged.module_shop_tags.core.model.EffectiveTagSet;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** TTL / forceFresh / 版本失效。 */
class TagCacheCoreTest {

    private final AtomicLong now = new AtomicLong(1000L);
    private final TagCacheCore cache = new TagCacheCore(5000L, now::get);
    private final UUID player = UUID.randomUUID();
    private int loads;

    private EffectiveTagSet load() {
        this.loads++;
        return EffectiveTagSet.of(List.of(TagKey.of("stage", "s" + this.loads)));
    }

    @Test
    void servesCachedWithinTtl() {
        EffectiveTagSet first = cache.get(player, 1L, false, this::load);
        EffectiveTagSet second = cache.get(player, 1L, false, this::load);
        assertEquals(first, second);
        assertEquals(1, this.loads);
    }

    @Test
    void reloadsAfterTtlExpires() {
        cache.get(player, 1L, false, this::load);
        now.addAndGet(5001L);
        cache.get(player, 1L, false, this::load);
        assertEquals(2, this.loads);
    }

    @Test
    void forceFreshBypassesCache() {
        cache.get(player, 1L, false, this::load);
        cache.get(player, 1L, true, this::load);
        assertEquals(2, this.loads);
    }

    @Test
    void versionChangeInvalidates() {
        cache.get(player, 1L, false, this::load);
        cache.get(player, 2L, false, this::load);
        assertEquals(2, this.loads);
    }

    @Test
    void invalidateDropsPlayer() {
        cache.get(player, 1L, false, this::load);
        cache.invalidate(player);
        cache.get(player, 1L, false, this::load);
        assertEquals(2, this.loads);
        cache.invalidateAll();
        assertEquals(0, cache.size());
    }

    @Test
    void statsCountHitsMissesForcedAndInvalidations() {
        cache.get(player, 1L, false, this::load);
        cache.get(player, 1L, false, this::load);
        cache.get(player, 1L, true, this::load);
        cache.invalidate(player);
        cache.invalidateAll();
        TagCacheCore.Stats stats = cache.stats();
        assertEquals(1L, stats.hits());
        assertEquals(1L, stats.misses());
        assertEquals(1L, stats.forced());
        assertEquals(2L, stats.computes());
        assertEquals(1L, stats.invalidations());
        assertEquals(1L, stats.invalidateAlls());
        cache.resetStats();
        assertEquals(0L, cache.stats().hits());
        assertEquals(0L, cache.stats().forced());
    }

    @Test
    void loaderFailureFallsBackToEmpty() {
        EffectiveTagSet tags = cache.get(player, 1L, true, () -> {
            throw new IllegalStateException("boom");
        });
        assertEquals(EffectiveTagSet.empty(), tags);
    }
}
