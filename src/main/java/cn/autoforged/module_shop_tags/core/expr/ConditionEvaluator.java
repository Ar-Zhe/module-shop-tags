package cn.autoforged.module_shop_tags.core.expr;

import cn.autoforged.module_shop_tags.core.model.EffectiveTagSet;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * 条件求值：多维度并集已经体现在 {@link EffectiveTagSet} 里，这里只做集合运算。
 *
 * <p>求值返回 {@link Truth}：只有 {@link Truth#TRUE} 才算满足。来源不可用、定义禁用/删除
 * 等"说不清"的情况必须返回 {@link Truth#UNKNOWN}，由上层按不满足处理；这样 NOT 不会把
 * 未知翻成授权（design D5）。结构错误或超限一律 {@link Truth#UNKNOWN}，绝不抛异常（需求 10.2）。</p>
 */
public final class ConditionEvaluator {

    private ConditionEvaluator() {
    }

    /** 只有明确满足才返回 true；未知/非法/超限都按不满足。 */
    public static boolean matches(ConditionNode root, EffectiveTagSet tags) {
        return evaluate(root, tags, key -> false).satisfied();
    }

    /** 兼容旧调用：不区分未知，缺失标签一律视为明确没有。 */
    public static Truth evaluate(ConditionNode root, EffectiveTagSet tags) {
        return evaluate(root, tags, key -> false);
    }

    /**
     * 三值求值。
     *
     * @param unknown 某标签无法确定时的判定（来源不可用、定义禁用等）；{@code null} 视为没有未知
     */
    public static Truth evaluate(ConditionNode root, EffectiveTagSet tags, Predicate<TagKey> unknown) {
        if (root == null) {
            return Truth.UNKNOWN;
        }
        ConditionValidator.Result validation = ConditionValidator.validate(root);
        if (!validation.valid()) {
            return Truth.UNKNOWN;
        }
        EffectiveTagSet effective = tags == null ? EffectiveTagSet.empty() : tags;
        Predicate<TagKey> isUnknown = unknown == null ? key -> false : unknown;
        return switch (root) {
            case TagNode tag -> {
                if (effective.contains(tag.key())) {
                    yield Truth.TRUE;
                }
                yield isUnknown.test(tag.key()) ? Truth.UNKNOWN : Truth.FALSE;
            }
            case NotNode not -> evaluate(not.child(), effective, isUnknown).not();
            case AndNode and -> {
                List<Truth> values = new ArrayList<>(and.children().size());
                for (ConditionNode child : and.children()) {
                    values.add(evaluate(child, effective, isUnknown));
                }
                yield Truth.all(values);
            }
            case OrNode or -> {
                List<Truth> values = new ArrayList<>(or.children().size());
                for (ConditionNode child : or.children()) {
                    values.add(evaluate(child, effective, isUnknown));
                }
                yield Truth.any(values);
            }
        };
    }
}
