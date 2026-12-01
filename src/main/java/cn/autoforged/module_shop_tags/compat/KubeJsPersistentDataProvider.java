package cn.autoforged.module_shop_tags.compat;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

/**
 * KubeJS 持久化数据来源（纯反射）：{@code WithPersistentData#kjs$getPersistentData()}。
 *
 * <p>与 {@link PlayerNbtProvider} 的来源 ID 不同，便于管理员区分"原版 PersistentData"与
 * "KubeJS 自己的持久数据"；展开规则沿用 {@link NbtFlattener}。</p>
 */
public final class KubeJsPersistentDataProvider implements TagProvider {

    /** 来源 ID。 */
    public static final String SOURCE = "kubejs_nbt";
    private static final String WITH_PERSISTENT_DATA = "dev.latvian.mods.kubejs.core.WithPersistentData";
    private static volatile Boolean present;

    private static boolean present() {
        Boolean cached = present;
        if (cached == null) {
            try {
                Class.forName(WITH_PERSISTENT_DATA, false, KubeJsPersistentDataProvider.class.getClassLoader());
                cached = Boolean.TRUE;
            } catch (Throwable throwable) {
                cached = Boolean.FALSE;
            }
            present = cached;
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
            Class<?> type = Class.forName(WITH_PERSISTENT_DATA);
            if (!type.isInstance(player)) {
                return out;
            }
            Object data = type.getMethod("kjs$getPersistentData").invoke(player);
            if (!(data instanceof CompoundTag tag)) {
                return out;
            }
            Set<String> raw = new LinkedHashSet<>();
            NbtFlattener.flatten(tag, "", raw);
            for (String id : raw) {
                out.add(TagKey.of(SOURCE, id));
            }
        } catch (Throwable throwable) {
            throw new IllegalStateException("KubeJS 持久数据读取失败：" + throwable, throwable);
        }
        return out;
    }
}
