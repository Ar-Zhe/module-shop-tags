package cn.autoforged.module_shop_tags.client;

import cn.autoforged.module_shop_tags.core.batch.BatchOp;
import cn.autoforged.module_shop_tags.core.batch.ShopScopeRef;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.Collection;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;

/**
 * 批改请求的客户端入口：只组装 NBT，发送与去重由 {@link TagPanelClient} 负责。
 */
public final class BatchClient {

    private BatchClient() {
    }

    public static void requestList(ShopScopeRef scope) {
        CompoundTag request = new CompoundTag();
        request.putString("action", "batch_list");
        request.putString("scope", scope.key());
        TagPanelClient.send(request);
    }

    public static void apply(ShopScopeRef scope, BatchOp op, Set<TagKey> tags, Collection<String> entryIds) {
        CompoundTag request = new CompoundTag();
        request.putString("action", "batch_apply");
        request.putString("scope", scope.key());
        request.putString("op", op.key());
        ListTag tagList = new ListTag();
        for (TagKey key : tags) {
            tagList.add(StringTag.valueOf(key.id()));
        }
        request.put("tags", tagList);
        ListTag idList = new ListTag();
        for (String entryId : entryIds) {
            idList.add(StringTag.valueOf(entryId));
        }
        request.put("entryIds", idList);
        TagPanelClient.send(request);
    }

    public static void undo(ShopScopeRef scope) {
        CompoundTag request = new CompoundTag();
        request.putString("action", "batch_undo");
        request.putString("scope", scope.key());
        TagPanelClient.send(request);
    }
}
