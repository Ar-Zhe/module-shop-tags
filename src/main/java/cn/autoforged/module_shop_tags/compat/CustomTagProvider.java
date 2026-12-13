package cn.autoforged.module_shop_tags.compat;

import cn.autoforged.module_shop_tags.core.model.TagDefinition;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import cn.autoforged.module_shop_tags.storage.TagRepository;
import cn.autoforged.module_shop_tags.storage.TagStorage;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerPlayer;

/**
 * 自定义标签来源：管理员在标签面板创建 {@code custom:<id>} 后，玩家实体标签里出现同名
 * {@code <id>}（或显式 {@code custom:<id>}）即视为拥有。
 *
 * <p>这样零依赖服务器也能用原版 {@code /tag <玩家> add <id>} 授予自定义标签，不需要额外的命令；
 * 只有 {@code tags.json} 里存在且启用的自定义定义才会被镜像，避免把其他来源的同名标签
 * 悄悄并入 custom。显式 {@code custom:} 前缀仍由 {@link TagNamespaces#expand(Collection)} 处理。</p>
 */
public final class CustomTagProvider implements TagProvider {

    /** 来源 ID。 */
    public static final String SOURCE = "custom";
    private static final String PREFIX = "custom:";

    @Override
    public String sourceId() {
        return SOURCE;
    }

    @Override
    public Collection<TagKey> enumerate(ServerPlayer player) {
        if (player == null) {
            return Set.of();
        }
        TagRepository repository = TagStorage.repository();
        return map(player.getTags(), key -> repository.tag(key)
                .map(TagDefinition::enabled)
                .orElse(false));
    }

    /**
     * 把原始实体标签映射成已定义的自定义标签。
     *
     * @param rawTags 玩家实体标签原文
     * @param defined 该 {@code custom:<id>} 是否已定义且启用
     */
    static Set<TagKey> map(Collection<String> rawTags, Predicate<TagKey> defined) {
        Set<TagKey> out = new LinkedHashSet<>();
        if (rawTags == null) {
            return out;
        }
        for (String raw : rawTags) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String id = raw.trim();
            if (id.regionMatches(true, 0, PREFIX, 0, PREFIX.length())) {
                id = id.substring(PREFIX.length()).trim();
            }
            if (id.isEmpty()) {
                continue;
            }
            TagKey key = TagKey.of(SOURCE, id);
            if (defined.test(key)) {
                out.add(key);
            }
        }
        return out;
    }
}
