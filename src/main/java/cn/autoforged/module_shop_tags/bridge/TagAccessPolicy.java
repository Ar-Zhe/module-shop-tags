package cn.autoforged.module_shop_tags.bridge;

import cn.autoforged.module_shop.api.access.AccessDecision;
import cn.autoforged.module_shop.api.access.ShopAccessPolicy;
import cn.autoforged.module_shop.api.catalog.ShopScope;
import cn.autoforged.module_shop_tags.ModuleShopTags;
import cn.autoforged.module_shop_tags.cache.PlayerTagCache;
import cn.autoforged.module_shop_tags.core.access.AccessResolver;
import cn.autoforged.module_shop_tags.storage.BindingRepository.Binding;
import cn.autoforged.module_shop_tags.core.batch.ShopScopeRef;
import cn.autoforged.module_shop_tags.core.model.EffectiveTagSet;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import cn.autoforged.module_shop_tags.storage.BindingRepository;
import cn.autoforged.module_shop_tags.storage.TagStorage;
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
            if (binding == null || binding.isEmpty() || binding.condition() == null) {
                return AccessDecision.ALLOW;
            }
            EffectiveTagSet tags = PlayerTagCache.effectiveTags(player, authoritative);
            return AccessResolver.decide(binding.access(), tags);
        } catch (Throwable error) {
            LOGGER.debug("访问判定失败，按允许处理：{}", error.toString());
            return AccessDecision.ALLOW;
        }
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
