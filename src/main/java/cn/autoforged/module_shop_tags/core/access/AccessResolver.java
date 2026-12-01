package cn.autoforged.module_shop_tags.core.access;

import cn.autoforged.module_shop.api.access.AccessDecision;
import cn.autoforged.module_shop_tags.core.expr.ConditionEvaluator;
import cn.autoforged.module_shop_tags.core.model.EffectiveTagSet;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** 把"条件 + 展示策略"解析成主模组的访问判定（纯逻辑，不碰网络与存档）。 */
public final class AccessResolver {

    private AccessResolver() {
    }

    /** 无绑定或条件满足 → {@code ALLOW}；不满足时按策略返回 {@code HIDDEN}/{@code LOCKED}。 */
    public static AccessDecision decide(@Nullable Binding binding, @Nullable EffectiveTagSet tags) {
        if (binding == null || binding.condition() == null) {
            return AccessDecision.ALLOW;
        }
        EffectiveTagSet effective = tags == null ? EffectiveTagSet.empty() : tags;
        if (ConditionEvaluator.matches(binding.condition(), effective)) {
            return AccessDecision.ALLOW;
        }
        return switch (binding.strategy()) {
            case LOCK_IF_UNMET -> AccessDecision.locked(lockReason(binding.lockReason()));
            case SHOW_IF_MATCH, HIDE_IF_UNMET -> AccessDecision.hidden();
        };
    }

    /** 配置了提示就用配置文本，否则用默认文案键。 */
    public static Component lockReason(@Nullable String text) {
        if (text == null || text.isBlank()) {
            return Component.translatable("msg.module_shop_tags.lock_default");
        }
        return Component.literal(text.trim());
    }
}
