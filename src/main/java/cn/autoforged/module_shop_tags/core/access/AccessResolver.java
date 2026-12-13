package cn.autoforged.module_shop_tags.core.access;

import cn.autoforged.module_shop.api.access.AccessDecision;
import cn.autoforged.module_shop_tags.core.expr.ConditionEvaluator;
import cn.autoforged.module_shop_tags.core.expr.Truth;
import cn.autoforged.module_shop_tags.core.model.EffectiveTagSet;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.function.Predicate;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** 把"条件 + 展示策略"解析成主模组的访问判定（纯逻辑，不碰网络与存档）。 */
public final class AccessResolver {

    private AccessResolver() {
    }

    /** 无绑定或条件满足 → {@code ALLOW}；不满足时按策略返回 {@code HIDDEN}/{@code LOCKED}。 */
    public static AccessDecision decide(@Nullable Binding binding, @Nullable EffectiveTagSet tags) {
        return decide(binding, tags, key -> false);
    }

    /**
     * 三值判定：只有明确满足才放行；未知与不满足一样按策略处理。
     *
     * @param unknown 标签无法确定时的判定（来源不可用、定义禁用）
     */
    public static AccessDecision decide(@Nullable Binding binding, @Nullable EffectiveTagSet tags,
            Predicate<TagKey> unknown) {
        if (binding == null) {
            return AccessDecision.ALLOW;
        }
        if (binding.invalid()) {
            return unmet(binding, "msg.module_shop_tags.lock_config_error");
        }
        if (binding.condition() == null) {
            return AccessDecision.ALLOW;
        }
        EffectiveTagSet effective = tags == null ? EffectiveTagSet.empty() : tags;
        Truth truth = ConditionEvaluator.evaluate(binding.condition(), effective, unknown);
        if (truth.satisfied()) {
            return AccessDecision.ALLOW;
        }
        return unmet(binding, "msg.module_shop_tags.lock_default");
    }

    private static AccessDecision unmet(Binding binding, String defaultKey) {
        return switch (binding.strategy()) {
            case LOCK_IF_UNMET -> AccessDecision.locked(lockReason(binding.lockReason(), defaultKey));
            case SHOW_IF_MATCH, HIDE_IF_UNMET -> AccessDecision.hidden();
        };
    }

    /** 配置了提示就用配置文本，否则用默认文案键。 */
    public static Component lockReason(@Nullable String text) {
        return lockReason(text, "msg.module_shop_tags.lock_default");
    }

    private static Component lockReason(@Nullable String text, String defaultKey) {
        if (text == null || text.isBlank()) {
            return Component.translatable(defaultKey);
        }
        return Component.literal(text.trim());
    }
}
