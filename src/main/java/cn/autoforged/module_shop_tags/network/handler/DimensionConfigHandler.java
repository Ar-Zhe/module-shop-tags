package cn.autoforged.module_shop_tags.network.handler;

import cn.autoforged.module_shop.api.access.AccessDecision;
import cn.autoforged.module_shop.api.catalog.ShopScope;
import cn.autoforged.module_shop_tags.ModuleShopTags;
import cn.autoforged.module_shop_tags.bridge.CatalogScopeIndex;
import cn.autoforged.module_shop_tags.bridge.TagAccessPolicy;
import cn.autoforged.module_shop_tags.cache.PlayerTagCache;
import cn.autoforged.module_shop_tags.compat.FtbQuestsProvider;
import cn.autoforged.module_shop_tags.core.access.AccessResolver;
import cn.autoforged.module_shop_tags.core.batch.ShopScopeRef;
import cn.autoforged.module_shop_tags.core.expr.ConditionInspector;
import cn.autoforged.module_shop_tags.core.facts.ProfessionRule;
import cn.autoforged.module_shop_tags.core.model.EffectiveTagSet;
import cn.autoforged.module_shop_tags.core.model.TagDefinition;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import cn.autoforged.module_shop_tags.network.Tags;
import cn.autoforged.module_shop_tags.storage.BindingRepository;
import cn.autoforged.module_shop_tags.storage.StageOrderRepository;
import cn.autoforged.module_shop_tags.storage.TagStorage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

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
            case "profession_rule_save" -> saveRule(player, request);
            case "profession_rule_delete" -> deleteRule(player, request);
            case "player_tags" -> queryPlayer(player, request);
            case "player_tag_grant" -> modifyPlayerTag(player, request, true);
            case "player_tag_revoke" -> modifyPlayerTag(player, request, false);
            case "access_test" -> accessTest(player, request);
            default -> ModuleShopTags.LOGGER.debug("未知的维度配置动作：{}", request.getString("action"));
        }
    }

    private static void save(ServerPlayer player, CompoundTag request) {
        ListTag orderTag = request.getList("order", Tag.TAG_STRING);
        if (orderTag.size() > MAX_STAGES) {
            Tags.sendSnapshot(player, error("too_many_stages"));
            return;
        }
        List<TagKey> order = new ArrayList<>();
        for (int i = 0; i < orderTag.size(); i++) {
            TagKey key = TagKey.parse(orderTag.getString(i));
            if (key == null || key.isBlank()) {
                Tags.sendSnapshot(player, error("invalid_stage"));
                return;
            }
            if (!order.contains(key)) {
                order.add(key);
            }
        }
        // 树模式：父子边只描述继承方向，兄弟分支互不继承；线性模式保留旧的顺序语义。
        boolean tree = request.getBoolean("tree");
        Map<TagKey, TagKey> parents = new LinkedHashMap<>();
        if (tree) {
            CompoundTag parentTag = request.getCompound("parents");
            for (String rawChild : parentTag.getAllKeys()) {
                TagKey child = TagKey.parse(rawChild);
                TagKey parent = TagKey.parse(parentTag.getString(rawChild));
                if (child == null || parent == null) {
                    Tags.sendSnapshot(player, error("invalid_parent"));
                    return;
                }
                parents.put(child, parent);
            }
            String treeError = StageOrderRepository.validateTree(order, parents);
            if (!treeError.isEmpty()) {
                Tags.sendSnapshot(player, error(treeError));
                return;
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
            StageOrderRepository stageOrder = TagStorage.stageOrder();
            if (tree) {
                stageOrder.setTree(order, parents);
            } else {
                stageOrder.setOrder(order);
            }
            stageOrder.save();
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
        } catch (IllegalArgumentException exception) {
            Tags.sendSnapshot(player, error("invalid_tree"));
            return;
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
        sendPlayerTags(requester, target);
    }

    /** 手动改标签：阶段/自定义/实体标签写到玩家实体标签，职业写职业映射；其它来源拒绝。 */
    private static void modifyPlayerTag(ServerPlayer requester, CompoundTag request, boolean grant) {
        String name = request.getString("name").trim();
        ServerPlayer target = findPlayer(requester.getServer(), name);
        if (target == null) {
            Tags.sendSnapshot(requester, error("player_not_found"));
            return;
        }
        TagKey key = TagKey.parse(request.getString("key"));
        if (key == null || key.isBlank()) {
            Tags.sendSnapshot(requester, error("invalid_tag"));
            return;
        }
        if (TagStorage.repository().tag(key).isEmpty()) {
            Tags.sendSnapshot(requester, error("unknown_tag"));
            return;
        }
        String source = key.source();
        if ("profession".equals(source)) {
            var repository = TagStorage.professions();
            String current = repository.profession(target.getUUID()).orElse("");
            if (grant) {
                if (!key.rawId().equals(current) && !repository.setProfession(target.getUUID(), key.rawId())) {
                    Tags.sendSnapshot(requester, error("invalid_tag"));
                    return;
                }
            } else {
                if (!key.rawId().equals(current)) {
                    sendPlayerTags(requester, target);
                    return;
                }
                repository.removeProfession(target.getUUID());
            }
            try {
                repository.save();
            } catch (IOException exception) {
                ModuleShopTags.LOGGER.error("职业映射写盘失败", exception);
                Tags.sendSnapshot(requester, error("storage_error"));
                return;
            }
        } else if ("stage".equals(source) || "custom".equals(source) || "entity_tag".equals(source)) {
            if (grant) {
                target.addTag(key.rawId());
            } else {
                target.removeTag(key.rawId());
            }
        } else {
            Tags.sendSnapshot(requester, error("unsupported_source"));
            return;
        }
        PlayerTagCache.invalidate(target.getUUID());
        sendPlayerTags(requester, target);
    }

    private static void sendPlayerTags(ServerPlayer requester, ServerPlayer target) {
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
        var stage = TagStorage.stageOrder().order();
        out.putBoolean("tree", stage.tree());
        CompoundTag parents = new CompoundTag();
        for (Map.Entry<TagKey, TagKey> entry : stage.parents().entrySet()) {
            parents.putString(entry.getKey().id(), entry.getValue().id());
        }
        out.put("parents", parents);
        out.put("availableTags", availableTags());
        out.put("availableTagNames", availableTagNames());
        CompoundTag professions = new CompoundTag();
        for (Map.Entry<UUID, String> entry : TagStorage.professions().professions().entrySet()) {
            professions.putString(entry.getKey().toString(), entry.getValue());
        }
        out.put("professions", professions);
        out.put("rules", ruleList());
        return out;
    }

    /** 供阶段图选择器使用：当前阶段 + 已定义标签 + 在线玩家实际生效标签（去重最多 512）。 */
    private static ListTag availableTags() {
        LinkedHashSet<TagKey> keys = new LinkedHashSet<>(TagStorage.stageOrder().list());
        for (TagDefinition definition : TagStorage.repository().tags()) {
            keys.add(definition.key());
        }
        keys.addAll(FtbQuestsProvider.knownQuestTitles().keySet());
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            for (ServerPlayer online : server.getPlayerList().getPlayers()) {
                if (keys.size() >= 512) {
                    break;
                }
                try {
                    keys.addAll(PlayerTagCache.effectiveTags(online, false).all());
                } catch (RuntimeException exception) {
                    ModuleShopTags.LOGGER.debug("枚举在线玩家标签失败：{}", online.getGameProfile().getName(), exception);
                }
            }
        }
        List<TagKey> sorted = new ArrayList<>(keys);
        sorted.sort(Comparator.comparing((TagKey key) -> !"stage".equals(key.source()))
                .thenComparing(TagKey::id));
        ListTag out = new ListTag();
        for (TagKey key : sorted.subList(0, Math.min(512, sorted.size()))) {
            out.add(StringTag.valueOf(key.id()));
        }
        return out;
    }

    private static CompoundTag availableTagNames() {
        CompoundTag out = new CompoundTag();
        FtbQuestsProvider.knownQuestTitles().forEach((key, title) -> {
            if (title != null && !title.isBlank()) {
                out.putString(key.id(), title);
            }
        });
        return out;
    }

    private static ListTag ruleList() {
        ListTag list = new ListTag();
        for (ProfessionRule rule : TagStorage.professions().rules()) {
            CompoundTag object = new CompoundTag();
            object.putString("id", rule.id());
            object.putBoolean("enabled", rule.enabled());
            object.putInt("priority", rule.priority());
            object.putString("source", rule.source());
            object.putString("selector", rule.selector() == null ? "" : rule.selector());
            object.putString("match", rule.match().name().toLowerCase(java.util.Locale.ROOT));
            object.putString("profession", rule.profession());
            list.add(object);
        }
        return list;
    }

    /** 新增或按 id 覆盖一条职业规则（需求 9.8）。 */
    private static void saveRule(ServerPlayer player, CompoundTag request) {
        String id = request.getString("id").trim();
        if (id.isEmpty() || id.length() > ProfessionRule.MAX_TEXT) {
            Tags.sendSnapshot(player, error("invalid_id"));
            return;
        }
        String source = request.getString("source").trim();
        String selector = request.getString("selector").trim();
        String profession = request.getString("profession").trim();
        ProfessionRule.Match match = ProfessionRule.Match.parse(request.getString("match"));
        int priority = request.getInt("priority");
        boolean enabled = !request.contains("enabled") || request.getBoolean("enabled");
        if (match == null) {
            Tags.sendSnapshot(player, error("invalid_rule"));
            return;
        }
        ProfessionRule rule = new ProfessionRule(id, enabled, priority, source, selector, match, profession);
        if (!rule.valid()) {
            Tags.sendSnapshot(player, error("invalid_rule"));
            return;
        }
        var repository = TagStorage.professions();
        List<ProfessionRule> next = new ArrayList<>(repository.rules());
        boolean replaced = false;
        for (int i = 0; i < next.size(); i++) {
            if (next.get(i).id().equals(id)) {
                next.set(i, rule);
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            if (next.size() >= ProfessionRule.MAX_RULES) {
                Tags.sendSnapshot(player, error("too_many_rules"));
                return;
            }
            next.add(rule);
        }
        if (!repository.setRules(next)) {
            Tags.sendSnapshot(player, config());
            return;
        }
        commit(player);
    }

    private static void deleteRule(ServerPlayer player, CompoundTag request) {
        String id = request.getString("id").trim();
        var repository = TagStorage.professions();
        List<ProfessionRule> next = new ArrayList<>(repository.rules());
        boolean removed = next.removeIf(rule -> rule.id().equals(id));
        if (!removed) {
            Tags.sendSnapshot(player, error("not_found"));
            return;
        }
        repository.setRules(next);
        commit(player);
    }

    /** 规则变更后统一写盘；失败回 storage_error 并保留内存态（下一次保存可重试）。 */
    private static void commit(ServerPlayer player) {
        try {
            TagStorage.professions().save();
        } catch (IOException exception) {
            ModuleShopTags.LOGGER.error("职业规则写盘失败", exception);
            Tags.sendSnapshot(player, error("storage_error"));
            return;
        }
        PlayerTagCache.invalidateAll();
        Tags.sendSnapshot(player, config());
    }

    private static CompoundTag error(String code) {
        CompoundTag out = new CompoundTag();
        out.putString("kind", "dimension_result");
        out.putString("error", code == null ? "storage_error" : code);
        return out;
    }
}
