package cn.autoforged.module_shop_tags.compat;

import cn.autoforged.module_shop_tags.core.model.TagDefinition;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import cn.autoforged.module_shop_tags.storage.TagStorage;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/**
 * FTB Library 阶段来源（纯反射，无硬依赖）。
 *
 * <p>识别顺序（需求：通用方式优先）：</p>
 * <ol>
 *     <li>玩家实体标签里的 {@code ftb:<阶段>} / {@code stage:<阶段>}，零依赖；</li>
 *     <li>否则若装了 FTB Library，用 {@code StageHelper.INSTANCE.getProvider().has(player, stage)}
 *         逐名查询；候选阶段取"管理员配置的阶段顺序 + 已定义且来源为 stage 的标签"。</li>
 * </ol>
 * <p>{@link #available()} 恒为 true（通用路径总是可用），反射失败只影响兜底路径。</p>
 */
public final class FtbLibraryStageProvider implements TagProvider {

    /** 来源 ID。 */
    public static final String SOURCE = "stage";
    private static final String HELPER = "dev.ftb.mods.ftblibrary.integration.stages.StageHelper";
    private static final String PROVIDER = "dev.ftb.mods.ftblibrary.integration.stages.StageProvider";
    private static volatile Boolean present;

    private static boolean present() {
        Boolean cached = present;
        if (cached == null) {
            try {
                Class.forName(HELPER, false, FtbLibraryStageProvider.class.getClassLoader());
                Class.forName(PROVIDER, false, FtbLibraryStageProvider.class.getClassLoader());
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

    /**
     * 实体标签优先：来源始终"可用"，装了 FTB Library 才走反射兜底。
     *
     * <p>这样只用 {@code /tag <player> add ftb:iron} 的整合包也无需安装 FTB Library。</p>
     */
    @Override
    public boolean available() {
        return true;
    }

    @Override
    public Collection<TagKey> enumerate(ServerPlayer player) {
        if (player == null) {
            return Set.of();
        }
        Set<String> names = candidates();
        Set<TagKey> out = map(player.getTags(), names, stageAliases());
        if (!present()) {
            return out;
        }
        try {
            Class<?> helperClass = Class.forName(HELPER);
            Object helper = helperClass.getField("INSTANCE").get(null);
            Object provider = helperClass.getMethod("getProvider").invoke(helper);
            if (provider == null) {
                return out;
            }
            Method has = Class.forName(PROVIDER).getMethod("has", Player.class, String.class);
            for (String stage : names) {
                if (out.contains(TagKey.of(SOURCE, stage))) {
                    continue;
                }
                Object result = has.invoke(provider, player, stage);
                if (Boolean.TRUE.equals(result)) {
                    out.add(TagKey.of(SOURCE, stage));
                }
            }
        } catch (Throwable throwable) {
            throw new IllegalStateException("FTB Library 阶段查询失败：" + throwable, throwable);
        }
        return out;
    }

    /**
     * 把玩家实体标签映射成已配置的阶段标签。
     *
     * <p>显式命名空间（{@code ftb:Day1} / {@code stage:Day1}）始终识别；
     * 裸实体标签（{@code /tag <player> add Day1}）只在该阶段已出现在阶段图或已定义
     * {@code stage:Day1} 时才镜像，避免把任意原版标签误当成阶段。</p>
     *
     * @param entityTags 玩家实体标签原文
     * @param candidates 已配置/已定义的阶段原始 ID
     */
    static Set<TagKey> map(Collection<String> entityTags, Collection<String> candidates) {
        return map(entityTags, candidates, Map.of());
    }

    /**
     * 带别名表的映射：裸实体标签先查原始 ID / 显示名 / 唯一的大小写别名。
     *
     * @param aliases 别名 → 阶段标签，由 {@link #stageAliases()} 构建
     */
    static Set<TagKey> map(Collection<String> entityTags, Collection<String> candidates,
                          Map<String, TagKey> aliases) {
        Set<TagKey> out = new LinkedHashSet<>();
        for (String stage : TagNamespaces.idsForSource(entityTags, SOURCE)) {
            out.add(TagKey.of(SOURCE, stage));
        }
        if (entityTags == null || candidates == null) {
            return out;
        }
        for (String raw : entityTags) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            TagKey alias = aliases.get(raw);
            if (alias != null) {
                out.add(alias);
            }
        }
        for (String stage : candidates) {
            if (stage != null && !stage.isBlank() && entityTags.contains(stage)) {
                out.add(TagKey.of(SOURCE, stage));
            }
        }
        return out;
    }

    /**
     * 阶段裸标签的别名表：原始 ID、标签面板显示名，以及唯一的大小写不敏感别名。
     *
     * <p>显示名重复或仅大小写不同的两个阶段不会被大小写兜底误判，仍可用精确 ID 区分。</p>
     */
    static Map<String, TagKey> stageAliases() {
        Map<String, TagKey> exact = new LinkedHashMap<>();
        Map<String, TagKey> lower = new LinkedHashMap<>();
        Set<String> ambiguous = new HashSet<>();
        for (String raw : candidates()) {
            addAlias(exact, lower, ambiguous, raw, TagKey.of(SOURCE, raw));
        }
        for (TagDefinition definition : TagStorage.repository().tags()) {
            TagKey key = definition.key();
            if (!SOURCE.equals(key.source())) {
                continue;
            }
            addAlias(exact, lower, ambiguous, key.rawId(), key);
            addAlias(exact, lower, ambiguous, definition.displayName(), key);
        }
        for (String name : ambiguous) {
            lower.remove(name);
        }
        lower.forEach(exact::putIfAbsent);
        return exact;
    }

    private static void addAlias(Map<String, TagKey> exact, Map<String, TagKey> lower,
                                 Set<String> ambiguous, String name, TagKey key) {
        if (name == null || name.isBlank()) {
            return;
        }
        exact.putIfAbsent(name, key);
        String folded = name.toLowerCase(Locale.ROOT);
        TagKey previous = lower.putIfAbsent(folded, key);
        if (previous != null && !previous.equals(key)) {
            ambiguous.add(folded);
        }
    }

    /** 候选阶段：显式顺序优先，再并上已定义的 stage 标签，保持顺序去重。 */
    static Set<String> candidates() {
        Set<String> names = new LinkedHashSet<>();
        for (TagKey key : TagStorage.stageOrder().order().ordered()) {
            if (key != null && SOURCE.equals(key.source()) && !key.rawId().isBlank()) {
                names.add(key.rawId());
            }
        }
        TagStorage.repository().tags().forEach(definition -> {
            TagKey key = definition.key();
            if (SOURCE.equals(key.source()) && !key.rawId().isBlank()) {
                names.add(key.rawId());
            }
        });
        return names;
    }
}
