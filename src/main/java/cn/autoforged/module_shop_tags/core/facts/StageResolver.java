package cn.autoforged.module_shop_tags.core.facts;

import cn.autoforged.module_shop_tags.core.inheritance.DimensionResolver;
import cn.autoforged.module_shop_tags.core.inheritance.StageInheritance;
import cn.autoforged.module_shop_tags.core.inheritance.StageOrder;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.LinkedHashSet;
import java.util.Set;

/** 阶段维度：原始阶段按显式顺序做前缀继承后返回。 */
public final class StageResolver implements DimensionResolver {

    /** 维度名：多值，元素是阶段原始 ID。 */
    public static final String DIMENSION = "stage";
    public static final String SOURCE = "stage";
    /** KubeJS 阶段来源并入同一维度，两者都按同一显式顺序继承。 */
    public static final String KUBEJS_SOURCE = "kubejs_stage";

    private final StageOrder order;

    public StageResolver(StageOrder order) {
        this.order = order == null ? StageOrder.EMPTY : order;
    }

    @Override
    public Set<TagKey> resolve(PlayerFacts facts) {
        Set<TagKey> raw = new LinkedHashSet<>();
        for (String id : facts.raw(SOURCE)) {
            raw.add(TagKey.of(SOURCE, id));
        }
        for (String id : facts.raw(KUBEJS_SOURCE)) {
            raw.add(TagKey.of(SOURCE, id));
        }
        return StageInheritance.effectiveStages(this.order, raw);
    }
}
