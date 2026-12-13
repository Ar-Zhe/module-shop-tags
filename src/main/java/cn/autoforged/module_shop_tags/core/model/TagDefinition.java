package cn.autoforged.module_shop_tags.core.model;

import java.util.Objects;

/**
 * 单个标签的配置：展示名、所属分组、排序与启用态。
 *
 * <p>{@link #key()} 永远指向来源里的原始数据；改展示名不会改变身份（需求 7.3）。</p>
 */
public final class TagDefinition implements Comparable<TagDefinition> {

    private final TagKey key;
    private String displayName;
    private String groupId;
    private int sortOrder;
    private boolean enabled;
    /** 有效期天数；0 表示永久。 */
    private int validityDays;
    /** 到期的服务器时间戳（毫秒）；0 表示永久。 */
    private long expiresAt;

    public TagDefinition(TagKey key, String displayName, String groupId, int sortOrder, boolean enabled) {
        this.key = Objects.requireNonNull(key, "key");
        this.displayName = displayName == null ? "" : displayName;
        this.groupId = groupId == null ? "" : groupId.trim();
        this.sortOrder = sortOrder;
        this.enabled = enabled;
    }

    /** 新建标签时按来源类型落到默认分组。 */
    public static TagDefinition create(TagKey key, TagSourceType type, int sortOrder) {
        return new TagDefinition(key, key.rawId(), TagGroups.groupFor(type), sortOrder, true);
    }

    public TagKey key() {
        return key;
    }

    public String displayName() {
        return displayName;
    }

    public String groupId() {
        return groupId;
    }

    public int sortOrder() {
        return sortOrder;
    }

    public boolean enabled() {
        return enabled;
    }

    public int validityDays() {
        return validityDays;
    }

    /** 到期的服务器时间戳；0 表示永久。 */
    public long expiresAt() {
        return expiresAt;
    }

    public boolean expired(long now) {
        return this.expiresAt > 0L && now >= this.expiresAt;
    }

    /** 启用且未过期才算真正可用。 */
    public boolean usable(long now) {
        return this.enabled && !expired(now);
    }

    public void setValidity(int validityDays, long expiresAt) {
        this.validityDays = Math.max(0, validityDays);
        this.expiresAt = this.validityDays == 0 ? 0L : Math.max(0L, expiresAt);
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName == null ? "" : displayName;
    }

    public void setGroupId(String groupId) {
        this.groupId = groupId == null ? "" : groupId.trim();
    }

    public void setSortOrder(int sortOrder) {
        this.sortOrder = sortOrder;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    @Override
    public int compareTo(TagDefinition other) {
        int byGroup = groupId.compareTo(other.groupId);
        if (byGroup != 0) {
            return byGroup;
        }
        int byOrder = Integer.compare(sortOrder, other.sortOrder);
        if (byOrder != 0) {
            return byOrder;
        }
        return key.compareTo(other.key);
    }

    @Override
    public String toString() {
        return "TagDefinition[" + key.id() + ", group=" + groupId + ", enabled=" + enabled + "]";
    }
}
