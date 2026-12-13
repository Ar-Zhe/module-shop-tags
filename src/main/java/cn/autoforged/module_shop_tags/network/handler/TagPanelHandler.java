package cn.autoforged.module_shop_tags.network.handler;

import cn.autoforged.module_shop_tags.ModuleShopTags;
import cn.autoforged.module_shop_tags.bridge.CompatBootstrap;
import cn.autoforged.module_shop_tags.core.RequestDedupe;
import cn.autoforged.module_shop_tags.core.RequestQuota;
import cn.autoforged.module_shop_tags.network.ServerGuard;
import cn.autoforged.module_shop_tags.network.Tags;
import cn.autoforged.module_shop_tags.network.chunk.ChunkCodec;
import cn.autoforged.module_shop_tags.network.payload.ServerboundTagPanelPayload;
import cn.autoforged.module_shop_tags.server.TagPanelService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 服务端处理标签面板请求。
 *
 * <p>顺序：兼容检查 → 管理员闸门 → 压缩字节上限 → 解压 → 能力配额 → 幂等/冲突判定 → 分发。
 * 任何一步失败都静默丢弃（只记 debug/warn 日志），绝不把异常抛回网络线程。</p>
 *
 * <p>幂等边界：读操作（快照/列表/查询/读取绑定）按「玩家 + 动作 + requestId」去重，
 * 同 ID 不同内容视为冲突并丢弃；写操作交给各自服务处理——批改由 {@code BatchService}
 * 维护带结果缓存与失败释放的状态机，其余写操作本身是幂等 set，重复执行不改变结果。
 * 失败后调用 {@link RequestDedupe#release} 撤销登记，客户端修复数据后重试不会被吞。</p>
 */
public final class TagPanelHandler {

    private static final RequestDedupe DEDUPE = new RequestDedupe();
    private static final RequestQuota QUOTA = new RequestQuota();

    private TagPanelHandler() {
    }

    public static void handle(ServerboundTagPanelPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        if (!CompatBootstrap.enabled() || !ServerGuard.allow(player)) {
            return;
        }
        if (payload.data().length > ChunkCodec.SERVERBOUND_MAX_BYTES) {
            // 压缩后就已经超过整体上限：连解压都不做。
            ModuleShopTags.LOGGER.debug("标签面板请求过大：{} 字节", payload.data().length);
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
        long now = System.currentTimeMillis();
        boolean writeAction = isWriteAction(action);
        if (!QUOTA.allow(player.getUUID(), writeAction ? "write" : "read", now)) {
            ModuleShopTags.LOGGER.debug("标签面板请求超出配额：player={} action={}",
                    player.getGameProfile().getName(), action);
            return;
        }
        boolean dedupe = !writeAction && !requestId.isBlank();
        if (dedupe) {
            RequestDedupe.Claim claim = DEDUPE.claim(player.getUUID(), action + ":" + requestId,
                    digest(payload.data()), now);
            if (claim == RequestDedupe.Claim.DUPLICATE) {
                return;
            }
            if (claim == RequestDedupe.Claim.CONFLICT) {
                ModuleShopTags.LOGGER.warn("标签面板请求冲突：player={} action={} requestId={}",
                        player.getGameProfile().getName(), action, requestId);
                return;
            }
        }
        try {
            dispatch(player, action, request);
        } catch (RuntimeException error) {
            if (dedupe) {
                // 读取失败不应占用 requestId，否则客户端重试会一直拿到空响应。
                DEDUPE.release(player.getUUID(), action + ":" + requestId);
            }
            throw error;
        }
    }

    private static void dispatch(ServerPlayer player, String action, CompoundTag request) {
        if (action.startsWith("batch_")) {
            BatchHandler.handle(player, request);
            return;
        }
        if ("tag_save".equals(action) || "tag_delete".equals(action)
                || "group_save".equals(action) || "group_delete".equals(action)) {
            TagCrudHandler.handle(player, request);
            return;
        }
        if (action.startsWith("binding_")) {
            BindingHandler.handle(player, request);
            return;
        }
        if (action.startsWith("dimension_") || action.startsWith("player_tag_")
                || "player_tags".equals(action) || "access_test".equals(action)) {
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

    /** 写操作用配额限流、不占用 requestId 去重窗口；读操作相反。 */
    private static boolean isWriteAction(String action) {
        return "batch_apply".equals(action) || "batch_undo".equals(action)
                || "binding_set".equals(action) || "dimension_save".equals(action)
                || "player_tag_grant".equals(action) || "player_tag_revoke".equals(action)
                || "tag_save".equals(action) || "tag_delete".equals(action)
                || "group_save".equals(action) || "group_delete".equals(action);
    }

    private static String digest(byte[] data) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (Exception error) {
            return Integer.toHexString(new String(data, StandardCharsets.UTF_8).hashCode());
        }
    }
}
