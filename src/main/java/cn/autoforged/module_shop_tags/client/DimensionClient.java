package cn.autoforged.module_shop_tags.client;

import cn.autoforged.module_shop_tags.core.batch.ShopScopeRef;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;

/** 维度配置的客户端请求组装。 */
public final class DimensionClient {

    private DimensionClient() {
    }

    public static void requestConfig() {
        send("dimension_config");
    }

    public static void save(List<String> order, Map<String, String> professions) {
        CompoundTag request = new CompoundTag();
        request.putString("action", "dimension_save");
        ListTag list = new ListTag();
        if (order != null) {
            for (String key : order) {
                list.add(StringTag.valueOf(key));
            }
        }
        request.put("order", list);
        CompoundTag map = new CompoundTag();
        if (professions != null) {
            for (Map.Entry<String, String> entry : professions.entrySet()) {
                map.putString(entry.getKey(), entry.getValue());
            }
        }
        request.put("professions", map);
        TagPanelClient.send(request);
    }

    public static void queryPlayer(String name) {
        CompoundTag request = new CompoundTag();
        request.putString("action", "player_tags");
        request.putString("name", name == null ? "" : name.trim());
        TagPanelClient.send(request);
    }

    public static void accessTest(String name, ShopScopeRef scope, String entryId) {
        CompoundTag request = new CompoundTag();
        request.putString("action", "access_test");
        request.putString("name", name == null ? "" : name.trim());
        request.putString("scope", scope == null ? "" : scope.key());
        request.putString("entryId", entryId == null ? "" : entryId.trim());
        TagPanelClient.send(request);
    }

    private static void send(String action) {
        CompoundTag request = new CompoundTag();
        request.putString("action", action);
        TagPanelClient.send(request);
    }

    /** 生成稳定的玩家键（客户端只用于展示排序）。 */
    static String newRequestId() {
        return UUID.randomUUID().toString();
    }
}
