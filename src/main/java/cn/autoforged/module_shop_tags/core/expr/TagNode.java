package cn.autoforged.module_shop_tags.core.expr;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.Objects;

/** 叶子节点：玩家有效标签中是否包含该标签。 */
public record TagNode(TagKey key) implements ConditionNode {

    public TagNode {
        Objects.requireNonNull(key, "key");
    }
}
