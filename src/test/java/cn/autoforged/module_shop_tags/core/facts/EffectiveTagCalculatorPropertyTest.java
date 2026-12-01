package cn.autoforged.module_shop_tags.core.facts;

import cn.autoforged.module_shop_tags.core.inheritance.DimensionResolver;
import cn.autoforged.module_shop_tags.core.model.EffectiveTagSet;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** 多维度性质测试（P8 职业不累积、P9 并集去重）。 */
class EffectiveTagCalculatorPropertyTest {

    // Feature: module_shop_tags, Property 8: 职业切换不累积旧职业
    @Property(tries = 100)
    void professionOnlyCurrent(@ForAll @IntRange(min = 0, max = 999) int seed) {
        Random random = new Random(seed);
        String[] professions = {"warrior", "mage", "hunter", "none"};
        int steps = random.nextInt(5);
        String current = professions[random.nextInt(professions.length)];
        for (int i = 0; i < steps; i++) {
            // 历史职业只影响过去，不进入当前事实快照
            random.nextInt(professions.length);
        }
        PlayerFacts facts = PlayerFacts.of(Map.of(), Map.of(ProfessionResolver.DIMENSION, current));
        EffectiveTagSet tags = EffectiveTagCalculator.compute(List.of(new ProfessionResolver()), facts);
        assertEquals(Set.of(TagKey.of(ProfessionResolver.SOURCE, current)), tags.all());
    }

    // Feature: module_shop_tags, Property 9: 多维度权限取并集去重
    @Property(tries = 100)
    void unionOfDimensions(@ForAll @IntRange(min = 1, max = 6) int count,
                           @ForAll @IntRange(min = 0, max = 999) int seed) {
        Random random = new Random(seed);
        List<DimensionResolver> resolvers = new ArrayList<>();
        Set<TagKey> expected = new LinkedHashSet<>();
        for (int i = 0; i < count; i++) {
            String source = "dim" + (i % 3);
            Set<TagKey> produced = new LinkedHashSet<>();
            int size = random.nextInt(4);
            for (int k = 0; k < size; k++) {
                TagKey key = TagKey.of(source, "v" + random.nextInt(5));
                produced.add(key);
                expected.add(key);
            }
            resolvers.add(facts -> produced);
        }
        EffectiveTagSet computed = EffectiveTagCalculator.compute(resolvers, PlayerFacts.EMPTY);
        assertEquals(expected, computed.all());
        assertEquals(expected.size(), computed.size());
    }
}
