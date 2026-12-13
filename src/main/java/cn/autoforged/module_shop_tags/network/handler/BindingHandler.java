package cn.autoforged.module_shop_tags.network.handler;

import cn.autoforged.module_shop.api.ModuleShopApi;
import cn.autoforged.module_shop_tags.ModuleShopTags;
import cn.autoforged.module_shop_tags.core.access.DisplayStrategy;
import cn.autoforged.module_shop_tags.core.batch.ShopScopeRef;
import cn.autoforged.module_shop_tags.core.expr.ConditionNode;
import cn.autoforged.module_shop_tags.network.Tags;
import cn.autoforged.module_shop_tags.storage.BindingRepository;
import cn.autoforged.module_shop_tags.storage.TagStorage;
import cn.autoforged.module_shop_tags.storage.codec.ConditionCodec;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;

/**
 * 条件与展示策略写入通道（需求 10.1–10.6）。
 *
 * <p>只接受服务端校验过的请求：作用域必须存在、商品必须归属该作用域、条件必须过
 * {@link ConditionCodec#readValidated(String)}（深度/节点数/空标签都会被拒绝）。
 * 保存成功后才失效玩家视图，失败不改内存。</p>
 */
public final class BindingHandler {

    public static final int MAX_ENTRIES = 5000;
    public static final int MAX_REASON = 120;

    private static final String MISSING = "missing_in_scope";
    private static final String STORAGE = "storage_error";

    private BindingHandler() {
    }

    public static void handle(ServerPlayer player, CompoundTag request) {
        switch (request.getString("action")) {
            case "binding_get" -> get(player, request);
            case "binding_set" -> set(player, request);
            default -> ModuleShopTags.LOGGER.debug("未知的绑定动作：{}", request.getString("action"));
        }
    }

    private static void get(ServerPlayer player, CompoundTag request) {
        String entryId = request.getString("entryId").trim();
        BindingRepository.Binding binding = TagStorage.bindings().binding(entryId);
        CompoundTag out = new CompoundTag();
        out.putString("kind", "binding");
        out.putString("entryId", entryId);
        if (binding == null || binding.condition() == null) {
            out.putString("condition", "");
            out.putString("strategy", DisplayStrategy.DEFAULT.key());
            out.putString("lockReason", "");
        } else {
            out.putString("condition", ConditionCodec.write(binding.condition()));
            out.putString("strategy", binding.strategy().key());
            out.putString("lockReason", binding.lockReason());
        }
        Tags.sendSnapshot(player, out);
    }

    private static void set(ServerPlayer player, CompoundTag request) {
        ShopScopeRef scope = ShopScopeRef.byKey(request.getString("scope"));
        if (scope == null) {
            sendResult(player, "invalid_scope", 0, List.of(), null, null);
            return;
        }
        List<String> entryIds = new ArrayList<>();
        ListTag list = request.getList("entryIds", Tag.TAG_STRING);
        for (int i = 0; i < list.size() && i < MAX_ENTRIES; i++) {
            String id = list.getString(i).trim();
            if (!id.isEmpty() && !entryIds.contains(id)) {
                entryIds.add(id);
            }
        }
        if (entryIds.isEmpty()) {
            String single = request.getString("entryId").trim();
            if (!single.isEmpty()) {
                entryIds.add(single);
            }
        }
        if (entryIds.isEmpty()) {
            sendResult(player, "invalid_entries", 0, List.of(), null, null);
            return;
        }
        String rawCondition = request.getString("condition").trim();
        ConditionNode condition = null;
        if (!rawCondition.isEmpty()) {
            condition = ConditionCodec.readValidated(rawCondition);
            if (condition == null) {
                sendResult(player, "invalid_condition", 0, List.of(), null, null);
                return;
            }
        }
        DisplayStrategy strategy = DisplayStrategy.byKeyOr(request.getString("strategy"), DisplayStrategy.DEFAULT);
        String lockReason = request.getString("lockReason").trim();
        if (lockReason.length() > MAX_REASON) {
            sendResult(player, "reason_too_long", 0, List.of(), null, null);
            return;
        }
        TagStorage.installCatalogIndex();
        BindingRepository repository = TagStorage.bindings();
        List<String> failures = new ArrayList<>();
        int updated = 0;
        for (String entryId : entryIds) {
            if (!repository.exists(entryId, scope)) {
                failures.add(entryId + ":" + MISSING);
                continue;
            }
            try {
                if (repository.setAccess(entryId, condition, strategy, lockReason)) {
                    updated++;
                }
            } catch (RuntimeException exception) {
                ModuleShopTags.LOGGER.error("写入绑定失败：{}", entryId, exception);
                failures.add(entryId + ":" + STORAGE);
            }
        }
        if (updated > 0) {
            try {
                repository.save();
                repository.touch(scope);
                ModuleShopApi.catalog().invalidateAllViews();
            } catch (IOException | RuntimeException exception) {
                ModuleShopTags.LOGGER.error("绑定写盘失败", exception);
                sendResult(player, STORAGE, 0, failures, condition, strategy);
                return;
            }
        }
        sendResult(player, updated > 0 ? "" : "unchanged", updated, failures, condition, strategy);
        if (updated > 0) {
            // 与批量套用一致：条件绑定成功后回推新列表，
            // 否则列表里的标签列与「显示状态」列还是旧值，得手动点刷新。
            BatchHandler.sendList(player, scope);
        }
    }

    private static void sendResult(ServerPlayer player, String error, int updated, List<String> failures,
            ConditionNode condition, DisplayStrategy strategy) {
        CompoundTag out = new CompoundTag();
        out.putString("kind", "binding_result");
        out.putString("error", error);
        out.putInt("updated", updated);
        out.putInt("failed", failures.size());
        ListTag list = new ListTag();
        for (String failure : failures) {
            list.add(StringTag.valueOf(failure));
        }
        out.put("failures", list);
        out.putString("condition", condition == null ? "" : ConditionCodec.write(condition));
        out.putString("strategy", strategy == null ? DisplayStrategy.DEFAULT.key() : strategy.key());
        Tags.sendSnapshot(player, out);
    }
}
