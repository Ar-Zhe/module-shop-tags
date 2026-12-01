package cn.autoforged.module_shop_tags.compat;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;

/**
 * LuckPerms 权限来源（纯反射，无硬依赖）。
 *
 * <p>LuckPerms 通常是 Bukkit 插件：NeoForge 类加载器看不到 {@code net.luckperms.api} 时
 * {@link #available()} 为 false，其它来源照常工作（设计已把这一点列为高风险项）。
 * 读取 {@code UserManager.getUser(UUID)} 的已加载用户，权限节点记 {@code permission:<节点>}，
 * 主组记 {@code permission:group.<组名>}。</p>
 */
public final class LuckPermsProvider implements TagProvider {

    /** 来源 ID。 */
    public static final String SOURCE = "permission";
    private static final String PROVIDER = "net.luckperms.api.LuckPermsProvider";
    private static final String API = "net.luckperms.api.LuckPerms";
    private static volatile Boolean present;

    private static boolean present() {
        Boolean cached = present;
        if (cached == null) {
            try {
                Class<?> provider = Class.forName(PROVIDER, false, LuckPermsProvider.class.getClassLoader());
                Object api = provider.getMethod("get").invoke(null);
                cached = api != null;
            } catch (Throwable throwable) {
                cached = Boolean.FALSE;
            }
            // 不缓存 false：插件/API 可能晚于本模组就绪，下次再探测即可。
            if (cached) {
                present = Boolean.TRUE;
            }
        }
        return cached;
    }

    @Override
    public String sourceId() {
        return SOURCE;
    }

    @Override
    public boolean available() {
        return present();
    }

    @Override
    public Collection<TagKey> enumerate(ServerPlayer player) {
        if (player == null || !present()) {
            return Set.of();
        }
        Set<TagKey> out = new LinkedHashSet<>();
        try {
            Object api = Class.forName(PROVIDER).getMethod("get").invoke(null);
            if (api == null) {
                return out;
            }
            Object userManager = Class.forName(API).getMethod("getUserManager").invoke(api);
            Object user = userManager.getClass().getMethod("getUser", UUID.class)
                    .invoke(userManager, player.getUUID());
            if (user == null) {
                return out;
            }
            Object primary = user.getClass().getMethod("getPrimaryGroup").invoke(user);
            if (primary instanceof String group && !group.isBlank()) {
                out.add(TagKey.of(SOURCE, "group." + group));
            }
            Object nodes = user.getClass().getMethod("getNodes").invoke(user);
            if (nodes instanceof Collection<?> collection) {
                for (Object node : collection) {
                    Object key = node.getClass().getMethod("getKey").invoke(node);
                    Object value = node.getClass().getMethod("getValue").invoke(node);
                    if (key instanceof String text && Boolean.TRUE.equals(value) && !text.isBlank()) {
                        out.add(TagKey.of(SOURCE, text));
                    }
                }
            }
        } catch (Throwable throwable) {
            throw new IllegalStateException("LuckPerms 权限读取失败：" + throwable, throwable);
        }
        return out;
    }
}
