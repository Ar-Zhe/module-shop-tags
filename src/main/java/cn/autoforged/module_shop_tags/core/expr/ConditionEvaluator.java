package cn.autoforged.module_shop_tags.core.expr;

import cn.autoforged.module_shop_tags.core.model.EffectiveTagSet;

/**
 * 条件求值：多维度并集已经体现在 {@link EffectiveTagSet} 里，这里只做集合运算。
 *
 * <p>空树、结构错误或超限一律按"不满足"处理，绝不抛异常（需求 10.2）。</p>
 */
public final class ConditionEvaluator {

    private ConditionEvaluator() {
    }

    public static boolean matches(ConditionNode root, EffectiveTagSet tags) {
        if (root == null) {
            return false;
        }
        if (!ConditionValidator.validate(root).valid()) {
            return false;
        }
        EffectiveTagSet effective = tags == null ? EffectiveTagSet.empty() : tags;
        return switch (root) {
            case TagNode tag -> effective.contains(tag.key());
            case NotNode not -> !matches(not.child(), effective);
            case AndNode and -> {
                boolean ok = true;
                for (ConditionNode child : and.children()) {
                    if (!matches(child, effective)) {
                        ok = false;
                        break;
                    }
                }
                yield ok;
            }
            case OrNode or -> {
                boolean ok = false;
                for (ConditionNode child : or.children()) {
                    if (matches(child, effective)) {
                        ok = true;
                        break;
                    }
                }
                yield ok;
            }
        };
    }
}
