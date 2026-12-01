package cn.autoforged.module_shop_tags.core.facts;

import cn.autoforged.module_shop_tags.core.inheritance.DimensionResolver;
import cn.autoforged.module_shop_tags.core.model.EffectiveTagSet;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 各维度解析结果取并集去重（需求 11.7）。 */
public final class EffectiveTagCalculator {

    private EffectiveTagCalculator() {
    }

    public static EffectiveTagSet compute(List<DimensionResolver> resolvers, PlayerFacts facts) {
        if (resolvers == null || resolvers.isEmpty() || facts == null) {
            return EffectiveTagSet.empty();
        }
        Set<TagKey> union = new LinkedHashSet<>();
        for (DimensionResolver resolver : resolvers) {
            if (resolver == null) {
                continue;
            }
            Set<TagKey> part;
            try {
                part = resolver.resolve(facts);
            } catch (RuntimeException exception) {
                continue;
            }
            if (part != null) {
                union.addAll(part);
            }
        }
        return EffectiveTagSet.of(union);
    }
}
