package cn.autoforged.module_shop_tags.core.model;

import java.util.List;

/**
 * 内置的 7 个默认分组。分组只用于展示，管理员可以改名，但内置 ID 保持不变。
 */
public final class TagGroups {

    public static final String STAGE = "stage";
    public static final String PROFESSION = "profession";
    public static final String QUEST = "quest";
    public static final String PERMISSION = "permission";
    public static final String PLAYER_NBT = "player_nbt";
    public static final String CUSTOM = "custom";
    public static final String OTHER = "other";

    private TagGroups() {
    }

    /** 默认分组（顺序即界面顺序）。 */
    public static List<TagGroup> defaults() {
        return List.of(
                new TagGroup(STAGE, "游戏阶段", 0),
                new TagGroup(PROFESSION, "职业系统", 1),
                new TagGroup(QUEST, "任务系统", 2),
                new TagGroup(PERMISSION, "VIP 权限", 3),
                new TagGroup(PLAYER_NBT, "NBT 玩家数据", 4),
                new TagGroup(CUSTOM, "自定义标签", 5),
                new TagGroup(OTHER, "其他来源", 6));
    }

    /** 来源类型 → 默认分组 ID。 */
    public static String groupFor(TagSourceType type) {
        if (type == null) {
            return OTHER;
        }
        return switch (type) {
            case STAGE -> STAGE;
            case PROFESSION -> PROFESSION;
            case QUEST -> QUEST;
            case PERMISSION -> PERMISSION;
            case PLAYER_NBT, ENTITY_TAG, ITEM_COMPONENT -> PLAYER_NBT;
            case CUSTOM -> CUSTOM;
        };
    }
}
