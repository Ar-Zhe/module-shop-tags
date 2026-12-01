package cn.autoforged.module_shop_tags.compat;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * 标签来源 SPI：第三方模组或本模组内置来源实现它，把「某玩家 / 某物品拥有哪些标签」交出来。
 *
 * <p>约定：</p>
 * <ul>
 *     <li>实现方不允许抛异常；调用方仍会逐个 try/catch，单个来源失败不影响其它来源；</li>
 *     <li>{@link #available()} 为 false 表示依赖不存在，注册表会跳过它；</li>
 *     <li>{@link #subscribe(Consumer)} 用于把「数据变了，缓存作废」回调交给来源，无需订阅就留空实现。</li>
 * </ul>
 */
public interface TagProvider {

    /** 来源 ID，与 {@link TagKey#source()} 一致（如 {@code stage}、{@code entity_tag}）。 */
    String sourceId();

    /** 依赖是否就绪；默认可用。 */
    default boolean available() {
        return true;
    }

    /** 玩家身上该来源的全部标签；无法枚举的来源返回空表。 */
    default Collection<TagKey> enumerate(ServerPlayer player) {
        return List.of();
    }

    /** 物品维度（{@link TagSourceType#ITEM_COMPONENT}）的标签；无物品维度返回空表。 */
    default Collection<TagKey> rawTagsOf(ServerPlayer player, ItemStack stack) {
        return List.of();
    }

    /** 订阅失效回调；来源数据变化时执行回调即可让缓存失效。 */
    default void subscribe(Consumer<Runnable> invalidator) {
    }
}
