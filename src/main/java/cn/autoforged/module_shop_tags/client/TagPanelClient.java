package cn.autoforged.module_shop_tags.client;

import cn.autoforged.module_shop_tags.ModuleShopTags;
import cn.autoforged.module_shop_tags.network.chunk.ChunkCodec;
import cn.autoforged.module_shop_tags.network.payload.ServerboundTagPanelPayload;
import java.io.ByteArrayOutputStream;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.neoforged.neoforge.network.PacketDistributor;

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
            PacketDistributor.sendToServer(new ServerboundTagPanelPayload(ChunkCodec.compress(buffer.toByteArray())));
        } catch (Exception exception) {
            ModuleShopTags.LOGGER.debug("标签面板请求发送失败：{}", exception.toString());
        }
    }
}
