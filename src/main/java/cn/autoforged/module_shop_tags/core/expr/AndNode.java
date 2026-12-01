package cn.autoforged.module_shop_tags.core.expr;

import java.util.List;

/** 全部子条件都满足。 */
public record AndNode(List<ConditionNode> children) implements ConditionNode {

    public AndNode {
        children = List.copyOf(children == null ? List.of() : children);
    }
}
