package cn.autoforged.module_shop_tags.core.facts;

import cn.autoforged.module_shop_tags.core.inheritance.DimensionResolver;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.Set;

/** 职业维度：只取当前值，切换后旧职业不会残留（需求 11.6）。 */
public final class ProfessionResolver implements DimensionResolver {

    public static final String DIMENSION = "profession";
    public static final String SOURCE = "profession";

    @Override
    public Set<TagKey> resolve(PlayerFacts facts) {
        String current = facts.scalar(DIMENSION);
        if (current == null || current.isBlank()) {
            return Set.of();
        }
        return Set.of(TagKey.of(SOURCE, current));
    }
}
