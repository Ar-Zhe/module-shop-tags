package cn.autoforged.module_shop_tags.cache;

import cn.autoforged.module_shop_tags.compat.ProviderRegistry;
import cn.autoforged.module_shop_tags.core.cache.TagCacheCore;
import cn.autoforged.module_shop_tags.core.facts.EffectiveTagCalculator;
import cn.autoforged.module_shop_tags.core.facts.PlayerFacts;
import cn.autoforged.module_shop_tags.core.facts.ProfessionResolver;
import cn.autoforged.module_shop_tags.core.facts.ProfessionRuleMatcher;
import cn.autoforged.module_shop_tags.core.facts.StageResolver;
import cn.autoforged.module_shop_tags.core.inheritance.DimensionResolver;
import cn.autoforged.module_shop_tags.core.model.EffectiveTagSet;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import cn.autoforged.module_shop_tags.storage.TagStorage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;

/**
 * 玩家有效标签的 Minecraft 包装。
 *
 * <p>只在"打开商店"与"交易"这类关键时刻调用，<b>绝不逐 tick 计算</b>（需求 12.5）。
 * 权威判定传 {@code forceFresh = true}，跳过 5 秒 TTL。</p>
 */
public final class PlayerTagCache {

    private static final TagCacheCore CORE = new TagCacheCore();

    private PlayerTagCache() {
    }

    public static EffectiveTagSet effectiveTags(ServerPlayer player, boolean forceFresh) {
        if (player == null) {
            return EffectiveTagSet.empty();
        }
        UUID id = player.getUUID();
        return CORE.get(id, versionOf(player), forceFresh, () -> compute(player));
    }

    public static void invalidate(UUID playerId) {
        CORE.invalidate(playerId);
    }

    public static void invalidateAll() {
        CORE.invalidateAll();
    }

    public static int cachedPlayers() {
        return CORE.size();
    }

    public static TagCacheCore.Stats stats() {
        return CORE.stats();
    }

    public static void resetStats() {
        CORE.resetStats();
    }

    /** 数据版本：配置变化 + 玩家自身实体标签变化。 */
    private static long versionOf(ServerPlayer player) {
        long hash = TagStorage.stageOrder().version();
        hash = hash * 31L + TagStorage.professions().version();
        // 自定义标签定义是实体标签别名的开关，增删/启停必须让缓存立即失效。
        hash = hash * 31L + TagStorage.repository().revision();
        hash = hash * 31L + player.getTags().hashCode();
        return hash;
    }

    private static EffectiveTagSet compute(ServerPlayer player) {
        Map<String, Set<String>> raw = new LinkedHashMap<>();
        for (TagKey key : ProviderRegistry.enumerateAll(player)) {
            raw.computeIfAbsent(key.source(), ignored -> new LinkedHashSet<>()).add(key.rawId());
        }
        Map<String, String> scalar = new LinkedHashMap<>();
        // 管理员显式指派优先；否则按通用规则从实体 tag / NBT 路径 / 权限节点推导（设计 D6）。
        // 同优先级命中多个职业时规则层返回空，本维度按"没有当前职业"处理，不合并。
        ProfessionRuleMatcher.resolve(TagStorage.professions().profession(player.getUUID()),
                TagStorage.professions().rules(), raw)
                .ifPresent(value -> scalar.put(ProfessionResolver.DIMENSION, value));
        PlayerFacts facts = PlayerFacts.of(raw, scalar);

        List<DimensionResolver> resolvers = new ArrayList<>();
        resolvers.add(new StageResolver(TagStorage.stageOrder().order()));
        resolvers.add(new ProfessionResolver());
        resolvers.add(sourceTags -> {
            Set<TagKey> out = new LinkedHashSet<>();
            for (Map.Entry<String, Set<String>> entry : facts.rawByDimension().entrySet()) {
                String dimension = entry.getKey();
                if (StageResolver.DIMENSION.equals(dimension) || ProfessionResolver.DIMENSION.equals(dimension)) {
                    continue;
                }
                for (String value : entry.getValue()) {
                    out.add(TagKey.of(dimension, value));
                }
            }
            return out;
        });
        EffectiveTagSet computed = EffectiveTagCalculator.compute(resolvers, facts);
        long now = System.currentTimeMillis();
        Set<TagKey> filtered = new LinkedHashSet<>(computed.all());
        filtered.removeIf(key -> TagStorage.repository().tag(key)
                .map(definition -> definition.expired(now)).orElse(false));
        return filtered.size() == computed.size() ? computed : EffectiveTagSet.of(filtered);
    }
}
