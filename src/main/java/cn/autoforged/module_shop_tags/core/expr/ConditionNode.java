package cn.autoforged.module_shop_tags.core.expr;

/** 条件树节点：标签原子 + 与/或/非组合（不可变）。 */
public sealed interface ConditionNode permits TagNode, AndNode, OrNode, NotNode {
}
