package cn.autoforged.module_shop_tags.bridge;

import cn.autoforged.module_shop.api.ModuleShopApi;
import cn.autoforged.module_shop_tags.cache.PlayerTagCache;
import cn.autoforged.module_shop_tags.compat.ProviderRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 来源变化 → 缓存失效接线（需求 7.10）。
 *
 * <p>来源拿到的回调形如"清理各自缓存"；执行它之后本模组还会清空玩家有效标签缓存
 * 并让商店视图重算，保证授权后不需要重连或重启服务器。回调可能来自任意线程，
 * 因此这里只做幂等清理，且任何回调抛异常都不影响其余来源。</p>
 */
public final class CacheInvalidationWiring {

    private static final Logger LOGGER = LoggerFactory.getLogger("module_shop_tags/compat");
    private static volatile boolean installed;

    private CacheInvalidationWiring() {
    }

    /** 幂等安装；依赖缺失时逐个来源已被 {@link ProviderRegistry} 隔离。 */
    public static void install() {
        if (installed) {
            return;
        }
        installed = true;
        ProviderRegistry.subscribeAll(CacheInvalidationWiring::fire);
    }

    /** 执行某个来源的清理回调，并让本模组缓存与商店视图一起失效。 */
    public static void fire(Runnable sourceInvalidator) {
        if (sourceInvalidator != null) {
            try {
                sourceInvalidator.run();
            } catch (Throwable throwable) {
                LOGGER.warn("标签来源失效回调失败（已忽略）：{}", throwable.toString());
            }
        }
        invalidateAll();
    }

    /** 本模组侧缓存与视图失效。 */
    public static void invalidateAll() {
        PlayerTagCache.invalidateAll();
        try {
            ModuleShopApi.catalog().invalidateAllViews();
        } catch (Throwable throwable) {
            LOGGER.debug("商店视图失效失败（可能尚无服务器）：{}", throwable.toString());
        }
    }

    /** 测试用：允许重复安装。 */
    static void clearForTests() {
        installed = false;
    }
}
