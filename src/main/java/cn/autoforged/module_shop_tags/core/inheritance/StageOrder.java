package cn.autoforged.module_shop_tags.core.inheritance;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.List;

/**
 * 管理员显式配置的阶段顺序（非字母序，需求 11.1）。
 *
 * <p>顺序即继承关系：靠前的阶段更基础，命中越靠后的阶段就继承越多的前缀。</p>
 */
public record StageOrder(List<TagKey> ordered) {

    public static final StageOrder EMPTY = new StageOrder(List.of());

    public StageOrder {
        ordered = List.copyOf(ordered == null ? List.of() : ordered);
    }

    public int indexOf(TagKey key) {
        return ordered.indexOf(key);
    }

    public boolean isEmpty() {
        return ordered.isEmpty();
    }

    public static StageOrder of(List<TagKey> keys) {
        return new StageOrder(keys);
    }
}
