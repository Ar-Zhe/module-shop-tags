package cn.autoforged.module_shop_tags.core.expr;

/**
 * 条件树的规模上限：嵌套深度 6、节点总数 32（需求 10.2）。
 *
 * <p>保存时由 {@link ConditionValidator} 拒绝超限树，求值时再断言一次，超限按不满足处理。</p>
 */
public final class ConditionLimits {

    public static final int MAX_DEPTH = 6;
    public static final int MAX_NODES = 32;

    private ConditionLimits() {
    }

    /** 最大嵌套层数：叶子为 1。 */
    public static int depth(ConditionNode node) {
        if (node == null) {
            return 0;
        }
        if (node instanceof TagNode) {
            return 1;
        }
        if (node instanceof NotNode not) {
            return 1 + depth(not.child());
        }
        if (node instanceof AndNode and) {
            return 1 + maxDepth(and.children());
        }
        if (node instanceof OrNode or) {
            return 1 + maxDepth(or.children());
        }
        return 1;
    }

    /** 节点总数（含根）。 */
    public static int nodes(ConditionNode node) {
        if (node == null) {
            return 0;
        }
        if (node instanceof TagNode) {
            return 1;
        }
        if (node instanceof NotNode not) {
            return 1 + nodes(not.child());
        }
        if (node instanceof AndNode and) {
            return 1 + sumNodes(and.children());
        }
        if (node instanceof OrNode or) {
            return 1 + sumNodes(or.children());
        }
        return 1;
    }

    private static int maxDepth(java.util.List<ConditionNode> children) {
        int best = 0;
        for (ConditionNode child : children) {
            best = Math.max(best, depth(child));
        }
        return best;
    }

    private static int sumNodes(java.util.List<ConditionNode> children) {
        int total = 0;
        for (ConditionNode child : children) {
            total += nodes(child);
        }
        return total;
    }
}
