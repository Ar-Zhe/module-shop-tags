package cn.autoforged.module_shop_tags.core.batch;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 单个商品在批改前的标签快照（撤销用）。
 *
 * @param entryId 商品 ID
 * @param before  批改前的标签集合
 */
public record EntryTagSnapshot(String entryId, Set<TagKey> before) {

    public EntryTagSnapshot {
        entryId = entryId == null ? "" : entryId;
        Set<TagKey> copy = new LinkedHashSet<>();
        if (before != null) {
            for (TagKey tag : before) {
                if (tag != null && !tag.isBlank()) {
                    copy.add(tag);
                }
            }
        }
        before = Collections.unmodifiableSet(copy);
    }
}
