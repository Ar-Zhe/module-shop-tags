package cn.autoforged.module_shop_tags.core.inheritance;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** 树形阶段：只继承祖先路径，兄弟分支互不影响。 */
class StageInheritanceTreeTest {

    @Test
    void siblingBranchesDoNotLeak() {
        TagKey root = TagKey.of("stage", "root");
        TagKey mage = TagKey.of("stage", "mage");
        TagKey priest = TagKey.of("stage", "priest");
        TagKey warrior = TagKey.of("stage", "warrior");
        StageOrder order = StageOrder.tree(List.of(root, mage, priest, warrior),
                Map.of(mage, root, priest, mage, warrior, root));

        assertEquals(Set.of(root, mage, priest), StageInheritance.effectiveStages(order, Set.of(priest)));
        assertEquals(Set.of(root, warrior), StageInheritance.effectiveStages(order, Set.of(warrior)));
        assertFalse(StageInheritance.effectiveStages(order, Set.of(priest)).contains(warrior));
    }

    @Test
    void unknownRawStageGrantsNothing() {
        TagKey root = TagKey.of("stage", "root");
        StageOrder order = StageOrder.tree(List.of(root), Map.of());
        assertEquals(Set.of(), StageInheritance.effectiveStages(order, Set.of(TagKey.of("stage", "other"))));
    }
}
