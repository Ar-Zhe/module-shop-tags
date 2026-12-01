package cn.autoforged.module_shop_tags.compat;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 来源命名空间（需求：统一命名空间 + 通用实体标签识别）。
 *
 * <p>实体标签（{@code /tag} 或任何模组通过 {@code Entity#addTag}）是通用入口：
 * 原始标签 {@code vip} 记成 {@code entity_tag:vip}，前缀标签 {@code ftb:stage_1} 额外记成
 * {@code stage:stage_1}，这样阶段/职业/权限类模组只要把标记写进实体标签，就能被自动识别，
 * 无需逐个模组写适配器。</p>
 *
 * <p>命名空间只用于展示与实体标签前缀解析，<b>不改变已有配置的 source 值</b>：
 * {@code tags.json}、{@code bindings.json} 里仍是 {@code entity_tag}、{@code stage} 等原有来源，
 * 因此旧条件表达式继续有效。</p>
 */
public final class TagNamespaces {

    /** 来源 ID → 对外命名空间。 */
    private static final Map<String, String> SOURCE_TO_NAMESPACE = new LinkedHashMap<>();
    /** 实体标签前缀 → 来源 ID（只覆盖能由实体标签表达来源的场景）。 */
    private static final Map<String, String> PREFIX_TO_SOURCE = new LinkedHashMap<>();

    static {
        SOURCE_TO_NAMESPACE.put(EntityTagProvider.SOURCE, "minecraft");
        SOURCE_TO_NAMESPACE.put(PlayerNbtProvider.SOURCE, "nbt");
        SOURCE_TO_NAMESPACE.put(FtbLibraryStageProvider.SOURCE, "ftb");
        SOURCE_TO_NAMESPACE.put(KubeJsStageProvider.SOURCE, "kubejs");
        SOURCE_TO_NAMESPACE.put(KubeJsPersistentDataProvider.SOURCE, "kubejs_nbt");
        SOURCE_TO_NAMESPACE.put(ItemComponentProvider.SOURCE, "item");
        SOURCE_TO_NAMESPACE.put(LuckPermsProvider.SOURCE, "luckperms");
        SOURCE_TO_NAMESPACE.put(FtbQuestsProvider.SOURCE, "quest");
        SOURCE_TO_NAMESPACE.put("custom", "custom");

        PREFIX_TO_SOURCE.put("minecraft", EntityTagProvider.SOURCE);
        PREFIX_TO_SOURCE.put("entity", EntityTagProvider.SOURCE);
        PREFIX_TO_SOURCE.put("tag", EntityTagProvider.SOURCE);
        PREFIX_TO_SOURCE.put("ftb", FtbLibraryStageProvider.SOURCE);
        PREFIX_TO_SOURCE.put("stage", FtbLibraryStageProvider.SOURCE);
        PREFIX_TO_SOURCE.put("kubejs", KubeJsStageProvider.SOURCE);
        PREFIX_TO_SOURCE.put("kubejs_stage", KubeJsStageProvider.SOURCE);
        PREFIX_TO_SOURCE.put("nbt", PlayerNbtProvider.SOURCE);
        PREFIX_TO_SOURCE.put("custom", "custom");
    }

    private TagNamespaces() {
    }

    /** 来源对应的展示命名空间；未知来源原样返回，避免界面出现空列。 */
    public static String namespace(String source) {
        if (source == null || source.isBlank()) {
            return "";
        }
        return SOURCE_TO_NAMESPACE.getOrDefault(source, source);
    }

    /** 命名空间对应的来源 ID；未登记返回 {@code null}。 */
    public static String sourceOf(String namespace) {
        if (namespace == null || namespace.isBlank()) {
            return null;
        }
        for (Map.Entry<String, String> entry : SOURCE_TO_NAMESPACE.entrySet()) {
            if (entry.getValue().equalsIgnoreCase(namespace)) {
                return entry.getKey();
            }
        }
        return null;
    }

    /**
     * 来源的展示类别（管理界面用）：vanilla / stage / nbt / item / thirdparty / custom。
     *
     * <p>只影响界面分组与提示，不参与条件求值。</p>
     */
    public static String categoryKey(String source) {
        if (source == null || source.isBlank()) {
            return "custom";
        }
        return switch (source) {
            case EntityTagProvider.SOURCE -> "vanilla";
            case FtbLibraryStageProvider.SOURCE, KubeJsStageProvider.SOURCE -> "stage";
            case PlayerNbtProvider.SOURCE, KubeJsPersistentDataProvider.SOURCE -> "nbt";
            case ItemComponentProvider.SOURCE -> "item";
            case LuckPermsProvider.SOURCE, FtbQuestsProvider.SOURCE -> "thirdparty";
            default -> "custom";
        };
    }

    /** 该来源是否属于"原版通用"（实体标签）能力。 */
    public static boolean isVanilla(String source) {
        return EntityTagProvider.SOURCE.equals(source);
    }

    /**
     * 把玩家原始实体标签展开成标签集合。
     *
     * <p>始终保留原始 {@code entity_tag:<原文>}（旧条件不需要改），前缀能识别的再额外产出一条
     * 对应来源的标签；同一个 {@link TagKey} 只在结果里出现一次。</p>
     */
    public static Set<TagKey> expand(Collection<String> entityTags) {
        Set<TagKey> out = new LinkedHashSet<>();
        if (entityTags == null) {
            return out;
        }
        for (String raw : entityTags) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String tag = raw.trim();
            out.add(TagKey.of(EntityTagProvider.SOURCE, tag));
            int at = tag.indexOf(':');
            if (at <= 0 || at == tag.length() - 1) {
                continue;
            }
            String prefix = tag.substring(0, at).toLowerCase(java.util.Locale.ROOT);
            String rest = tag.substring(at + 1);
            String source = PREFIX_TO_SOURCE.get(prefix);
            if (source != null && !rest.isBlank()) {
                out.add(TagKey.of(source, rest));
            }
        }
        return out;
    }

    /**
     * 从实体标签里筛出某个来源的标签（供阶段适配器优先走通用路径）。
     *
     * <p>匹配两种写法：{@code <namespace>:<id>} 与直接的前缀别名，例如 {@code ftb:iron}、
     * {@code stage:iron} 都算 {@code stage:iron}。</p>
     */
    public static Set<String> idsForSource(Collection<String> entityTags, String source) {
        Set<String> out = new LinkedHashSet<>();
        if (entityTags == null || source == null) {
            return out;
        }
        for (TagKey key : expand(entityTags)) {
            if (source.equals(key.source()) && !EntityTagProvider.SOURCE.equals(key.source())) {
                out.add(key.rawId());
            }
        }
        return out;
    }
}
