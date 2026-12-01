package cn.autoforged.module_shop_tags.compat;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.Collection;
import java.util.Set;
import net.minecraft.server.level.ServerPlayer;

/**
 * 原版实体 tag 来源：{@link ServerPlayer#getTags()}。
 *
 * <p>这是本模组的通用兼容入口：任何模组或 {@code /tag} 命令只要把标记写到玩家实体标签上，
 * 就会被自动识别。原始标签保留为 {@code entity_tag:<原文>}，同时按
 * {@link TagNamespaces#expand(Collection)} 解析 {@code ftb:}、{@code kubejs:} 等前缀，
 * 让阶段类模组无需专用适配器也能工作。</p>
 *
 * <p>实体 tag 是非持久 scoreboard tag（重启后清空），只作为运行期事实，不写进静态配置。</p>
 */
public final class EntityTagProvider implements TagProvider {

    /** 来源 ID。 */
    public static final String SOURCE = "entity_tag";

    @Override
    public String sourceId() {
        return SOURCE;
    }

    @Override
    public Collection<TagKey> enumerate(ServerPlayer player) {
        if (player == null) {
            return Set.of();
        }
        return TagNamespaces.expand(player.getTags());
    }
}
