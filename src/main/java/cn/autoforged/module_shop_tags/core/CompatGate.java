package cn.autoforged.module_shop_tags.core;

import java.util.function.BooleanSupplier;

/**
 * 运行期版本守卫（纯 Java，不依赖 Minecraft）。
 *
 * <p>附属只在主模组公共 API 达到 1.6 时才启用。检查函数抛任何 {@link Throwable}
 * （例如主模组版本过旧导致 {@code NoSuchMethodError}）都按不兼容处理，绝不半启用。</p>
 */
public final class CompatGate {

    /** 兼容检查结果。 */
    public enum State {
        /** 主模组 API 满足要求，附属功能可用。 */
        ENABLED,
        /** 主模组 API 不满足要求，附属全部功能禁用。 */
        COMPAT_DISABLED;

        public boolean enabled() {
            return this == ENABLED;
        }
    }

    /**
     * 检查明细：状态 + 失败原因（成功时为空串）。
     *
     * @param state  结果状态
     * @param detail 失败原因，供日志使用
     */
    public record Result(State state, String detail) {
        public boolean enabled() {
            return state != null && state.enabled();
        }
    }

    private CompatGate() {
    }

    /** 只取状态，供注册点快速短路。 */
    public static State evaluate(BooleanSupplier versionCheck) {
        return check(versionCheck).state();
    }

    /** 带失败原因的检查。 */
    public static Result check(BooleanSupplier versionCheck) {
        if (versionCheck == null) {
            return new Result(State.COMPAT_DISABLED, "未提供版本检查函数");
        }
        try {
            return versionCheck.getAsBoolean()
                    ? new Result(State.ENABLED, "")
                    : new Result(State.COMPAT_DISABLED, "主模组公共 API 版本低于 1.6.0");
        } catch (Throwable throwable) {
            return new Result(State.COMPAT_DISABLED, throwable.getClass().getName() + ": " + throwable.getMessage());
        }
    }
}
