package cn.autoforged.module_shop_tags.network.payload;

import cn.autoforged.module_shop_tags.ModuleShopTags;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 服务端 → 客户端：标签面板数据的一个分片。
 *
 * <p>先 gzip 压缩再按 512 KiB 切片；{@code total == 1} 时就是完整一包。</p>
 */
public record ClientboundTagPanelPayload(long sessionId, int index, int total, byte[] data)
        implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<ClientboundTagPanelPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(ModuleShopTags.MODID, "tag_panel_sync"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundTagPanelPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_LONG, ClientboundTagPanelPayload::sessionId,
                    ByteBufCodecs.VAR_INT, ClientboundTagPanelPayload::index,
                    ByteBufCodecs.VAR_INT, ClientboundTagPanelPayload::total,
                    ByteBufCodecs.BYTE_ARRAY, ClientboundTagPanelPayload::data,
                    ClientboundTagPanelPayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
