package cn.autoforged.module_shop_tags.network;

import cn.autoforged.module_shop_tags.ModuleShopTags;
import cn.autoforged.module_shop_tags.bridge.CompatBootstrap;
import net.minecraft.server.level.ServerPlayer;

/**
 * 服务端权限闸门：所有管理类请求在处理前都要过一遍。
 *
 * <p>先确认兼容检查通过（否则附属功能整体禁用），再把管理员校验委托给主模组
 * {@code ModuleShopApi.adminAuth().requireUnlockedAdmin(player)}——密码锁与 OP 规则只此一份。</p>
 */
public final class ServerGuard {

    private ServerGuard() {
    }

    /** 允许处理返回 true；禁用或非管理员返回 false（提示由主模组负责）。 */
    public static boolean allow(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        if (!CompatBootstrap.enabled()) {
            ModuleShopTags.COMPAT_LOG.debug("兼容检查未通过，忽略标签面板请求");
            return false;
        }
        return cn.autoforged.module_shop.api.ModuleShopApi.adminAuth().requireUnlockedAdmin(player);
    }
}
