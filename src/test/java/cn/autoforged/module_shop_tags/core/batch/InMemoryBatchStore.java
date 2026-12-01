package cn.autoforged.module_shop_tags.core.batch;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** 测试用内存存储：只认已登记的商品，模拟"存在且归属当前商店"。 */
final class InMemoryBatchStore implements BatchStore {

    private final Map<String, Set<TagKey>> data = new LinkedHashMap<>();

    void put(String entryId, Set<TagKey> tags) {
        this.data.put(entryId, new LinkedHashSet<>(tags));
    }

    Set<TagKey> raw(String entryId) {
        return this.data.get(entryId);
    }

    Map<String, Set<TagKey>> snapshot() {
        Map<String, Set<TagKey>> copy = new LinkedHashMap<>();
        this.data.forEach((key, value) -> copy.put(key, new LinkedHashSet<>(value)));
        return copy;
    }

    @Override
    public Set<TagKey> tagsOf(String entryId) {
        Set<TagKey> tags = this.data.get(entryId);
        return tags == null ? Set.of() : Set.copyOf(tags);
    }

    @Override
    public void setTags(String entryId, Set<TagKey> tags) {
        this.data.put(entryId, new LinkedHashSet<>(tags));
    }

    @Override
    public boolean exists(String entryId, ShopScopeRef scope) {
        return this.data.containsKey(entryId);
    }
}
