package cn.autoforged.module_shop_tags.core.batch;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 批改页展示用的商品行数据（纯 Java）。
 *
 * @param entryId     商品稳定 ID
 * @param displayName 显示名（物品名，已转成纯文本）
 * @param itemId      物品注册名，如 {@code minecraft:diamond}
 * @param category    分类：默认取物品注册名的命名空间（见 {@link ItemFilter}）
 * @param tags        该商品当前已有的标签
 */
public record BatchItemView(String entryId, String displayName, String itemId, String category,
                            Set<TagKey> tags, String strategy) {

    public BatchItemView {
        entryId = entryId == null ? "" : entryId.trim();
        displayName = displayName == null ? "" : displayName;
        itemId = itemId == null ? "" : itemId;
        category = category == null || category.isBlank() ? ItemFilter.namespaceOf(itemId) : category;
        Set<TagKey> copy = new LinkedHashSet<>();
        if (tags != null) {
            for (TagKey tag : tags) {
                if (tag != null && !tag.isBlank()) {
                    copy.add(tag);
                }
            }
        }
        tags = Collections.unmodifiableSet(copy);
        strategy = strategy == null || strategy.isBlank() ? "lock_if_unmet" : strategy;
    }
}
