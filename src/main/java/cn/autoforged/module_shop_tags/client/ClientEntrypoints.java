package cn.autoforged.module_shop_tags.client;

import cn.autoforged.module_shop_tags.ModuleShopTags;
import cn.autoforged.module_shop_tags.bridge.CompatBootstrap;
import cn.autoforged.module_shop_tags.client.panel.TagAdminPage;
import cn.autoforged.module_shop.api.client.AdminExtensions;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/**
 * 客户端入口注册：把标签功能收进商店管理页的「选择模块」下拉，作为「标签」模块内嵌显示。
 *
 * <p>不再注册左侧「扩展」条目，也不注册管理页按钮；标签管理、批量打标签、维度与阶段
 * 三块由 {@link TagAdminPage} 在同一页内用顶部标签切换。只有 UI v2（AtomLib）可用时
 * 商店才会进入这个模块，旧版绘制在 ShopScreen.init 里回退到每日商店。</p>
 */
@Mod.EventBusSubscriber(modid = ModuleShopTags.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ClientEntrypoints {

    /** 管理页「选择模块」下拉里的模块 id。 */
    public static final String ADMIN_PAGE_ID = "tags";

    private ClientEntrypoints() {
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(ClientEntrypoints::register);
    }

    private static void register() {
        // 主模组 API 低于 1.7.0 时没有 registerAdminPage：在这里直接跳过，
        // 避免 NoSuchMethodError 把客户端 deferred 队列整个打挂（旧核心仍可正常用商店）。
        if (!CompatBootstrap.enabled()) {
            ModuleShopTags.COMPAT_LOG.warn("主模组 API 不满足 1.7.0，标签管理模块不注册；请更新 Module-Shop 主模组");
            return;
        }
        AdminExtensions.registerAdminPage(
                ADMIN_PAGE_ID,
                () -> Component.translatable("gui.module_shop_tags.admin.module"),
                TagAdminPage::new);
        ModuleShopTags.LOGGER.info("标签管理内嵌页已注册为商店管理模块「标签」");
    }
}
