package cn.autoforged.module_shop_tags.core.inheritance;

import cn.autoforged.module_shop_tags.core.facts.PlayerFacts;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.Set;

/** 把一个维度的原始事实（阶段/职业/权限/任务…）解析成标签集合。 */
@FunctionalInterface
public interface DimensionResolver {

    Set<TagKey> resolve(PlayerFacts facts);
}
