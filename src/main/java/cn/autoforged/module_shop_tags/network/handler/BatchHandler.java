package cn.autoforged.module_shop_tags.network.handler;

import cn.autoforged.module_shop.api.ModuleShopApi;
import cn.autoforged.module_shop.api.catalog.CatalogEntryView;
import cn.autoforged.module_shop_tags.ModuleShopTags;
import cn.autoforged.module_shop_tags.bridge.BatchService;
import cn.autoforged.module_shop_tags.bridge.CatalogScopeIndex;
import cn.autoforged.module_shop_tags.core.batch.BatchOp;
import cn.autoforged.module_shop_tags.core.batch.BatchRequest;
import cn.autoforged.module_shop_tags.core.batch.BatchResult;
import cn.autoforged.module_shop_tags.core.batch.ItemFailure;
import cn.autoforged.module_shop_tags.core.batch.ItemFilter;
import cn.autoforged.module_shop_tags.core.batch.ShopScopeRef;
import cn.autoforged.module_shop_tags.core.model.TagDefinition;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import cn.autoforged.module_shop_tags.network.Tags;
import cn.autoforged.module_shop_tags.storage.TagStorage;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;

/**
 * 服务端处理批改请求：列表下发、提交批改、撤销。
 *
 * <p>顺序与标签面板一致：兼容检查与管理员闸门在 {@code TagPanelHandler} 里已经做过，
 * 这里只负责参数校验、调用 {@link BatchService} 与回包。批改或撤销成功后重算所有玩家的
 * 可见商品（{@code invalidateAllViews}），让展示策略立刻生效。</p>
 */
public final class BatchHandler {

    /** 单次批改的条目上限：与模板导入的上限同量级，防止一次请求撑爆主线程。 */
    public static final int MAX_ENTRIES = 5000;
    /** 单次批改涉及的标签上限。 */
    public static final int MAX_TAGS = 256;

    private BatchHandler() {
    }

    public static void handle(ServerPlayer player, CompoundTag request) {
        String action = request.getString("action");
        ShopScopeRef scope = ShopScopeRef.byKey(request.getString("scope"));
        if (scope == null) {
            sendError(player, action, "invalid_scope");
            return;
        }
        switch (action) {
            case "batch_list" -> sendList(player, scope);
            case "batch_apply" -> apply(player, scope, request);
            case "batch_undo" -> undo(player, scope);
            default -> ModuleShopTags.LOGGER.debug("未知的批改动作：{}", action);
        }
    }

    /** 回推当前范围的商品列表（批量套用与条件绑定共用，保证界面无需手动刷新）。 */
    static void sendList(ServerPlayer player, ShopScopeRef scope) {
        TagStorage.installCatalogIndex();
        CompoundTag out = new CompoundTag();
        out.putString("kind", "batch_list");
        out.putString("scope", scope.key());
        out.putInt("undoDepth", TagStorage.batchService().undoDepth(scope));
        ListTag entries = new ListTag();
        for (CatalogEntryView view : catalog(scope)) {
            CompoundTag entry = new CompoundTag();
            String itemId = BuiltInRegistries.ITEM.getKey(view.stack().getItem()).toString();
            entry.putString("entryId", view.entryId());
            entry.putString("name", view.stack().getHoverName().getString());
            entry.putString("item", itemId);
            entry.putString("category", ItemFilter.namespaceOf(itemId));
            // 该商品当前的不满足策略：批改页显示「满足显现 / 不满足锁定 / 不满足隐藏」用。
            entry.putString("strategy", TagStorage.bindings().strategyOf(view.entryId()).key());
            ListTag tags = new ListTag();
            for (TagKey key : TagStorage.bindings().tagsOf(view.entryId())) {
                tags.add(StringTag.valueOf(key.id()));
            }
            entry.put("tags", tags);
            entries.add(entry);
        }
        out.put("entries", entries);
        Tags.sendSnapshot(player, out);
    }

    private static void apply(ServerPlayer player, ShopScopeRef scope, CompoundTag request) {
        BatchOp op = BatchOp.byKey(request.getString("op"));
        if (op == null) {
            sendError(player, "batch_apply", "invalid_op");
            return;
        }
        ListTag tagList = request.getList("tags", Tag.TAG_STRING);
        if (tagList.size() > MAX_TAGS) {
            sendError(player, "batch_apply", "too_many_tags");
            return;
        }
        Set<TagKey> tags = new LinkedHashSet<>();
        for (int i = 0; i < tagList.size(); i++) {
            TagKey key = TagKey.parse(tagList.getString(i));
            if (key != null && !key.isBlank()) {
                tags.add(key);
            }
        }
        ListTag idList = request.getList("entryIds", Tag.TAG_STRING);
        if (idList.isEmpty() || idList.size() > MAX_ENTRIES) {
            sendError(player, "batch_apply", "invalid_entries");
            return;
        }
        java.util.List<String> entryIds = new java.util.ArrayList<>(idList.size());
        for (int i = 0; i < idList.size(); i++) {
            entryIds.add(idList.getString(i));
        }
        Predicate<TagKey> usable = key -> {
            long now = System.currentTimeMillis();
            return TagStorage.repository().tag(key)
                    .map(definition -> definition.usable(now)).orElse(false);
        };
        if (op != BatchOp.REMOVE && !tags.isEmpty() && tags.stream().noneMatch(usable)) {
            sendError(player, "batch_apply", ItemFailure.TAG_UNAVAILABLE);
            return;
        }
        String requestId = request.getString("requestId");
        TagStorage.installCatalogIndex();
        BatchRequest batch = new BatchRequest(requestId, scope, op, tags, entryIds);
        try {
            BatchResult result = TagStorage.batchService().apply(player.getUUID(), batch, usable);
            if (result.success() > 0) {
                ModuleShopApi.catalog().invalidateAllViews();
            }
            sendResult(player, scope, "apply", result, null);
            if (result.success() > 0) {
                // 批改后必须回推新列表；否则界面仍显示旧标签，再点一次就会得到“未变化”。
                sendList(player, scope);
            }
        } catch (BatchService.BatchConflictException conflict) {
            // 同一个 requestId 被复用于不同内容：明确报冲突，不执行、不改动数据。
            ModuleShopTags.LOGGER.warn("批改请求冲突：player={} requestId={}", player.getGameProfile().getName(), requestId);
            sendError(player, "batch_apply", "request_conflict");
        } catch (RuntimeException error) {
            ModuleShopTags.LOGGER.error("批改失败：scope={} op={}", scope, op, error);
            sendError(player, "batch_apply", "storage_error");
        }
    }

    private static void undo(ServerPlayer player, ShopScopeRef scope) {
        TagStorage.installCatalogIndex();
        try {
            BatchService.UndoOutcome outcome = TagStorage.batchService().undoLast(player.getUUID(), scope);
            if (outcome.ok()) {
                ModuleShopApi.catalog().invalidateAllViews();
            }
            CompoundTag out = new CompoundTag();
            out.putString("kind", "batch_result");
            out.putString("type", "undo");
            out.putBoolean("ok", outcome.ok());
            out.putInt("restored", outcome.restored());
            out.putString("reason", outcome.reason());
            out.putInt("undoDepth", TagStorage.batchService().undoDepth(scope));
            Tags.sendSnapshot(player, out);
            if (outcome.ok()) {
                sendList(player, scope);
            }
        } catch (RuntimeException error) {
            ModuleShopTags.LOGGER.error("撤销失败：scope={}", scope, error);
            sendError(player, "batch_undo", "storage_error");
        }
    }

    private static List<CatalogEntryView> catalog(ShopScopeRef scope) {
        return ModuleShopApi.catalog().entries(CatalogScopeIndex.toApi(scope));
    }

    private static void sendResult(ServerPlayer player, ShopScopeRef scope, String type, BatchResult result,
                                   String error) {
        CompoundTag out = new CompoundTag();
        out.putString("kind", "batch_result");
        out.putString("type", type);
        out.putString("scope", scope.key());
        out.putInt("success", result.success());
        out.putInt("unchanged", result.unchanged());
        out.putInt("failed", result.failed());
        ListTag failures = new ListTag();
        for (ItemFailure failure : result.failures()) {
            CompoundTag entry = new CompoundTag();
            entry.putString("entryId", failure.entryId());
            entry.putString("reason", failure.reasonCode());
            failures.add(entry);
        }
        out.put("failures", failures);
        out.putInt("undoDepth", TagStorage.batchService().undoDepth(scope));
        if (error != null) {
            out.putString("error", error);
        }
        Tags.sendSnapshot(player, out);
    }

    private static void sendError(ServerPlayer player, String action, String code) {
        CompoundTag out = new CompoundTag();
        out.putString("kind", "batch_result");
        out.putString("type", action.replace("batch_", ""));
        out.putString("error", code);
        out.putInt("success", 0);
        out.putInt("unchanged", 0);
        out.putInt("failed", 0);
        Tags.sendSnapshot(player, out);
    }
}
