package cn.autoforged.module_shop_tags.core.expr;

import cn.autoforged.module_shop_tags.core.model.TagKey;

/**
 * 条件树校验：结构完整、规模不超限（需求 10.2）。
 *
 * <p>返回的 {@link Result#code()} 是稳定的失败原因码，界面据此给出提示；成功时为 {@code "ok"}。</p>
 */
public final class ConditionValidator {

    public static final String OK = "ok";
    public static final String EMPTY = "empty";
    public static final String TOO_DEEP = "too_deep";
    public static final String TOO_MANY_NODES = "too_many_nodes";
    public static final String BLANK_TAG = "blank_tag";
    public static final String STRUCTURE = "structure";

    private ConditionValidator() {
    }

    public record Result(boolean valid, String code) {

        public static Result ok() {
            return new Result(true, OK);
        }

        public static Result fail(String code) {
            return new Result(false, code == null ? STRUCTURE : code);
        }
    }

    public static Result validate(ConditionNode root) {
        if (root == null) {
            return Result.fail(EMPTY);
        }
        Result structure = checkStructure(root);
        if (!structure.valid()) {
            return structure;
        }
        if (ConditionLimits.depth(root) > ConditionLimits.MAX_DEPTH) {
            return Result.fail(TOO_DEEP);
        }
        if (ConditionLimits.nodes(root) > ConditionLimits.MAX_NODES) {
            return Result.fail(TOO_MANY_NODES);
        }
        return Result.ok();
    }

    private static Result checkStructure(ConditionNode node) {
        if (node instanceof TagNode tag) {
            return tag.key() == null || tag.key().isBlank() ? Result.fail(BLANK_TAG) : Result.ok();
        }
        if (node instanceof NotNode not) {
            return checkStructure(not.child());
        }
        if (node instanceof AndNode and) {
            return checkChildren(and.children());
        }
        if (node instanceof OrNode or) {
            return checkChildren(or.children());
        }
        return Result.fail(EMPTY);
    }

    private static Result checkChildren(java.util.List<ConditionNode> children) {
        for (ConditionNode child : children) {
            Result result = checkStructure(child);
            if (!result.valid()) {
                return result;
            }
        }
        return Result.ok();
    }
}
