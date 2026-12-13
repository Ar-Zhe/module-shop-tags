package cn.autoforged.module_shop_tags.network;

import cn.autoforged.module_shop_tags.ModuleShopTags;
import cn.autoforged.module_shop_tags.network.chunk.ChunkCodec;
import cn.autoforged.module_shop_tags.network.payload.ClientboundTagPanelPayload;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.PacketDistributor;

/**
 * 下发辅助：把 NBT 快照 gzip 后分片发给玩家。
 */
public final class Tags {

    private Tags() {
    }

    public static void sendSnapshot(ServerPlayer player, CompoundTag snapshot) {
        if (player == null || snapshot == null) {
            return;
        }
        long sessionId = ThreadLocalRandom.current().nextLong();
        byte[] raw;
        try {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            NbtIo.writeCompressed(snapshot, buffer);
            raw = ChunkCodec.compress(buffer.toByteArray());
        } catch (IOException exception) {
            ModuleShopTags.LOGGER.error("标签快照编码失败", exception);
            return;
        }
        List<byte[]> chunks = ChunkCodec.split(raw);
        for (int i = 0; i < chunks.size(); i++) {
            TagsNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                    new ClientboundTagPanelPayload(sessionId, i, chunks.size(), chunks.get(i)));
        }
    }
}
