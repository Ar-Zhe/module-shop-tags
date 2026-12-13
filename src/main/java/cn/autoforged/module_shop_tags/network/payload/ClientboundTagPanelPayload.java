package cn.autoforged.module_shop_tags.network.payload;

import net.minecraft.network.FriendlyByteBuf;

/**
 * 服务端 → 客户端：标签面板数据的一个分片。
 *
 * <p>先 gzip 压缩再按 512 KiB 切片；{@code total == 1} 时就是完整一包。</p>
 */
public record ClientboundTagPanelPayload(long sessionId, int index, int total, byte[] data) {

    public static void encode(ClientboundTagPanelPayload payload, FriendlyByteBuf buffer) {
        buffer.writeVarLong(payload.sessionId);
        buffer.writeVarInt(payload.index);
        buffer.writeVarInt(payload.total);
        buffer.writeByteArray(payload.data);
    }

    public static ClientboundTagPanelPayload decode(FriendlyByteBuf buffer) {
        return new ClientboundTagPanelPayload(buffer.readVarLong(), buffer.readVarInt(),
                buffer.readVarInt(), buffer.readByteArray());
    }
}
