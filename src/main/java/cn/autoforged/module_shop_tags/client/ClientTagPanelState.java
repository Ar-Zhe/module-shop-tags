package cn.autoforged.module_shop_tags.client;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

/**
 * 客户端持有的标签面板快照（只读展示用）。
 *
 * <p>服务端每次下发都整体替换；客户端从不自行推断标签，避免与服务端不一致。</p>
 */
public final class ClientTagPanelState {

    public record GroupRow(String id, String displayName, int sortOrder) {}

    public record TagRow(String source, String namespace, String category, String rawId, String displayName,
                         String groupId, int sortOrder, boolean enabled) {
        public String key() {
            return this.source + ":" + this.rawId;
        }
    }

    public record ProviderRow(String sourceId, String namespace, String category, boolean available) {}

    private static volatile List<GroupRow> groups = List.of();
    private static volatile List<TagRow> tags = List.of();
    private static volatile List<ProviderRow> providers = List.of();
    private static volatile Map<String, Integer> usage = Map.of();
    private static volatile long revision;

    private ClientTagPanelState() {
    }

    public static List<GroupRow> groups() {
        return groups;
    }

    public static List<TagRow> tags() {
        return tags;
    }

    public static List<ProviderRow> providers() {
        return providers;
    }

    /** 标签 key → 引用它的商品数（{@code tag_usage} 请求的返回值，未请求时为空）。 */
    public static Map<String, Integer> usage() {
        return usage;
    }

    public static int usageOf(String key) {
        return usage.getOrDefault(key, 0);
    }

    public static synchronized void applyUsage(CompoundTag payload) {
        Map<String, Integer> next = new LinkedHashMap<>();
        ListTag list = payload.getList("counts", CompoundTag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag one = list.getCompound(i);
            String key = one.getString("key");
            if (!key.isBlank()) {
                next.put(key, one.getInt("entries"));
            }
        }
        usage = Map.copyOf(next);
        revision++;
    }

    public static long revision() {
        return revision;
    }

    public static boolean loaded() {
        return revision > 0;
    }

    public static synchronized void apply(CompoundTag snapshot) {
        List<GroupRow> newGroups = new ArrayList<>();
        ListTag groupTags = snapshot.getList("groups", CompoundTag.TAG_COMPOUND);
        for (int i = 0; i < groupTags.size(); i++) {
            CompoundTag one = groupTags.getCompound(i);
            newGroups.add(new GroupRow(one.getString("id"), one.getString("displayName"), one.getInt("sortOrder")));
        }
        List<TagRow> newTags = new ArrayList<>();
        ListTag tagList = snapshot.getList("tags", CompoundTag.TAG_COMPOUND);
        for (int i = 0; i < tagList.size(); i++) {
            CompoundTag one = tagList.getCompound(i);
            String source = one.getString("source");
            newTags.add(new TagRow(source, one.getString("namespace"), one.getString("category"),
                    one.getString("rawId"), one.getString("displayName"),
                    one.getString("groupId"), one.getInt("sortOrder"), one.getBoolean("enabled")));
        }
        List<ProviderRow> newProviders = new ArrayList<>();
        ListTag providerList = snapshot.getList("providers", CompoundTag.TAG_COMPOUND);
        for (int i = 0; i < providerList.size(); i++) {
            CompoundTag one = providerList.getCompound(i);
            String sourceId = one.getString("sourceId");
            newProviders.add(new ProviderRow(sourceId, one.getString("namespace"), one.getString("category"),
                    one.getBoolean("available")));
        }
        groups = List.copyOf(newGroups);
        tags = List.copyOf(newTags);
        providers = List.copyOf(newProviders);
        revision++;
    }
}
