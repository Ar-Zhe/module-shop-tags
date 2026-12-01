package cn.autoforged.module_shop_tags.bridge;

import cn.autoforged.module_shop.api.ApiVersion;
import cn.autoforged.module_shop_tags.ModuleShopTags;
import cn.autoforged.module_shop_tags.core.CompatGate;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * 运行期兼容引导：模组构造时执行一次版本检查，据此决定后续所有注册是否生效。
 *
 * <p>不兼容时附属不注册任何 SPI、管理入口或网络处理，主模组行为完全不变；
 * 同时记一条兼容日志，并在 OP 登录时提示一次。</p>
 */
@EventBusSubscriber(modid = ModuleShopTags.MODID)
public final class CompatBootstrap {

    /** 引导完成前一律视为禁用，避免任何注册抢跑。 */
    private static volatile CompatGate.State state = CompatGate.State.COMPAT_DISABLED;
    private static volatile String detail = "尚未执行兼容检查";
    private static final Set<UUID> NOTIFIED = ConcurrentHashMap.newKeySet();

    private CompatBootstrap() {
    }

    /** 模组构造时调用一次。 */
    public static void bootstrap() {
        CompatGate.Result result = CompatGate.check(() -> ApiVersion.atLeast(1, 6));
        state = result.state();
        detail = result.detail();
        if (result.enabled()) {
            ModuleShopTags.COMPAT_LOG.info("Module-Shop 公共 API {} 已就绪，标签功能启用", ApiVersion.API_VERSION);
        } else {
            ModuleShopTags.COMPAT_LOG.warn("Module-Shop 公共 API 不满足要求，模块商店标签功能已禁用：{}", detail);
        }
    }

    public static boolean enabled() {
        return state.enabled();
    }

    public static CompatGate.State state() {
        return state;
    }

    /** 禁用原因，供命令与界面展示。 */
    public static String detail() {
        return detail;
    }

    /** 禁用时给 OP 一次提示（每个玩家每次启动只提示一次）。 */
    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (enabled() || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (!player.hasPermissions(2) || !NOTIFIED.add(player.getUUID())) {
            return;
        }
        player.sendSystemMessage(Component.translatable("msg.module_shop_tags.compat_disabled", detail));
    }
}
