package cn.autoforged.module_shop_tags.core.batch;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 批改选区：按 {@code entryId} 跨页保存选中状态。
 *
 * <p>界面层只调用本类，不自己维护选中集合；"已选 N 件（当前页 a / 其它页 b）"由
 * {@link #size()}、{@link #selectedOnPage(Collection)} 与 {@link #selectedElsewhere(Collection)} 得出。</p>
 */
public final class SelectionModel {

    private final LinkedHashSet<String> selected = new LinkedHashSet<>();

    /** 单选：已选则取消，未选则加入。返回操作后是否处于选中态。 */
    public boolean toggle(String entryId) {
        if (entryId == null || entryId.isBlank()) {
            return false;
        }
        if (!this.selected.remove(entryId)) {
            this.selected.add(entryId);
            return true;
        }
        return false;
    }

    public void select(String entryId) {
        if (entryId != null && !entryId.isBlank()) {
            this.selected.add(entryId);
        }
    }

    public void deselect(String entryId) {
        this.selected.remove(entryId);
    }

    public boolean isSelected(String entryId) {
        return this.selected.contains(entryId);
    }

    /** 全选当前页（不清除其它页的选中）。 */
    public void selectAll(Collection<String> entryIds) {
        if (entryIds == null) {
            return;
        }
        for (String id : entryIds) {
            if (id != null && !id.isBlank()) {
                this.selected.add(id);
            }
        }
    }

    /** 清空全部选中。 */
    public void clear() {
        this.selected.clear();
    }

    /** 只保留当前筛选结果中仍存在的选中项（筛选变化后清理已不可见的选中）。 */
    public void retainOnly(Collection<String> visibleIds) {
        Set<String> visible = visibleIds == null ? Set.of() : new LinkedHashSet<>(visibleIds);
        this.selected.retainAll(visible);
    }

    /** 把当前筛选结果并入选区（"选中当前筛选结果"）。 */
    public int selectMatching(List<BatchItemView> items, ItemFilter filter) {
        int added = 0;
        for (BatchItemView item : items) {
            if (filter == null || filter.matches(item)) {
                if (this.selected.add(item.entryId())) {
                    added++;
                }
            }
        }
        return added;
    }

    /** 先清空再选中当前筛选结果。 */
    public int replaceWithMatching(List<BatchItemView> items, ItemFilter filter) {
        this.selected.clear();
        return selectMatching(items, filter);
    }

    public int size() {
        return this.selected.size();
    }

    /** 当前页已选数。 */
    public int selectedOnPage(Collection<String> pageIds) {
        if (pageIds == null) {
            return 0;
        }
        int count = 0;
        for (String id : pageIds) {
            if (this.selected.contains(id)) {
                count++;
            }
        }
        return count;
    }

    /** 其它页已选数。 */
    public int selectedElsewhere(Collection<String> pageIds) {
        return size() - selectedOnPage(pageIds);
    }

    /** 不可变快照，保持选中顺序。 */
    public Set<String> selected() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(this.selected));
    }

    /** 选中项列表，保持选中顺序。 */
    public List<String> selectedList() {
        return new ArrayList<>(this.selected);
    }
}
