package cn.autoforged.module_shop_tags.network.handler;

import cn.autoforged.module_shop_tags.ModuleShopTags;
import cn.autoforged.module_shop_tags.bridge.CompatBootstrap;
import cn.autoforged.module_shop_tags.core.RequestDedupe;
import cn.autoforged.module_shop_tags.network.ServerGuard;
import cn.autoforged.module_shop_tags.network.Tags;
import cn.autoforged.module_shop_tags.network.chunk.ChunkCodec;
import cn.autoforged.module_shop_tags.network.payload.ServerboundTagPanelPayload;
import cn.autoforged.module_shop_tags.server.TagPanelService;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 服务端处理标签面板请求。
 *
 * <p>顺序：兼容检查 → 管理员闸门 → 解压 → 去重 → 构建快照 → 分片下发。
 * 任何一步失败都静默丢弃（只记 debug 日志），绝不把异常抛回网络线程。</p>
 */
public final class TagPanelHandler {

    private static final RequestDedupe DEDUPE = new RequestDedupe();

    private TagPanelHandler() {
    }

    public static void handle(ServerboundTagPanelPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        if (!CompatBootstrap.enabled() || !ServerGuard.allow(player)) {
            return;
        }
        CompoundTag request;
        try {
            byte[] raw = ChunkCodec.decompressServerbound(payload.data());
            request = NbtIo.readCompressed(new java.io.ByteArrayInputStream(raw), NbtAccounter.unlimitedHeap());
        } catch (Exception exception) {
            ModuleShopTags.LOGGER.debug("标签面板请求解码失败：{}", exception.toString());
            return;
        }
        String action = request.getString("action");
        String requestId = request.getString("requestId");
        if (DEDUPE.duplicate(player.getUUID(), action + ":" + requestId, System.currentTimeMillis())) {
            return;
        }
        if (action.startsWith("batch_")) {
            BatchHandler.handle(player, request);
            return;
        }
        if (action.startsWith("binding_")) {
            BindingHandler.handle(player, request);
            return;
        }
        if (action.startsWith("dimension_") || "player_tags".equals(action) || "access_test".equals(action)) {
            DimensionConfigHandler.handle(player, request);
            return;
        }
        switch (action) {
            case "snapshot" -> Tags.sendSnapshot(player, TagPanelService.snapshot());
            case "tag_usage" -> Tags.sendSnapshot(player, TagPanelService.usage());
            case "reload" -> {
                cn.autoforged.module_shop_tags.storage.TagStorage.reload();
                Tags.sendSnapshot(player, TagPanelService.snapshot());
            }
            default -> ModuleShopTags.LOGGER.debug("未知的标签面板动作：{}", action);
        }
    }
}
