package cn.autoforged.module_shop_tags.core.expr;

import java.util.Objects;

/** 取反。 */
public record NotNode(ConditionNode child) implements ConditionNode {

    public NotNode {
        Objects.requireNonNull(child, "child");
    }
}
