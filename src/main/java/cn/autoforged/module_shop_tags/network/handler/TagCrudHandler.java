package cn.autoforged.module_shop_tags.network.handler;

import cn.autoforged.module_shop_tags.ModuleShopTags;
import cn.autoforged.module_shop_tags.core.model.TagDefinition;
import cn.autoforged.module_shop_tags.core.model.TagGroup;
import cn.autoforged.module_shop_tags.core.model.TagGroups;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import cn.autoforged.module_shop_tags.core.model.TagSourceType;
import cn.autoforged.module_shop_tags.network.Tags;
import cn.autoforged.module_shop_tags.server.TagPanelService;
import cn.autoforged.module_shop_tags.storage.StageOrderRepository;
import cn.autoforged.module_shop_tags.storage.TagRepository;
import cn.autoforged.module_shop_tags.storage.TagStorage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

/**
 * 标签定义 / 分组的管理端增删改。
 *
 * <p>鉴权不在这里做：所有动作都经由 {@code TagPanelHandler} 的 {@code ServerGuard}
 * （{@code ModuleShopApi.adminAuth().requireUnlockedAdmin}）后才可能到达本类。
 * 每个动作返回 {@code kind=tag_result}：成功带 {@code ok=true}，失败带 {@code error} 码，
 * 由客户端翻成可读文案；写入成功后立即回推一份新的面板快照，避免界面停留在旧数据。</p>
 */
public final class TagCrudHandler {

    /** 与 tag id、显示名、分组名的长度上限保持一致。 */
    private static final int MAX_RAW_ID = 128;
    private static final int MAX_DISPLAY = 64;
    private static final int MAX_GROUP_ID = 48;
    private static final int MAX_STAGES = 64;

    private TagCrudHandler() {
    }

    public static void handle(ServerPlayer player, CompoundTag request) {
        switch (request.getString("action")) {
            case "tag_save" -> tagSave(player, request);
            case "tag_delete" -> tagDelete(player, request);
            case "group_save" -> groupSave(player, request);
            case "group_delete" -> groupDelete(player, request);
            default -> ModuleShopTags.LOGGER.debug("未知的标签管理动作：{}", request.getString("action"));
        }
    }

    private static final int MAX_VALIDITY_DAYS = 3650;

    private static void tagSave(ServerPlayer player, CompoundTag request) {
        String source = request.getString("source").trim().toLowerCase(Locale.ROOT);
        String rawId = request.getString("rawId").trim();
        String displayName = request.getString("displayName").trim();
        String groupId = request.getString("groupId").trim();
        int sortOrder = request.getInt("sortOrder");
        boolean enabled = !request.contains("enabled") || request.getBoolean("enabled");
        int validityDays = Math.max(0, request.getInt("validityDays"));
        if (validityDays > MAX_VALIDITY_DAYS) {
            error(player, "tag", "invalid_validity");
            return;
        }
        if (rawId.isEmpty() || rawId.length() > MAX_RAW_ID || rawId.chars().anyMatch(Character::isWhitespace)) {
            error(player, "tag", "invalid_key");
            return;
        }
        if (displayName.length() > MAX_DISPLAY) {
            error(player, "tag", "invalid_name");
            return;
        }
        TagRepository repository = TagStorage.repository();
        TagSourceType type = TagSourceType.byId(source);
        TagKey key = TagKey.of(type.id(), rawId);
        if (key.isBlank()) {
            error(player, "tag", "invalid_key");
            return;
        }
        boolean addToStageOrder = type == TagSourceType.STAGE
                && (!request.contains("addToStageOrder") || request.getBoolean("addToStageOrder"));
        if (addToStageOrder) {
            List<TagKey> current = TagStorage.stageOrder().list();
            if (!current.contains(key) && current.size() >= MAX_STAGES) {
                error(player, "tag", "stage_order_full");
                return;
            }
        }
        synchronized (repository) {
            TagDefinition definition = repository.tag(key).orElseGet(() -> TagDefinition.create(key, type, sortOrder));
            if (!displayName.isEmpty()) {
                definition.setDisplayName(displayName);
            }
            definition.setSortOrder(sortOrder);
            definition.setEnabled(enabled);
            long now = System.currentTimeMillis();
            if (validityDays == 0) {
                definition.setValidity(0, 0L);
            } else if (definition.validityDays() == validityDays && definition.expiresAt() > now) {
                // 只改名字/分组时沿用原到期时间，避免每次保存都把有效期续期。
                definition.setValidity(validityDays, definition.expiresAt());
            } else {
                definition.setValidity(validityDays, now + validityDays * 86_400_000L);
            }
            if (!groupId.isEmpty()) {
                boolean known = repository.groups().stream().anyMatch(group -> group.id().equals(groupId));
                if (!known || groupId.length() > MAX_GROUP_ID) {
                    error(player, "tag", "invalid_group");
                    return;
                }
                definition.setGroupId(groupId);
            } else {
                definition.setGroupId(TagGroups.groupFor(type));
            }
            repository.put(definition);
            Commit commit = commit(player, "tag", addToStageOrder ? key : null, addToStageOrder);
            if (!commit.ok()) {
                return;
            }
            result(player, "tag", key.toString(), TagPanelService.usageCount(key), commit.stageAdded());
        }
    }

    private static void tagDelete(ServerPlayer player, CompoundTag request) {
        TagKey key = TagKey.parse(request.getString("key"));
        if (key == null || key.isBlank()) {
            error(player, "tag", "invalid_key");
            return;
        }
        TagRepository repository = TagStorage.repository();
        synchronized (repository) {
            if (repository.tag(key).isEmpty()) {
                error(player, "tag", "not_found");
                return;
            }
            int usage = TagPanelService.usageCount(key);
            repository.remove(key);
            Commit commit = commit(player, "tag", null, false);
            if (!commit.ok()) {
                return;
            }
            result(player, "tag", key.toString(), usage, false);
        }
    }

    private static void groupSave(ServerPlayer player, CompoundTag request) {
        String id = request.getString("id").trim().toLowerCase(Locale.ROOT);
        String displayName = request.getString("displayName").trim();
        int sortOrder = request.getInt("sortOrder");
        if (!id.matches("[a-z0-9_]{1," + MAX_GROUP_ID + "}")) {
            error(player, "group", "invalid_group");
            return;
        }
        if (displayName.isEmpty() || displayName.length() > MAX_DISPLAY) {
            error(player, "group", "invalid_name");
            return;
        }
        TagRepository repository = TagStorage.repository();
        synchronized (repository) {
            repository.putGroup(new TagGroup(id, displayName, sortOrder));
            Commit commit = commit(player, "group", null, false);
            if (commit.ok()) {
                result(player, "group", id, 0, false);
            }
        }
    }

    private static void groupDelete(ServerPlayer player, CompoundTag request) {
        String id = request.getString("id").trim();
        TagRepository repository = TagStorage.repository();
        synchronized (repository) {
            if (TagRepository.isBuiltinGroup(id)) {
                error(player, "group", "builtin_group");
                return;
            }
            if (!repository.removeGroup(id)) {
                error(player, "group", "group_not_empty");
                return;
            }
            Commit commit = commit(player, "group", null, false);
            if (commit.ok()) {
                result(player, "group", id, 0, false);
            }
        }
    }

    /** 写盘；阶段标签可顺带追加到阶段顺序。成功时回推新快照，失败时下发错误码。 */
    private static Commit commit(ServerPlayer player, String kind, TagKey stageKey, boolean addToStageOrder) {
        try {
            TagStorage.repository().saveChecked();
        } catch (IOException exception) {
            ModuleShopTags.LOGGER.error("保存标签定义失败：{}", exception.toString());
            error(player, kind, "storage_error");
            return new Commit(false, false);
        }
        boolean stageAdded = false;
        if (addToStageOrder && stageKey != null) {
            StageOrderRepository order = TagStorage.stageOrder();
            List<TagKey> before = order.list();
            if (!before.contains(stageKey)) {
                if (before.size() >= MAX_STAGES) {
                    error(player, kind, "stage_order_full");
                    return new Commit(false, false);
                }
                List<TagKey> next = new ArrayList<>(before);
                next.add(stageKey);
                order.setOrder(next);
                try {
                    order.save();
                    stageAdded = true;
                } catch (IOException exception) {
                    ModuleShopTags.LOGGER.error("保存阶段顺序失败：{}", exception.toString());
                    order.setOrder(before);
                    try {
                        order.save();
                    } catch (IOException ignored) {
                        // 回滚也失败时保留内存中的旧顺序，至少不让本次请求继续表现为成功
                    }
                    error(player, kind, "storage_error");
                    return new Commit(false, false);
                }
            }
        }
        Tags.sendSnapshot(player, TagPanelService.snapshot());
        return new Commit(true, stageAdded);
    }

    private record Commit(boolean ok, boolean stageAdded) {
    }

    private static void result(ServerPlayer player, String kind, String key, int usage, boolean stageAdded) {
        CompoundTag tag = new CompoundTag();
        tag.putString("kind", "tag_result");
        tag.putBoolean("ok", true);
        tag.putString("target", kind);
        tag.putString("key", key == null ? "" : key);
        tag.putInt("usage", usage);
        tag.putBoolean("stageAdded", stageAdded);
        Tags.sendSnapshot(player, tag);
    }

    private static void error(ServerPlayer player, String kind, String code) {
        CompoundTag tag = new CompoundTag();
        tag.putString("kind", "tag_result");
        tag.putBoolean("ok", false);
        tag.putString("target", kind);
        tag.putString("error", code);
        Tags.sendSnapshot(player, tag);
    }
}
