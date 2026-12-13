package cn.autoforged.module_shop_tags.core.access;

import cn.autoforged.module_shop_tags.core.expr.ConditionNode;
import java.util.Objects;
import org.jetbrains.annotations.Nullable;

/**
 * 单件商品的条件绑定：条件树 + 不满足时的展示策略 + 可选锁定提示。
 *
 * @param condition 条件树；{@code null} 表示没有条件（恒满足）
 * @param strategy 不满足时的展示策略，{@code null} 回退 {@link DisplayStrategy#DEFAULT}
 * @param lockReason 锁定提示文本，空串表示用默认文案
 * @param invalid 条件无法解析/校验失败：按"不满足 + 配置错误提示"处理，绝不能当作无绑定放行
 */
public record Binding(@Nullable ConditionNode condition, DisplayStrategy strategy, String lockReason, boolean invalid) {

    public Binding {
        strategy = strategy == null ? DisplayStrategy.DEFAULT : strategy;
        lockReason = lockReason == null ? "" : lockReason.trim();
    }

    /** 正常绑定（条件可空）。 */
    public Binding(@Nullable ConditionNode condition, @Nullable DisplayStrategy strategy, @Nullable String lockReason) {
        this(condition, strategy, lockReason, false);
    }

    public static Binding of(@Nullable ConditionNode condition, @Nullable DisplayStrategy strategy, @Nullable String lockReason) {
        return new Binding(condition, strategy, lockReason, false);
    }

    /** 配置损坏的绑定：保留原始文本由存储层回写，但判定时按不满足处理。 */
    public static Binding invalid(@Nullable DisplayStrategy strategy, @Nullable String lockReason) {
        return new Binding(null, strategy, lockReason, true);
    }

    /** 没有条件即没有绑定；损坏的绑定不能算空。 */
    public boolean empty() {
        return !this.invalid && this.condition == null;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Binding binding)) {
            return false;
        }
        return this.invalid == binding.invalid
                && Objects.equals(this.condition, binding.condition)
                && this.strategy == binding.strategy
                && this.lockReason.equals(binding.lockReason);
    }
}
