package cn.autoforged.module_shop_tags.core.model;

/**
 * 标签展示分组。分组只决定界面里的归类与顺序，不影响条件求值（不产生继承）。
 *
 * @param id          分组 ID（{@code [a-z0-9_]{1,48}}）
 * @param displayName 展示名（可本地化前的默认中文名）
 * @param sortOrder   升序排序，值小的在前
 */
public record TagGroup(String id, String displayName, int sortOrder) implements Comparable<TagGroup> {

    public TagGroup {
        id = id == null ? "" : id.trim();
        displayName = displayName == null ? "" : displayName;
    }

    @Override
    public int compareTo(TagGroup other) {
        int byOrder = Integer.compare(sortOrder, other.sortOrder);
        return byOrder != 0 ? byOrder : id.compareTo(other.id);
    }
}
