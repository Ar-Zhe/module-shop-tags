package cn.autoforged.module_shop_tags.client;

import cn.autoforged.module_shop_tags.ModuleShopTags;
import cn.autoforged.module_shop_tags.client.batch.BatchFallbackScreen;
import cn.autoforged.module_shop_tags.client.batch.BatchPage;
import cn.autoforged.module_shop_tags.client.panel.DimensionPage;
import cn.autoforged.module_shop_tags.client.panel.TagPanelPage;
import cn.autoforged.module_shop_tags.client.panel.TagPanelScreen;
import cn.autoforged.module_shop_tags.core.batch.ShopScopeRef;
import cn.autoforged.module_shop.api.client.AdminExtensions;
import cn.autoforged.module_shop.api.client.ShopModules;
import java.util.EnumSet;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

/**
 * 客户端入口注册：管理页「标签管理」「批量打标签」按钮 + 模块页兜底 Screen。
 *
 * <p>只在客户端 setup 阶段注册，服务端不会碰到任何客户端类。管理按钮打开的是简易界面
 * （管理上下文里没有 {@code AddonPageHost}），模块商店内的同名模块页才是 UI v2 版本。</p>
 */
@EventBusSubscriber(modid = ModuleShopTags.MODID, value = Dist.CLIENT)
public final class ClientEntrypoints {

    public static final String ENTRY_ID = "tag_manager";
    public static final String BATCH_ENTRY_ID = "batch_tagging";
    public static final String DIMENSION_ENTRY_ID = "dimension_config";

    private ClientEntrypoints() {
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(ClientEntrypoints::register);
    }

    private static void register() {
        AdminExtensions.registerAdminAction(
                ENTRY_ID,
                () -> Component.translatable("gui.module_shop_tags.tag_manager"),
                EnumSet.of(AdminExtensions.AdminMode.SHOP, AdminExtensions.AdminMode.BUYBACK, AdminExtensions.AdminMode.MALL),
                context -> Minecraft.getInstance().setScreen(new TagPanelScreen(context.parentScreen())));
        ShopModules.registerPage(
                "module_shop_tags_panel",
                () -> Component.translatable("gui.module_shop_tags.tag_manager"),
                TagPanelPage::new,
                () -> new TagPanelScreen(null));
        AdminExtensions.registerAdminAction(
                BATCH_ENTRY_ID,
                () -> Component.translatable("gui.module_shop_tags.batch.open"),
                EnumSet.of(AdminExtensions.AdminMode.SHOP, AdminExtensions.AdminMode.BUYBACK, AdminExtensions.AdminMode.MALL),
                context -> {
                    BatchPage.preferredScope(scopeOf(context.currentMode()));
                    Minecraft.getInstance().setScreen(new BatchFallbackScreen(context.parentScreen()));
                });
        ShopModules.registerPage(
                "module_shop_tags_batch",
                () -> Component.translatable("gui.module_shop_tags.batch.open"),
                BatchPage::new,
                () -> new BatchFallbackScreen(null));
        AdminExtensions.registerAdminAction(
                DIMENSION_ENTRY_ID,
                () -> Component.translatable("gui.module_shop_tags.dimension.title"),
                EnumSet.of(AdminExtensions.AdminMode.SHOP, AdminExtensions.AdminMode.BUYBACK, AdminExtensions.AdminMode.MALL),
                context -> Minecraft.getInstance().setScreen(new TagPanelScreen(context.parentScreen())));
        ShopModules.registerPage(
                "module_shop_tags_dimension",
                () -> Component.translatable("gui.module_shop_tags.dimension.title"),
                DimensionPage::new,
                () -> new TagPanelScreen(null));
        ModuleShopTags.LOGGER.info("标签管理与批量打标签客户端入口已注册");
    }

    /** 管理页当前标签页 → 批次作用域（管理页没有作用域概念，按模式近似映射）。 */
    private static ShopScopeRef scopeOf(AdminExtensions.AdminMode mode) {
        if (mode == null) {
            return ShopScopeRef.DAILY_SHOP;
        }
        return switch (mode) {
            case MALL -> ShopScopeRef.MALL;
            case BUYBACK -> ShopScopeRef.DAILY_BUYBACK;
            case SHOP -> ShopScopeRef.DAILY_SHOP;
        };
    }
}
