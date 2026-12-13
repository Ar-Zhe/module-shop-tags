package cn.autoforged.module_shop_tags.client;

import cn.autoforged.module_shop_tags.ModuleShopTags;
import cn.autoforged.module_shop_tags.network.chunk.ChunkCodec;
import cn.autoforged.module_shop_tags.network.payload.ClientboundTagPanelPayload;
import java.io.ByteArrayInputStream;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;

/**
 * 客户端接收分片并拼装快照。
 *
 * <p>{@code total == 1} 是常态；多片时按 sessionId 归组，任何一片越界或超限就整体丢弃。</p>
 */
public final class ClientTagPanelReceiver {

    private static final ChunkCodec.Assembler ASSEMBLER = new ChunkCodec.Assembler();

    private ClientTagPanelReceiver() {
    }

    public static void accept(ClientboundTagPanelPayload payload) {
        byte[] compressed;
        try {
            if (payload.total() <= 1) {
                compressed = payload.data();
            } else {
                compressed = ASSEMBLER.accept(payload.sessionId(), payload.index(), payload.total(), payload.data());
                if (compressed == null) {
                    return;
                }
            }
            byte[] raw = ChunkCodec.decompress(compressed, ChunkCodec.SERVERBOUND_MAX_BYTES);
            CompoundTag snapshot = NbtIo.readCompressed(new ByteArrayInputStream(raw), NbtAccounter.unlimitedHeap());
            switch (snapshot.getString("kind")) {
                case "tag_usage" -> ClientTagPanelState.applyUsage(snapshot);
                case "batch_list" -> ClientBatchState.applyList(snapshot);
                case "batch_result" -> ClientBatchState.applyResult(snapshot);
                case "dimension_config", "dimension_result", "player_tags", "access_test" -> ClientDimensionState.apply(snapshot);
                case "binding", "binding_result" -> ClientBindingState.apply(snapshot);
                case "tag_result" -> ClientTagResultState.apply(snapshot);
                default -> ClientTagPanelState.apply(snapshot);
            }
        } catch (Exception exception) {
            ASSEMBLER.reset();
            ModuleShopTags.LOGGER.debug("标签面板快照解码失败：{}", exception.toString());
        }
    }
}
