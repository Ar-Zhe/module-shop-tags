package cn.autoforged.module_shop_tags.core.batch;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * 批改核心：只计算"每个商品应得的新标签集合"，不写盘、不做事务。
 *
 * <p>语义（design B4）：</p>
 * <ul>
 *   <li>{@link BatchOp#ADD} 并入可用标签，已有标签不动；</li>
 *   <li>{@link BatchOp#REMOVE} 只删请求中的标签，且不经过可用性过滤（允许清理已禁用/已断源标签）；</li>
 *   <li>{@link BatchOp#OVERWRITE} 整集替换为可用标签集合。</li>
 * </ul>
 *
 * <p>不存在或不属于该作用域的条目计入 {@code failures} 并继续处理后续条目。
 * 底层存储抛出的异常不在此吞掉，交由事务层回滚（见 {@code bridge.BatchService}）。</p>
 */
public final class BatchProcessor {

    private BatchProcessor() {
    }

    /**
     * 计算并应用一次批改。
     *
     * @param request   批改请求（已去重、去空白）
     * @param store     标签存储
     * @param tagUsable 标签可用性判定（禁用/断源返回 {@code false}）；{@code null} 视为全部可用
     * @return 统计结果
     */
    public static BatchResult apply(BatchRequest request, BatchStore store, Predicate<TagKey> tagUsable) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(store, "store");
        Predicate<TagKey> usable = tagUsable == null ? tag -> true : tagUsable;

        Set<TagKey> applied = switch (request.op()) {
            case ADD, OVERWRITE -> filterUsable(request.tags(), usable);
            case REMOVE -> new LinkedHashSet<>(request.tags());
        };

        int success = 0;
        int unchanged = 0;
        List<ItemFailure> failures = new ArrayList<>();

        for (String entryId : request.entryIds()) {
            if (entryId.isEmpty()) {
                failures.add(new ItemFailure(entryId, ItemFailure.INVALID_ENTRY));
                continue;
            }
            if (!store.exists(entryId, request.scope())) {
                failures.add(new ItemFailure(entryId, ItemFailure.MISSING_IN_SCOPE));
                continue;
            }
            Set<TagKey> before = new LinkedHashSet<>(store.tagsOf(entryId));
            Set<TagKey> after = switch (request.op()) {
                case ADD -> union(before, applied);
                case REMOVE -> minus(before, applied);
                case OVERWRITE -> new LinkedHashSet<>(applied);
            };
            if (after.equals(before)) {
                unchanged++;
            } else {
                store.setTags(entryId, after);
                success++;
            }
        }
        return new BatchResult(success, unchanged, failures.size(), failures);
    }

    /** 计算某商品在给定操作后的标签集合（不写盘，供界面预览）。 */
    public static Set<TagKey> preview(Set<TagKey> before, BatchOp op, Set<TagKey> requested,
                                      Predicate<TagKey> tagUsable) {
        Predicate<TagKey> usable = tagUsable == null ? tag -> true : tagUsable;
        Set<TagKey> base = before == null ? Set.of() : new LinkedHashSet<>(before);
        Set<TagKey> req = requested == null ? Set.of() : new LinkedHashSet<>(requested);
        return switch (op) {
            case ADD -> union(base, filterUsable(req, usable));
            case REMOVE -> minus(base, req);
            case OVERWRITE -> filterUsable(req, usable);
        };
    }

    private static Set<TagKey> filterUsable(Set<TagKey> tags, Predicate<TagKey> usable) {
        Set<TagKey> out = new LinkedHashSet<>();
        for (TagKey tag : tags) {
            if (usable.test(tag)) {
                out.add(tag);
            }
        }
        return out;
    }

    private static Set<TagKey> union(Set<TagKey> before, Set<TagKey> add) {
        Set<TagKey> out = new LinkedHashSet<>(before);
        out.addAll(add);
        return out;
    }

    private static Set<TagKey> minus(Set<TagKey> before, Set<TagKey> remove) {
        Set<TagKey> out = new LinkedHashSet<>(before);
        out.removeAll(remove);
        return out;
    }
}
