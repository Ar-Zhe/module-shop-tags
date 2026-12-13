package cn.autoforged.module_shop_tags.client;

import cn.autoforged.module_shop_tags.ModuleShopTags;
import cn.autoforged.module_shop_tags.network.chunk.ChunkCodec;
import cn.autoforged.module_shop_tags.network.payload.ServerboundTagPanelPayload;
import java.io.ByteArrayOutputStream;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import cn.autoforged.module_shop_tags.network.TagsNetwork;

/**
 * 客户端发请求：{@code action} + {@code requestId}（去重用），gzip 后单包发送。
 */
public final class TagPanelClient {

    private TagPanelClient() {
    }

    public static void requestSnapshot() {
        send("snapshot");
    }

    public static void requestReload() {
        send("reload");
    }

    public static void requestUsage() {
        send("tag_usage");
    }

    /** 兼容旧界面：未指定阶段开关时默认把阶段标签加入阶段顺序。 */
    public static void saveTag(String source, String rawId, String displayName, String groupId, int sortOrder,
            boolean enabled) {
        saveTag(source, rawId, displayName, groupId, sortOrder, enabled, true);
    }

    public static void saveTag(String source, String rawId, String displayName, String groupId, int sortOrder,
            boolean enabled, boolean addToStageOrder) {
        saveTag(source, rawId, displayName, groupId, sortOrder, enabled, addToStageOrder, 0);
    }

    public static void saveTag(String source, String rawId, String displayName, String groupId, int sortOrder,
            boolean enabled, boolean addToStageOrder, int validityDays) {
        CompoundTag request = new CompoundTag();
        request.putString("action", "tag_save");
        request.putString("source", source == null ? "" : source);
        request.putString("rawId", rawId == null ? "" : rawId);
        request.putString("displayName", displayName == null ? "" : displayName);
        request.putString("groupId", groupId == null ? "" : groupId);
        request.putInt("sortOrder", sortOrder);
        request.putBoolean("enabled", enabled);
        request.putBoolean("addToStageOrder", addToStageOrder);
        request.putInt("validityDays", Math.max(0, validityDays));
        ClientTagResultState.markPending();
        send(request);
    }

    public static void deleteTag(String key) {
        CompoundTag request = new CompoundTag();
        request.putString("action", "tag_delete");
        request.putString("key", key == null ? "" : key);
        ClientTagResultState.markPending();
        send(request);
    }

    public static void saveGroup(String id, String displayName, int sortOrder) {
        CompoundTag request = new CompoundTag();
        request.putString("action", "group_save");
        request.putString("id", id == null ? "" : id);
        request.putString("displayName", displayName == null ? "" : displayName);
        request.putInt("sortOrder", sortOrder);
        ClientTagResultState.markPending();
        send(request);
    }

    public static void deleteGroup(String id) {
        CompoundTag request = new CompoundTag();
        request.putString("action", "group_delete");
        request.putString("id", id == null ? "" : id);
        ClientTagResultState.markPending();
        send(request);
    }

    public static void send(String action) {
        CompoundTag request = new CompoundTag();
        request.putString("action", action);
        send(request);
    }

    /** 发送任意已组装好的请求；缺少 requestId 时补一个。 */
    public static void send(CompoundTag request) {
        if (!request.contains("requestId")) {
            request.putString("requestId", UUID.randomUUID().toString());
        }
        try {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            NbtIo.writeCompressed(request, buffer);
            TagsNetwork.CHANNEL.sendToServer(new ServerboundTagPanelPayload(ChunkCodec.compress(buffer.toByteArray())));
        } catch (Exception exception) {
            ModuleShopTags.LOGGER.debug("标签面板请求发送失败：{}", exception.toString());
            ClientTagResultState.fail("network_error");
        }
    }
}
