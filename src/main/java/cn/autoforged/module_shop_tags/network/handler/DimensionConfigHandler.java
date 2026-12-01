package cn.autoforged.module_shop_tags.network.handler;

import cn.autoforged.module_shop.api.access.AccessDecision;
import cn.autoforged.module_shop.api.catalog.ShopScope;
import cn.autoforged.module_shop_tags.ModuleShopTags;
import cn.autoforged.module_shop_tags.bridge.CatalogScopeIndex;
import cn.autoforged.module_shop_tags.bridge.TagAccessPolicy;
import cn.autoforged.module_shop_tags.cache.PlayerTagCache;
import cn.autoforged.module_shop_tags.core.access.AccessResolver;
import cn.autoforged.module_shop_tags.core.batch.ShopScopeRef;
import cn.autoforged.module_shop_tags.core.expr.ConditionInspector;
import cn.autoforged.module_shop_tags.core.model.EffectiveTagSet;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import cn.autoforged.module_shop_tags.storage.BindingRepository;
import cn.autoforged.module_shop_tags.storage.TagStorage;
import cn.autoforged.module_shop_tags.network.Tags;
import cn.autoforged.module_shop_tags.storage.TagStorage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * 维度配置（阶段顺序 + 职业映射）与玩家标签查询的服务端处理。
 *
 * <p>只在管理员闸门之后调用（{@link TagPanelHandler} 已做）；写盘失败回 {@code storage_error}，
 * 不会把半截配置留在内存里——先校验全部输入，再一次写入。</p>
 */
public final class DimensionConfigHandler {

    private static final int MAX_STAGES = 64;
    private static final int MAX_PROFESSIONS = 4096;
    private static final int MAX_NAME = 64;

    private DimensionConfigHandler() {
    }

    public static void handle(ServerPlayer player, CompoundTag request) {
        switch (request.getString("action")) {
            case "dimension_config" -> Tags.sendSnapshot(player, config());
            case "dimension_save" -> save(player, request);
            case "player_tags" -> queryPlayer(player, request);
            case "access_test" -> accessTest(player, request);
            default -> ModuleShopTags.LOGGER.debug("未知的维度配置动作：{}", request.getString("action"));
        }
    }

    private static void save(ServerPlayer player, CompoundTag request) {
        List<TagKey> order = new ArrayList<>();
        ListTag orderTag = request.getList("order", Tag.TAG_STRING);
        for (int i = 0; i < orderTag.size() && i < MAX_STAGES; i++) {
            TagKey key = TagKey.parse(orderTag.getString(i));
            if (key == null || key.isBlank() || !"stage".equals(key.source())) {
                Tags.sendSnapshot(player, error("invalid_stage"));
                return;
            }
            if (!order.contains(key)) {
                order.add(key);
            }
        }
        CompoundTag professions = request.getCompound("professions");
        if (professions.getAllKeys().size() > MAX_PROFESSIONS) {
            Tags.sendSnapshot(player, error("too_many_professions"));
            return;
        }
        List<Map.Entry<UUID, String>> parsed = new ArrayList<>();
        for (String key : professions.getAllKeys()) {
            UUID playerId;
            try {
                playerId = UUID.fromString(key);
            } catch (IllegalArgumentException exception) {
                Tags.sendSnapshot(player, error("invalid_player"));
                return;
            }
            String profession = professions.getString(key).trim();
            if (profession.isEmpty() || profession.length() > MAX_NAME) {
                Tags.sendSnapshot(player, error("invalid_profession"));
                return;
            }
            parsed.add(Map.entry(playerId, profession));
        }
        try {
            TagStorage.stageOrder().setOrder(order);
            TagStorage.stageOrder().save();
            var professionsRepo = TagStorage.professions();
            for (Map.Entry<UUID, String> entry : parsed) {
                professionsRepo.setProfession(entry.getKey(), entry.getValue());
            }
            for (UUID existing : new ArrayList<>(professionsRepo.professions().keySet())) {
                if (parsed.stream().noneMatch(entry -> entry.getKey().equals(existing))) {
                    professionsRepo.removeProfession(existing);
                }
            }
            professionsRepo.save();
        } catch (IOException exception) {
            ModuleShopTags.LOGGER.error("维度配置写盘失败", exception);
            Tags.sendSnapshot(player, error("storage_error"));
            return;
        }
        PlayerTagCache.invalidateAll();
        Tags.sendSnapshot(player, config());
    }

    private static void queryPlayer(ServerPlayer requester, CompoundTag request) {
        String name = request.getString("name").trim();
        MinecraftServer server = requester.getServer();
        ServerPlayer target = null;
        if (server != null && !name.isEmpty()) {
            target = server.getPlayerList().getPlayerByName(name);
            if (target == null) {
                try {
                    target = server.getPlayerList().getPlayer(UUID.fromString(name));
                } catch (IllegalArgumentException ignored) {
                    target = null;
                }
            }
        }
        if (target == null) {
            Tags.sendSnapshot(requester, error("player_not_found"));
            return;
        }
        EffectiveTagSet tags = PlayerTagCache.effectiveTags(target, true);
        CompoundTag out = new CompoundTag();
        out.putString("kind", "player_tags");
        out.putString("name", target.getGameProfile().getName());
        ListTag list = new ListTag();
        for (TagKey key : tags.all()) {
            list.add(net.minecraft.nbt.StringTag.valueOf(key.id()));
        }
        out.put("tags", list);
        Tags.sendSnapshot(requester, out);
    }

    /** 测试某在线玩家对某商品的判定（需求 7.5）：返回状态、命中与缺失标签。 */
    private static void accessTest(ServerPlayer requester, CompoundTag request) {
        String name = request.getString("name").trim();
        String entryId = request.getString("entryId").trim();
        ShopScopeRef scopeRef = ShopScopeRef.byKey(request.getString("scope"));
        ServerPlayer target = findPlayer(requester.getServer(), name);
        if (target == null) {
            Tags.sendSnapshot(requester, error("player_not_found"));
            return;
        }
        if (scopeRef == null || entryId.isEmpty()) {
            Tags.sendSnapshot(requester, error("invalid_entry"));
            return;
        }
        BindingRepository.Binding binding = TagStorage.bindings().binding(entryId);
        EffectiveTagSet tags = PlayerTagCache.effectiveTags(target, true);
        CompoundTag out = new CompoundTag();
        out.putString("kind", "access_test");
        out.putString("player", target.getGameProfile().getName());
        out.putString("scope", scopeRef.key());
        out.putString("entryId", entryId);
        ListTag hit = new ListTag();
        ListTag missing = new ListTag();
        if (binding == null || binding.condition() == null) {
            out.putString("state", "ALLOW");
            out.putString("reason", "");
            out.putBoolean("bound", false);
        } else {
            AccessDecision decision = AccessResolver.decide(binding.access(), tags);
            out.putString("state", decision.state().name());
            out.putString("reason", decision.lockReason() == null ? "" : decision.lockReason().getString());
            out.putBoolean("bound", true);
            out.putString("strategy", binding.strategy().key());
            for (TagKey key : ConditionInspector.tagsOf(binding.condition())) {
                if (tags.contains(key)) {
                    hit.add(StringTag.valueOf(key.id()));
                } else {
                    missing.add(StringTag.valueOf(key.id()));
                }
            }
            ShopScope scope = CatalogScopeIndex.toApi(scopeRef);
            AccessDecision policy = new TagAccessPolicy().evaluate(target, scope, entryId,
                    net.minecraft.world.item.ItemStack.EMPTY, true);
            out.putString("policyState", policy.state().name());
        }
        out.put("hit", hit);
        out.put("missing", missing);
        Tags.sendSnapshot(requester, out);
    }

    private static ServerPlayer findPlayer(MinecraftServer server, String name) {
        if (server == null || name == null || name.isBlank()) {
            return null;
        }
        ServerPlayer player = server.getPlayerList().getPlayerByName(name);
        if (player != null) {
            return player;
        }
        try {
            return server.getPlayerList().getPlayer(UUID.fromString(name));
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static CompoundTag config() {
        CompoundTag out = new CompoundTag();
        out.putString("kind", "dimension_config");
        ListTag order = new ListTag();
        for (TagKey key : TagStorage.stageOrder().list()) {
            order.add(net.minecraft.nbt.StringTag.valueOf(key.id()));
        }
        out.put("order", order);
        CompoundTag professions = new CompoundTag();
        for (Map.Entry<UUID, String> entry : TagStorage.professions().professions().entrySet()) {
            professions.putString(entry.getKey().toString(), entry.getValue());
        }
        out.put("professions", professions);
        return out;
    }

    private static CompoundTag error(String code) {
        CompoundTag out = new CompoundTag();
        out.putString("kind", "dimension_result");
        out.putString("error", code == null ? "storage_error" : code);
        return out;
    }
}
