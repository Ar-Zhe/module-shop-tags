package cn.autoforged.module_shop_tags;

import cn.autoforged.module_shop_tags.bridge.BridgeBootstrap;
import cn.autoforged.module_shop_tags.bridge.CacheInvalidationWiring;
import cn.autoforged.module_shop_tags.compat.ProviderRegistry;
import cn.autoforged.module_shop_tags.bridge.CompatBootstrap;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Module-Shop Tags 的模组入口。
 *
 * <p>这里只做运行期兼容检查；SPI、管理入口与网络处理由各自模块用
 * {@code @EventBusSubscriber} 自注册，注册前一律先查 {@link CompatBootstrap#enabled()}。</p>
 */
@Mod(ModuleShopTags.MODID)
public class ModuleShopTags {
    public static final String MODID = "module_shop_tags";
    public static final Logger LOGGER = LoggerFactory.getLogger(MODID);
    /** 兼容性相关日志单独一个命名空间，方便管理员只筛这一路。 */
    public static final Logger COMPAT_LOG = LoggerFactory.getLogger(MODID + "/compat");

    public ModuleShopTags(IEventBus modEventBus, ModContainer modContainer) {
        CompatBootstrap.bootstrap();
        if (CompatBootstrap.enabled()) {
            ProviderRegistry.discoverAndRegister();
            BridgeBootstrap.install();
            CacheInvalidationWiring.install();
        }
    }
}
