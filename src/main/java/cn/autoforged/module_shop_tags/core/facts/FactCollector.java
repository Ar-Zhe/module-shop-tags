package cn.autoforged.module_shop_tags.core.facts;

import cn.autoforged.module_shop_tags.compat.ProviderRegistry;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 事实收集器：把各来源的原始标签汇总成一份集合，供条件求值与缓存使用。
 *
 * <p>单个来源的异常在 {@link ProviderRegistry} 内已隔离；这里只负责合并与去重，
 * 以及把物品维度的事实单独取出来。</p>
 */
public final class FactCollector {

    private static final Logger LOGGER = LoggerFactory.getLogger("module_shop_tags/facts");

    private FactCollector() {
    }

    /** 玩家事实：各来源标签合并去重。player 为 null 时返回空集。 */
    public static Set<TagKey> collect(ServerPlayer player) {
        if (player == null) {
            return Set.of();
        }
        try {
            return new LinkedHashSet<>(ProviderRegistry.enumerateAll(player));
        } catch (Throwable throwable) {
            LOGGER.warn("收集玩家标签时出错，按空集合处理：{}", throwable.toString());
            return Set.of();
        }
    }

    /** 物品维度事实；物品为空或来源异常时返回空集。 */
    public static Set<TagKey> collectItem(ServerPlayer player, ItemStack stack) {
        if (player == null || stack == null || stack.isEmpty()) {
            return Set.of();
        }
        try {
            return new LinkedHashSet<>(ProviderRegistry.enumerateItem(player, stack));
        } catch (Throwable throwable) {
            LOGGER.warn("收集物品标签时出错，按空集合处理：{}", throwable.toString());
            return Set.of();
        }
    }

    /** 合并后的玩家 + 物品事实。 */
    public static Set<TagKey> collectAll(ServerPlayer player, ItemStack stack) {
        Set<TagKey> out = new LinkedHashSet<>(collect(player));
        out.addAll(collectItem(player, stack));
        return out;
    }

    /** 判断集合里是否有任一标签。 */
    public static boolean anyMatch(Collection<TagKey> facts, Collection<TagKey> required) {
        if (facts == null || required == null) {
            return false;
        }
        for (TagKey key : required) {
            if (facts.contains(key)) {
                return true;
            }
        }
        return false;
    }
}
