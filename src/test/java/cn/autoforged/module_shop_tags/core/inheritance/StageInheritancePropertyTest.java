package cn.autoforged.module_shop_tags.core.inheritance;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 阶段继承的性质测试（P6 前缀、P7 降级收缩）。 */
class StageInheritancePropertyTest {

    private static List<TagKey> order(int size) {
        List<TagKey> out = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            out.add(TagKey.of("stage", "s" + i));
        }
        return out;
    }

    // Feature: module_shop_tags, Property 6: 有效阶段等于阶段顺序的前缀
    @Property(tries = 100)
    void effectiveStagesArePrefix(@ForAll @IntRange(min = 1, max = 8) int size,
                                  @ForAll @IntRange(min = 0, max = 512) int seed) {
        List<TagKey> ordered = order(size);
        Random random = new Random(seed);
        Set<TagKey> raw = new LinkedHashSet<>();
        for (TagKey key : ordered) {
            if (random.nextBoolean()) {
                raw.add(key);
            }
        }
        if (random.nextInt(4) == 0) {
            raw.add(TagKey.of("stage", "foreign"));
        }
        int highest = -1;
        for (TagKey key : raw) {
            highest = Math.max(highest, ordered.indexOf(key));
        }
        Set<TagKey> expected = new LinkedHashSet<>();
        for (int i = 0; i <= highest; i++) {
            expected.add(ordered.get(i));
        }
        assertEquals(expected, StageInheritance.effectiveStages(new StageOrder(ordered), raw));
    }

    // Feature: module_shop_tags, Property 7: 降级立即失去更高阶段
    @Property(tries = 100)
    void downgradeShrinksPrefix(@ForAll @IntRange(min = 2, max = 8) int size,
                                @ForAll @IntRange(min = 0, max = 7) int highIndex,
                                @ForAll @IntRange(min = 0, max = 7) int lowIndex) {
        List<TagKey> ordered = order(size);
        int high = Math.min(highIndex, size - 1);
        int low = Math.min(lowIndex, high);
        StageOrder stageOrder = new StageOrder(ordered);
        Set<TagKey> before = StageInheritance.effectiveStages(stageOrder, Set.of(ordered.get(high)));
        Set<TagKey> after = StageInheritance.effectiveStages(stageOrder, Set.of(ordered.get(low)));
        assertTrue(before.containsAll(after));
        assertTrue(after.size() <= before.size());
        for (int i = low + 1; i <= high; i++) {
            assertFalse(after.contains(ordered.get(i)), "降级后不应保留更高阶段 " + ordered.get(i));
        }
        if (low == high) {
            assertEquals(before, after);
        }
    }
}
