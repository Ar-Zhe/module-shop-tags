package cn.autoforged.module_shop_tags.network.payload;

import net.minecraft.network.FriendlyByteBuf;

/**
 * 客户端 → 服务端：标签面板请求（gzip 后的 NBT，单包，8 MiB 上限）。
 */
public record ServerboundTagPanelPayload(byte[] data) {

    /** 与 ChunkCodec.SERVERBOUND_MAX_BYTES 一致。 */
    public static final int MAX_BYTES = 8 * 1024 * 1024;

    public static void encode(ServerboundTagPanelPayload payload, FriendlyByteBuf buffer) {
        buffer.writeByteArray(payload.data);
    }

    public static ServerboundTagPanelPayload decode(FriendlyByteBuf buffer) {
        return new ServerboundTagPanelPayload(buffer.readByteArray(MAX_BYTES));
    }
}
