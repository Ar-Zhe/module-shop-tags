package cn.autoforged.module_shop_tags.core.inheritance;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 管理员显式配置的阶段图（非字母序，需求 11.1）。
 *
 * <p>{@code tree=false} 保留旧的线性顺序语义：命中最高下标就继承前缀。
 * {@code tree=true} 时每个阶段沿 {@link #parents()} 回溯，只继承自己的祖先路径，
 * 因此第二阶段的「法师」分支不会继承「战士」分支。</p>
 */
public record StageOrder(List<TagKey> ordered, Map<TagKey, TagKey> parents, boolean tree) {

    public static final StageOrder EMPTY = new StageOrder(List.of());

    public StageOrder {
        ordered = List.copyOf(ordered == null ? List.of() : ordered);
        Map<TagKey, TagKey> copy = new LinkedHashMap<>();
        if (parents != null) {
            parents.forEach((child, parent) -> {
                if (child != null && parent != null) {
                    copy.put(child, parent);
                }
            });
        }
        parents = Collections.unmodifiableMap(copy);
    }

    /** 兼容旧调用：线性顺序、无父节点。 */
    public StageOrder(List<TagKey> ordered) {
        this(ordered, Map.of(), false);
    }

    public int indexOf(TagKey key) {
        return ordered.indexOf(key);
    }

    public boolean isEmpty() {
        return ordered.isEmpty();
    }

    public TagKey parentOf(TagKey key) {
        return parents.get(key);
    }

    public static StageOrder of(List<TagKey> keys) {
        return new StageOrder(keys);
    }

    public static StageOrder tree(List<TagKey> keys, Map<TagKey, TagKey> parents) {
        return new StageOrder(keys, parents, true);
    }
}
