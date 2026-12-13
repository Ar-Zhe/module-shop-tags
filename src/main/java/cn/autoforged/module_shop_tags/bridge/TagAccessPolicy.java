package cn.autoforged.module_shop_tags.bridge;

import cn.autoforged.module_shop.api.access.AccessDecision;
import cn.autoforged.module_shop.api.access.ShopAccessPolicy;
import cn.autoforged.module_shop.api.catalog.ShopScope;
import cn.autoforged.module_shop_tags.ModuleShopTags;
import cn.autoforged.module_shop_tags.cache.PlayerTagCache;
import cn.autoforged.module_shop_tags.compat.ProviderRegistry;
import cn.autoforged.module_shop_tags.core.access.AccessResolver;
import cn.autoforged.module_shop_tags.storage.BindingRepository.Binding;
import cn.autoforged.module_shop_tags.core.batch.ShopScopeRef;
import cn.autoforged.module_shop_tags.core.model.EffectiveTagSet;
import cn.autoforged.module_shop_tags.core.model.TagDefinition;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import cn.autoforged.module_shop_tags.storage.BindingRepository;
import cn.autoforged.module_shop_tags.storage.TagStorage;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 主模组访问策略实现：按 {@code entryId} 读绑定，结合玩家有效标签给出判定。
 *
 * <p>每次调用都必须快（主模组对每件商品调用一次）：标签走 {@link PlayerTagCache}，
 * 只有 {@code authoritative=true}（购买/收购终审）才穿透缓存。任何异常都按 {@code ALLOW}
 * 返回，主模组侧还有一层兜底。</p>
 */
public final class TagAccessPolicy implements ShopAccessPolicy {

    private static final Logger LOGGER = LoggerFactory.getLogger("module_shop_tags/bridge");

    @Override
    public AccessDecision evaluate(ServerPlayer player, ShopScope scope, String entryId, ItemStack stack, boolean authoritative) {
        try {
            if (player == null || scope == null || entryId == null || entryId.isBlank()) {
                return AccessDecision.ALLOW;
            }
            BindingRepository repository = TagStorage.bindings();
            Binding binding = repository.binding(entryId);
            if (binding == null || binding.isEmpty()) {
                return AccessDecision.ALLOW;
            }
            EffectiveTagSet tags = PlayerTagCache.effectiveTags(player, authoritative);
            // 物品维度事实只属于「本次判定的这件商品」：按需从服务端商品 stack 采集，
            // 与玩家事实合并成一个临时上下文，绝不写回按 UUID 的玩家缓存（需求 8.5）。
            Collection<TagKey> itemFacts = itemFacts(player, stack);
            EffectiveTagSet context = itemFacts.isEmpty() ? tags : union(tags, itemFacts);
            return AccessResolver.decide(binding.access(), context, unknownTags(stack));
        } catch (Throwable error) {
            LOGGER.debug("访问判定失败，按允许处理：{}", error.toString());
            return AccessDecision.ALLOW;
        }
    }

    /**
     * 判定某个标签是否"无法确定"：定义被禁用/删除、来源依赖不可用时返回 true。
     *
     * <p>这类标签必须得到 UNKNOWN 而不是 FALSE，否则 NOT 条件会把"不知道"翻成放行。
     * 每个标签只探测一次来源可用性，避免逐节点反复反射。</p>
     */
    private static Collection<TagKey> itemFacts(ServerPlayer player, ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return java.util.List.of();
        }
        return ProviderRegistry.enumerateItem(player, stack);
    }

    private static EffectiveTagSet union(EffectiveTagSet playerTags, Collection<TagKey> itemFacts) {
        java.util.LinkedHashSet<TagKey> merged = new java.util.LinkedHashSet<>(playerTags.all());
        merged.addAll(itemFacts);
        return EffectiveTagSet.of(merged);
    }

    private static Predicate<TagKey> unknownTags(ItemStack stack) {
        boolean hasItemContext = stack != null && !stack.isEmpty();
        var repository = TagStorage.repository();
        Map<String, Boolean> availability = new HashMap<>();
        return key -> {
            if (key == null || key.isBlank()) {
                return true;
            }
            TagDefinition definition = repository.tag(key).orElse(null);
            if (definition != null && !definition.enabled()) {
                return true;
            }
            String source = key.source();
            if ("item_component".equals(source) && !hasItemContext) {
                // 没有商品物品可查时，物品事实是「无法确定」而不是「明确没有」，避免被 NOT 翻成放行。
                return true;
            }
            if ("custom".equals(source)) {
                // 自定义标签只有定义被删除时才无法确认；定义存在但玩家没有就是明确没有。
                return definition == null;
            }
            return !availability.computeIfAbsent(source, ProviderRegistry::isSourceAvailable);
        };
    }

    @Override
    public long playerViewFingerprint(ServerPlayer player, ShopScope scope) {
        try {
            if (player == null) {
                return 0L;
            }
            ShopScopeRef ref = CatalogScopeIndex.fromApi(scope);
            EffectiveTagSet tags = PlayerTagCache.effectiveTags(player, false);
            long hash = 1125899906842597L;
            for (TagKey key : tags.all()) {
                hash = 31L * hash + key.hashCode();
            }
            BindingRepository repository = TagStorage.bindings();
            hash = 31L * hash + repository.version();
            if (ref != null) {
                hash = 31L * hash + ref.ordinal();
                hash = 31L * hash + repository.version(ref);
            }
            return hash;
        } catch (Throwable error) {
            ModuleShopTags.LOGGER.debug("访问指纹计算失败：{}", error.toString());
            return 0L;
        }
    }
}
