package cn.autoforged.module_shop_tags.client;

import cn.autoforged.module_shop_tags.core.batch.ShopScopeRef;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * 客户端批改面板状态：只保存服务端下发的最近一次列表与最近一次操作结果。
 *
 * <p>列表按作用域缓存，切换作用域不会丢失已选条目（选区在界面层单独维护）。</p>
 */
public final class ClientBatchState {

    /** 一行商品：与服务端 {@code batch_list} 的 entries 一一对应。 */
    public record Row(String entryId, String displayName, String itemId, String category, Set<TagKey> tags,
                      String strategy) {

        public Row {
            entryId = entryId == null ? "" : entryId;
            displayName = displayName == null || displayName.isBlank() ? entryId : displayName;
            itemId = itemId == null ? "" : itemId;
            category = category == null ? "" : category;
            tags = tags == null ? Set.of() : Set.copyOf(tags);
            // 缺省与新建绑定一致：先列出并锁定，避免商品凭空消失。
            strategy = strategy == null || strategy.isBlank() ? "lock_if_unmet" : strategy;
        }
    }

    /** 失败明细：{@code reasonCode} 见 {@code ItemFailure} 常量。 */
    public record Failure(String entryId, String reasonCode) {
    }

    /** 一次批改/撤销的结果。 */
    public record Result(String type, String scope, int success, int unchanged, int failed, List<Failure> failures,
                         boolean undoOk, int restored, String undoReason, int undoDepth, String error) {

        public Result {
            type = type == null ? "" : type;
            scope = scope == null ? "" : scope;
            failures = failures == null ? List.of() : List.copyOf(failures);
            undoReason = undoReason == null ? "" : undoReason;
            error = error == null ? "" : error;
        }

        public boolean hasError() {
            return !error.isEmpty();
        }

        public int total() {
            return success + unchanged + failed;
        }
    }

    private static volatile ShopScopeRef scope;
    private static volatile List<Row> rows = List.of();
    private static volatile int undoDepth;
    private static volatile Result lastResult;
    private static volatile int revision;

    private ClientBatchState() {
    }

    /** 当前列表对应的作用域；未加载时为 {@code null}。 */
    public static ShopScopeRef scope() {
        return scope;
    }

    public static List<Row> rows() {
        return rows;
    }

    public static int undoDepth() {
        return undoDepth;
    }

    public static Result lastResult() {
        return lastResult;
    }

    /** 每次状态变化自增，界面据此判断是否需要重建行缓存。 */
    public static int revision() {
        return revision;
    }

    static void applyList(CompoundTag tag) {
        ShopScopeRef parsed = ShopScopeRef.byKey(tag.getString("scope"));
        List<Row> parsedRows = new ArrayList<>();
        ListTag entries = tag.getList("entries", Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size(); i++) {
            CompoundTag entry = entries.getCompound(i);
            Set<TagKey> tags = new LinkedHashSet<>();
            ListTag tagList = entry.getList("tags", Tag.TAG_STRING);
            for (int j = 0; j < tagList.size(); j++) {
                TagKey key = TagKey.parse(tagList.getString(j));
                if (key != null && !key.isBlank()) {
                    tags.add(key);
                }
            }
            parsedRows.add(new Row(entry.getString("entryId"), entry.getString("name"),
                entry.getString("item"), entry.getString("category"), tags, entry.getString("strategy")));
        }
        scope = parsed;
        rows = List.copyOf(parsedRows);
        undoDepth = tag.getInt("undoDepth");
        revision++;
    }

    static void applyResult(CompoundTag tag) {
        List<Failure> failures = new ArrayList<>();
        ListTag list = tag.getList("failures", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            failures.add(new Failure(entry.getString("entryId"), entry.getString("reason")));
        }
        lastResult = new Result(tag.getString("type"), tag.getString("scope"),
            tag.getInt("success"), tag.getInt("unchanged"), tag.getInt("failed"), failures,
            tag.getBoolean("ok"), tag.getInt("restored"), tag.getString("reason"),
            tag.getInt("undoDepth"), tag.getString("error"));
        if (tag.contains("undoDepth")) {
            undoDepth = tag.getInt("undoDepth");
        }
        revision++;
    }

    /** 断开连接或切换作用域时清空，避免把上一个服务器的数据留在界面上。 */
    static void clear() {
        scope = null;
        rows = List.of();
        undoDepth = 0;
        lastResult = null;
        revision++;
    }
}
