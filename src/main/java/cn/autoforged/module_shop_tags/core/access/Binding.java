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
 */
public record Binding(@Nullable ConditionNode condition, DisplayStrategy strategy, String lockReason) {

    public Binding {
        strategy = strategy == null ? DisplayStrategy.DEFAULT : strategy;
        lockReason = lockReason == null ? "" : lockReason.trim();
    }

    public static Binding of(@Nullable ConditionNode condition, @Nullable DisplayStrategy strategy, @Nullable String lockReason) {
        return new Binding(condition, strategy, lockReason);
    }

    /** 没有条件即没有绑定。 */
    public boolean empty() {
        return this.condition == null;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Binding binding)) {
            return false;
        }
        return Objects.equals(this.condition, binding.condition)
                && this.strategy == binding.strategy
                && this.lockReason.equals(binding.lockReason);
    }
}
