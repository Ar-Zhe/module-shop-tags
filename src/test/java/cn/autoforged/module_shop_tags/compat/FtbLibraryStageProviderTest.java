package cn.autoforged.module_shop_tags.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** 阶段来源的零依赖授予入口：显式命名空间优先，裸标签只镜像已配置的阶段。 */
class FtbLibraryStageProviderTest {

    @Test
    void bareEntityTagMirrorsConfiguredStage() {
        Set<TagKey> out = FtbLibraryStageProvider.map(List.of("Day1", "vip"), List.of("Day1", "Day2"));
        assertEquals(Set.of(TagKey.of("stage", "Day1")), out);
    }

    @Test
    void undefinedBareTagIsNotInvented() {
        assertTrue(FtbLibraryStageProvider.map(List.of("Day1"), List.of("Day2")).isEmpty());
    }

    @Test
    void bareDisplayNameMirrorsConfiguredStage() {
        Set<TagKey> out = FtbLibraryStageProvider.map(List.of("一阶段"), List.of("Day1"),
                java.util.Map.of("一阶段", TagKey.of("stage", "Day1")));
        assertEquals(Set.of(TagKey.of("stage", "Day1")), out);
    }

    @Test
    void explicitStagePrefixWorksWithoutCandidate() {
        Set<TagKey> out = FtbLibraryStageProvider.map(List.of("stage:Day9", "ftb:Day8"), List.of());
        assertEquals(Set.of(TagKey.of("stage", "Day9"), TagKey.of("stage", "Day8")), out);
    }
}
