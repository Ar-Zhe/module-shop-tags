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

    /** 旧线性保存（职业映射页仍用）。 */
    public static void save(List<String> order, Map<String, String> professions) {
        save(order, Map.of(), false, professions);
    }

    /** 阶段图保存：order 是平铺节点，parents 是 child→parent，tree=true 表示按树继承。 */
    public static void save(List<String> order, Map<String, String> parents, boolean tree,
            Map<String, String> professions) {
        CompoundTag request = new CompoundTag();
        request.putString("action", "dimension_save");
        ListTag list = new ListTag();
        if (order != null) {
            for (String key : order) {
                list.add(StringTag.valueOf(key));
            }
        }
        request.put("order", list);
        request.putBoolean("tree", tree);
        CompoundTag parentTag = new CompoundTag();
        if (parents != null) {
            for (Map.Entry<String, String> entry : parents.entrySet()) {
                parentTag.putString(entry.getKey(), entry.getValue());
            }
        }
        request.put("parents", parentTag);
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

    /** 手动给在线玩家加/删一个标签；只支持实体标签可承载的来源，服务端会再校验。 */
    public static void grantTag(String name, String key) {
        playerTag("player_tag_grant", name, key);
    }

    public static void revokeTag(String name, String key) {
        playerTag("player_tag_revoke", name, key);
    }

    private static void playerTag(String action, String name, String key) {
        CompoundTag request = new CompoundTag();
        request.putString("action", action);
        request.putString("name", name == null ? "" : name.trim());
        request.putString("key", key == null ? "" : key.trim());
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

    public static void saveRule(String id, boolean enabled, int priority, String source, String selector,
            String match, String profession) {
        CompoundTag request = new CompoundTag();
        request.putString("action", "profession_rule_save");
        request.putString("id", id == null ? "" : id.trim());
        request.putBoolean("enabled", enabled);
        request.putInt("priority", priority);
        request.putString("source", source == null ? "" : source.trim());
        request.putString("selector", selector == null ? "" : selector.trim());
        request.putString("match", match == null ? "" : match.trim());
        request.putString("profession", profession == null ? "" : profession.trim());
        TagPanelClient.send(request);
    }

    public static void deleteRule(String id) {
        CompoundTag request = new CompoundTag();
        request.putString("action", "profession_rule_delete");
        request.putString("id", id == null ? "" : id.trim());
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
