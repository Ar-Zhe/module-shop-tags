package cn.autoforged.module_shop_tags.network.payload;

import cn.autoforged.module_shop_tags.ModuleShopTags;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端 → 服务端：标签面板请求（gzip 后的 NBT，单包，8 MiB 上限）。
 */
public record ServerboundTagPanelPayload(byte[] data) implements CustomPacketPayload {

    /** 与 ChunkCodec.SERVERBOUND_MAX_BYTES 一致。 */
    public static final int MAX_BYTES = 8 * 1024 * 1024;

    public static final CustomPacketPayload.Type<ServerboundTagPanelPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(ModuleShopTags.MODID, "tag_panel_request"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundTagPanelPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.byteArray(MAX_BYTES), ServerboundTagPanelPayload::data,
                    ServerboundTagPanelPayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
