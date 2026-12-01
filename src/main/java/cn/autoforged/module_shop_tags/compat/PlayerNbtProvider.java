package cn.autoforged.module_shop_tags.compat;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import cn.autoforged.module_shop_tags.storage.TagStorage;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

/**
 * 玩家持久化 NBT 来源：{@code player.getPersistentData()}。
 *
 * <p>只按 {@code tags.json} 中 {@code nbtMappings} 配置的路径取值，<b>不做全量扫描</b>、
 * 不修改数据；没有配置任何规则时不产标签。规则形态见 {@link NbtMapping}。</p>
 */
public final class PlayerNbtProvider implements TagProvider {

    /** 来源 ID。 */
    public static final String SOURCE = "player_nbt";

    @Override
    public String sourceId() {
        return SOURCE;
    }

    @Override
    public Collection<TagKey> enumerate(ServerPlayer player) {
        if (player == null) {
            return Set.of();
        }
        Set<NbtMapping> mappings = TagStorage.repository().nbtMappings();
        if (mappings.isEmpty()) {
            return Set.of();
        }
        CompoundTag data = player.getPersistentData();
        Set<TagKey> out = new LinkedHashSet<>();
        for (String tag : NbtMapping.evaluateAll(data, mappings)) {
            out.add(TagKey.of(SOURCE, tag));
        }
        return out;
    }
}
