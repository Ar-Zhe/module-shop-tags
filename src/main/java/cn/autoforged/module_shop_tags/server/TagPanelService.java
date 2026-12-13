package cn.autoforged.module_shop_tags.server;

import cn.autoforged.module_shop_tags.compat.TagNamespaces;
import cn.autoforged.module_shop_tags.compat.TagProvider;
import cn.autoforged.module_shop_tags.compat.ProviderRegistry;
import cn.autoforged.module_shop_tags.core.model.TagDefinition;
import cn.autoforged.module_shop_tags.core.model.TagGroup;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import cn.autoforged.module_shop_tags.storage.TagRepository;
import cn.autoforged.module_shop_tags.storage.TagStorage;
import cn.autoforged.module_shop.api.ModuleShopApi;
import cn.autoforged.module_shop.api.catalog.CatalogEntryView;
import cn.autoforged.module_shop.api.catalog.ShopScope;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * 构建下发给标签面板的快照数据。
 *
 * <p>结构：{@code groups[{id,displayName,sortOrder}]} + {@code tags[{source,rawId,displayName,groupId,sortOrder,enabled}]}
 * + {@code providers[{sourceId,available}]}；{@link #usage()} 额外给出每个标签被多少件商品引用。</p>
 */
public final class TagPanelService {

    private TagPanelService() {
    }

    public static CompoundTag snapshot() {
        TagRepository repository = TagStorage.repository();
        CompoundTag root = new CompoundTag();
        root.putString("kind", "tag_panel");
        ListTag groups = new ListTag();
        for (TagGroup group : repository.groups()) {
            CompoundTag tag = new CompoundTag();
            tag.putString("id", group.id());
            tag.putString("displayName", group.displayName());
            tag.putInt("sortOrder", group.sortOrder());
            groups.add(tag);
        }
        root.put("groups", groups);
        ListTag tags = new ListTag();
        for (TagDefinition definition : repository.tags()) {
            CompoundTag tag = new CompoundTag();
            tag.putString("source", definition.key().source());
            tag.putString("namespace", TagNamespaces.namespace(definition.key().source()));
            tag.putString("category", TagNamespaces.categoryKey(definition.key().source()));
            tag.putString("rawId", definition.key().rawId());
            tag.putString("displayName", definition.displayName());
            tag.putString("groupId", definition.groupId());
            tag.putInt("sortOrder", definition.sortOrder());
            tag.putBoolean("enabled", definition.enabled());
            tag.putInt("validityDays", definition.validityDays());
            tag.putLong("expiresAt", definition.expiresAt());
            tags.add(tag);
        }
        root.put("tags", tags);
        ListTag stageOrder = new ListTag();
        for (TagKey key : TagStorage.stageOrder().list()) {
            stageOrder.add(StringTag.valueOf(key.id()));
        }
        root.put("stageOrder", stageOrder);
        ListTag providers = new ListTag();
        List<TagProvider> all = ProviderRegistry.all();
        for (TagProvider provider : all) {
            CompoundTag tag = new CompoundTag();
            tag.putString("sourceId", provider.sourceId());
            tag.putString("namespace", TagNamespaces.namespace(provider.sourceId()));
            tag.putString("category", TagNamespaces.categoryKey(provider.sourceId()));
            boolean available;
            try {
                available = provider.available();
            } catch (Throwable throwable) {
                available = false;
            }
            tag.putBoolean("available", available);
            providers.add(tag);
        }
        root.put("providers", providers);
        root.putLong("generatedAt", System.currentTimeMillis());
        return root;
    }

    /** 单个标签被多少条绑定引用（删除前的影响面提示；不依赖目录是否仍存在）。 */
    public static int usageCount(TagKey key) {
        if (key == null) {
            return 0;
        }
        int count = 0;
        for (var binding : TagStorage.bindings().bindings().values()) {
            if (binding.tags().contains(key)) {
                count++;
            }
        }
        return count;
    }

    /**
     * 标签 → 引用它的商品数（跨三个作用域统计）。
     *
     * <p>数据源是绑定仓库本身：改绑定不会改存档，因此直接数绑定表即可，不需要触碰商品池。
     * 商品池只用来确认 entryId 仍然存在（失效条目不计入，避免高估影响面）。</p>
     */
    public static CompoundTag usage() {
        CompoundTag root = new CompoundTag();
        root.putString("kind", "tag_usage");
        Map<TagKey, Integer> counts = new LinkedHashMap<>();
        Map<String, Integer> perScope = new LinkedHashMap<>();
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            var catalog = ModuleShopApi.catalog();
            for (ShopScope scope : ShopScope.values()) {
                int present = 0;
                try {
                    for (CatalogEntryView view : catalog.entries(scope)) {
                        present++;
                        for (TagKey key : TagStorage.bindings().tagsOf(view.entryId())) {
                            counts.merge(key, 1, Integer::sum);
                        }
                    }
                } catch (Throwable throwable) {
                    // 目录读取失败只影响这一作用域的统计，不影响面板其他数据
                }
                perScope.put(scope.name().toLowerCase(java.util.Locale.ROOT), present);
            }
        }
        ListTag list = new ListTag();
        for (Map.Entry<TagKey, Integer> entry : counts.entrySet()) {
            CompoundTag one = new CompoundTag();
            one.putString("key", entry.getKey().id());
            one.putInt("entries", entry.getValue());
            list.add(one);
        }
        root.put("counts", list);
        CompoundTag scopes = new CompoundTag();
        perScope.forEach(scopes::putInt);
        root.put("scopes", scopes);
        root.putLong("generatedAt", System.currentTimeMillis());
        return root;
    }
}
