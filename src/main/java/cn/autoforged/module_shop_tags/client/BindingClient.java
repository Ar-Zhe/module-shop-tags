package cn.autoforged.module_shop_tags.client;

import cn.autoforged.module_shop_tags.core.batch.ShopScopeRef;
import java.util.Collection;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;

/** 条件绑定请求的客户端入口。 */
public final class BindingClient {

    private BindingClient() {
    }

    public static void request(String entryId) {
        CompoundTag request = new CompoundTag();
        request.putString("action", "binding_get");
        request.putString("entryId", entryId == null ? "" : entryId);
        TagPanelClient.send(request);
    }

    public static void set(ShopScopeRef scope, Collection<String> entryIds, String condition,
            String strategy, String lockReason) {
        CompoundTag request = new CompoundTag();
        request.putString("action", "binding_set");
        request.putString("scope", scope == null ? "" : scope.key());
        request.putString("condition", condition == null ? "" : condition);
        request.putString("strategy", strategy == null ? "" : strategy);
        request.putString("lockReason", lockReason == null ? "" : lockReason);
        ListTag list = new ListTag();
        if (entryIds != null) {
            for (String entryId : entryIds) {
                list.add(StringTag.valueOf(entryId));
            }
        }
        request.put("entryIds", list);
        TagPanelClient.send(request);
    }
}
