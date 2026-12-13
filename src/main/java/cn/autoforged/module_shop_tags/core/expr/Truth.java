package cn.autoforged.module_shop_tags.core.expr;

/**
 * 三值求值结果：明确满足、明确不满足、无法确定。
 *
 * <p>来源不可用、标签定义被禁用/删除、缺少物品上下文等情况必须得到 {@link #UNKNOWN}，
 * 不能退化成 {@link #FALSE} 后被 NOT 翻成满足（需求 7.8/13，design D5）。</p>
 */
public enum Truth {

    TRUE,
    FALSE,
    UNKNOWN;

    public boolean satisfied() {
        return this == TRUE;
    }

    public Truth not() {
        return switch (this) {
            case TRUE -> FALSE;
            case FALSE -> TRUE;
            case UNKNOWN -> UNKNOWN;
        };
    }

    /** 全部为 {@link #TRUE} 才是 TRUE；出现 FALSE 即 FALSE；其余（含空串）为 UNKNOWN。 */
    public static Truth all(java.util.Collection<Truth> values) {
        if (values == null || values.isEmpty()) {
            return UNKNOWN;
        }
        boolean unknown = false;
        for (Truth value : values) {
            if (value == FALSE) {
                return FALSE;
            }
            if (value != TRUE) {
                unknown = true;
            }
        }
        return unknown ? UNKNOWN : TRUE;
    }

    /** 任一为 {@link #TRUE} 即 TRUE；全部 FALSE 才 FALSE；其余为 UNKNOWN。 */
    public static Truth any(java.util.Collection<Truth> values) {
        if (values == null || values.isEmpty()) {
            return UNKNOWN;
        }
        boolean unknown = false;
        for (Truth value : values) {
            if (value == TRUE) {
                return TRUE;
            }
            if (value != FALSE) {
                unknown = true;
            }
        }
        return unknown ? UNKNOWN : FALSE;
    }
}
