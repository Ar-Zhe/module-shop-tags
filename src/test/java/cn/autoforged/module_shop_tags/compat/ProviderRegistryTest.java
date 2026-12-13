package cn.autoforged.module_shop_tags.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import net.minecraft.server.level.ServerPlayer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 来源隔离：重复注册、依赖缺失、抛异常与 LinkageError 都不得影响其它来源。 */
class ProviderRegistryTest {

    @BeforeEach
    void setUp() {
        ProviderRegistry.clearForTests();
        ProviderRegistry.resetStats();
    }

    @AfterEach
    void tearDown() {
        ProviderRegistry.clearForTests();
    }

    private static TagProvider provider(String id, boolean available, Collection<TagKey> keys) {
        return new TagProvider() {
            @Override
            public String sourceId() {
                return id;
            }

            @Override
            public boolean available() {
                return available;
            }

            @Override
            public Collection<TagKey> enumerate(ServerPlayer player) {
                return keys;
            }
        };
    }

    @Test
    void duplicateSourceKeepsFirst() {
        ProviderRegistry.register(provider("a", true, List.of(TagKey.of("a", "one"))));
        ProviderRegistry.register(provider("a", true, List.of(TagKey.of("a", "two"))));
        assertEquals(1, ProviderRegistry.all().size());
    }

    @Test
    void unavailableProviderIsSkipped() {
        ProviderRegistry.register(provider("a", false, List.of(TagKey.of("a", "one"))));
        assertEquals(0, ProviderRegistry.active().size());
        assertEquals(0, ProviderRegistry.enumerateAll(null).size());
    }

    @Test
    void throwingProviderDoesNotBreakOthers() {
        ProviderRegistry.register(new TagProvider() {
            @Override
            public String sourceId() {
                return "boom";
            }

            @Override
            public Collection<TagKey> enumerate(ServerPlayer player) {
                throw new LinkageError("missing optional mod");
            }
        });
        ProviderRegistry.register(provider("ok", true, List.of(TagKey.of("ok", "tag"))));
        Set<TagKey> all = Set.copyOf(ProviderRegistry.enumerateAll(null));
        assertEquals(Set.of(TagKey.of("ok", "tag")), all);
    }

    @Test
    void availableThrowIsTreatedAsMissing() {
        ProviderRegistry.register(new TagProvider() {
            @Override
            public String sourceId() {
                return "bad";
            }

            @Override
            public boolean available() {
                throw new IllegalStateException("probe failed");
            }
        });
        ProviderRegistry.register(provider("ok", true, List.of(TagKey.of("ok", "tag"))));
        assertEquals(1, ProviderRegistry.active().size());
    }

    @Test
    void scanStatsCountScansFailuresAndTags() {
        ProviderRegistry.register(provider("ok", true, List.of(TagKey.of("ok", "tag"))));
        ProviderRegistry.register(new TagProvider() {
            @Override
            public String sourceId() {
                return "boom";
            }

            @Override
            public Collection<TagKey> enumerate(ServerPlayer player) {
                throw new IllegalStateException("scan failed");
            }
        });
        ProviderRegistry.enumerateAll(null);
        ProviderRegistry.ScanStats stats = ProviderRegistry.stats();
        assertEquals(1L, stats.playerScans());
        assertEquals(1L, stats.failures());
        assertEquals(1L, stats.lastTags());
        assertEquals(2, stats.providers());
        assertEquals(1, stats.failedProviders());
    }

    @Test
    void blankSourceIsIgnored() {
        ProviderRegistry.register(provider("", true, List.of()));
        ProviderRegistry.register(provider(null, true, List.of()));
        assertEquals(0, ProviderRegistry.all().size());
    }
}
