package cn.autoforged.module_shop_tags.core.model;

import java.util.Objects;

/**
 * 标签的全局身份：来源 + 原始 ID。
 *
 * <p>不同来源允许出现同名标签（例如 FTB 阶段 {@code stage=iron} 与权限节点 {@code iron}），
 * 因此身份必须由来源与原始 ID 共同决定，不能只按名字合并。</p>
 *
 * @param source 来源 ID（与 {@code TagProvider#sourceId()} 一致，如 {@code stage}、{@code permission}）
 * @param rawId  来源内的原始 ID（如阶段名、权限节点、NBT 路径）
 */
public record TagKey(String source, String rawId) implements Comparable<TagKey> {

    public TagKey {
        source = source == null ? "" : source.trim();
        rawId = rawId == null ? "" : rawId.trim();
    }

    public static TagKey of(String source, String rawId) {
        return new TagKey(source, rawId);
    }

    /** 解析 {@code source:rawId} 形式的文本；不含分隔符时返回 {@code null}。 */
    public static TagKey parse(String text) {
        if (text == null) {
            return null;
        }
        int at = text.indexOf(':');
        if (at <= 0 || at == text.length() - 1) {
            return null;
        }
        return new TagKey(text.substring(0, at), text.substring(at + 1));
    }

    public boolean isBlank() {
        return source.isEmpty() || rawId.isEmpty();
    }

    /** 稳定文本形式，用于配置与日志。 */
    public String id() {
        return source + ":" + rawId;
    }

    @Override
    public int compareTo(TagKey other) {
        int bySource = source.compareTo(other.source);
        return bySource != 0 ? bySource : rawId.compareTo(other.rawId);
    }

    @Override
    public String toString() {
        return id();
    }
}
