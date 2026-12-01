package cn.autoforged.module_shop_tags.bridge;

import cn.autoforged.module_shop.api.ModuleShopApi;
import cn.autoforged.module_shop.api.access.ShopAccessRegistry;
import cn.autoforged.module_shop.api.event.ShopCatalogChangedEvent;
import cn.autoforged.module_shop_tags.ModuleShopTags;
import cn.autoforged.module_shop_tags.cache.PlayerTagCache;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * 启用状态下的桥接接线：注册访问策略、监听目录变化失效缓存、玩家离线清缓存。
 *
 * <p>只在 {@link CompatBootstrap} 判定兼容后调用；禁用状态下不注册任何东西。</p>
 */
@EventBusSubscriber(modid = ModuleShopTags.MODID)
public final class BridgeBootstrap {

    private static volatile boolean installed;

    private BridgeBootstrap() {
    }

    /** 幂等：重复调用只注册一次。 */
    public static synchronized void install() {
        if (installed || !CompatBootstrap.enabled()) {
            return;
        }
        installed = true;
        ShopAccessRegistry.register(new TagAccessPolicy());
        ModuleShopApi.events().addListener((ShopCatalogChangedEvent event) -> {
            PlayerTagCache.invalidateAll();
            try {
                ModuleShopApi.catalog().invalidateAllViews();
            } catch (Throwable error) {
                ModuleShopTags.LOGGER.debug("目录变化后刷新玩家视图失败：{}", error.toString());
            }
        });
        ModuleShopTags.COMPAT_LOG.info("标签访问策略已注册到 Module-Shop 公共 API");
    }

    public static boolean installed() {
        return installed;
    }

    /** 玩家离线后丢掉其标签缓存，避免 UUID 复用读到旧数据。 */
    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        invalidate(event.getEntity());
    }

    /** 重新登录时清一次：离线期间实体标签/NBT 可能已被外部改动。 */
    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        invalidate(event.getEntity());
    }

    /** 死亡重生：阶段/NBT 可能在重生流程里被改写。 */
    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        invalidate(event.getEntity());
    }

    /** 跨维度：维度相关的标签来源需要重新计算。 */
    @SubscribeEvent
    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        invalidate(event.getEntity());
    }

    /** 末地传送门等 Clone 流程：新旧实体 UUID 相同，清掉即可。 */
    @SubscribeEvent
    public static void onPlayerClone(PlayerEvent.Clone event) {
        invalidate(event.getEntity());
        invalidate(event.getOriginal());
    }

    /** 服务器停止：内存缓存没有意义，全部丢掉，避免单机重开世界串数据。 */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        PlayerTagCache.invalidateAll();
    }

    private static void invalidate(net.minecraft.world.entity.Entity entity) {
        if (entity instanceof ServerPlayer player) {
            PlayerTagCache.invalidate(player.getUUID());
        }
    }
}
