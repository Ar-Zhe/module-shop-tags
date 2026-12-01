package cn.autoforged.module_shop_tags.core.expr;

import java.util.List;

/** 任一子条件满足。 */
public record OrNode(List<ConditionNode> children) implements ConditionNode {

    public OrNode {
        children = List.copyOf(children == null ? List.of() : children);
    }
}
