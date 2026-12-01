package cn.autoforged.module_shop_tags.core.expr;

import cn.autoforged.module_shop_tags.core.model.EffectiveTagSet;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

/** 条件树规模性质（P10）。 */
class ConditionValidatorPropertyTest {

    private static ConditionNode randomTree(Random random, int depth) {
        if (depth <= 0 || random.nextInt(4) == 0) {
            return new TagNode(TagKey.of("stage", "s" + random.nextInt(4)));
        }
        int kind = random.nextInt(3);
        if (kind == 0) {
            return new NotNode(randomTree(random, depth - 1));
        }
        int children = 1 + random.nextInt(3);
        List<ConditionNode> list = new ArrayList<>();
        for (int i = 0; i < children; i++) {
            list.add(randomTree(random, depth - 1));
        }
        return kind == 1 ? new AndNode(list) : new OrNode(list);
    }

    // Feature: module_shop_tags, Property 10: 条件求值遵守深度与节点上限
    @Property(tries = 100)
    void validateMatchesLimits(@ForAll @IntRange(min = 0, max = 8) int depth,
                               @ForAll @IntRange(min = 0, max = 9999) int seed) {
        ConditionNode root = randomTree(new Random(seed), depth);
        boolean within = ConditionLimits.depth(root) <= ConditionLimits.MAX_DEPTH
                && ConditionLimits.nodes(root) <= ConditionLimits.MAX_NODES;
        assertEquals(within, ConditionValidator.validate(root).valid());
        EffectiveTagSet tags = EffectiveTagSet.of(List.of(TagKey.of("stage", "s1")));
        assertDoesNotThrow(() -> ConditionEvaluator.matches(root, tags));
        if (!within) {
            assertFalse(ConditionEvaluator.matches(root, tags), "超限条件必须按不满足处理");
        }
        if (root != null && ConditionLimits.depth(root) > ConditionLimits.MAX_DEPTH) {
            assertEquals(ConditionValidator.TOO_DEEP, ConditionValidator.validate(root).code());
        } else if (root != null && ConditionLimits.nodes(root) > ConditionLimits.MAX_NODES) {
            assertEquals(ConditionValidator.TOO_MANY_NODES, ConditionValidator.validate(root).code());
        }
    }
}
