package cn.autoforged.module_shop_tags.core.model;

/**
 * 标签来源类型。只用于界面归类与展示，不产生任何继承关系。
 */
public enum TagSourceType {
    /** 管理员手工创建的标签，零第三方依赖。 */
    CUSTOM("custom"),
    /** 原版实体 tag（{@code ServerPlayer#getTags()}）。 */
    ENTITY_TAG("entity_tag"),
    /** 玩家持久化 NBT。 */
    PLAYER_NBT("player_nbt"),
    /** 物品组件（仅物品维度）。 */
    ITEM_COMPONENT("item_component"),
    /** 阶段（FTB Library / KubeJS Stages）。 */
    STAGE("stage"),
    /** 权限节点（LuckPerms）。 */
    PERMISSION("permission"),
    /** 任务（FTB Quests）。 */
    QUEST("quest"),
    /** 职业（由实体 tag / NBT / 权限映射而来）。 */
    PROFESSION("profession");

    private final String id;

    TagSourceType(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    /** 未知 ID 返回 {@link #CUSTOM}，避免配置里的历史值直接失败。 */
    public static TagSourceType byId(String id) {
        if (id != null) {
            for (TagSourceType type : values()) {
                if (type.id.equalsIgnoreCase(id)) {
                    return type;
                }
            }
        }
        return CUSTOM;
    }
}
