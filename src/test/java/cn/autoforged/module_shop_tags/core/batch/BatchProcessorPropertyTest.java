package cn.autoforged.module_shop_tags.core.batch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/**
 * 批改管线的属性测试（Property 1–4、13）。
 *
 * <p>每个用例注释里标注对应的需求，便于回溯验收矩阵。</p>
 */
class BatchProcessorPropertyTest {

    private static final List<String> KNOWN = List.of("e-a", "e-b", "e-c", "e-d");

    @Provide
    Arbitrary<Set<TagKey>> tagSets() {
        return Arbitraries.integers().between(0, 8).set().ofMaxSize(4)
                .map(ids -> ids.stream().map(i -> new TagKey("stage", "s" + i))
                        .collect(Collectors.toCollection(LinkedHashSet::new)));
    }

    @Provide
    Arbitrary<List<String>> entryIds() {
        return Arbitraries.of(KNOWN.toArray(new String[0])).list().ofMaxSize(8);
    }

    /** 混入任意比例的无效条目，用于验证失败明细与统计守恒。 */
    @Provide
    Arbitrary<List<String>> mixedEntryIds() {
        Arbitrary<String> ids = Arbitraries.oneOf(
                Arbitraries.of(KNOWN.toArray(new String[0])),
                Arbitraries.strings().withCharRange('a', 'e').ofMinLength(1).ofMaxLength(3).map(s -> "e-" + s));
        return ids.list().ofMaxSize(8);
    }

    private static InMemoryBatchStore storeWith(Set<TagKey> initial) {
        InMemoryBatchStore store = new InMemoryBatchStore();
        for (String id : KNOWN) {
            store.put(id, initial);
        }
        return store;
    }

    /** Property 1: 批改只影响被选中的商品。 */
    @Property(tries = 100)
    void property1_onlySelectedEntriesChange(@ForAll("entryIds") List<String> ids,
                                             @ForAll("tagSets") Set<TagKey> initial) {
        InMemoryBatchStore store = storeWith(initial);
        Map<String, Set<TagKey>> before = store.snapshot();
        BatchRequest request = new BatchRequest("p1", ShopScopeRef.MALL, BatchOp.ADD, Set.of(new TagKey("stage", "extra")), ids);
        BatchProcessor.apply(request, store, null);
        for (String id : before.keySet()) {
            if (!request.entryIds().contains(id)) {
                assertEquals(before.get(id), store.raw(id), "未选中的商品被改动：" + id);
            }
        }
    }

    /** Property 2: 增量添加是并集且不丢已有标签。 */
    @Property(tries = 100)
    void property2_addIsUnion(@ForAll("entryIds") List<String> ids,
                              @ForAll("tagSets") Set<TagKey> initial,
                              @ForAll("tagSets") Set<TagKey> added) {
        InMemoryBatchStore store = storeWith(initial);
        BatchRequest request = new BatchRequest("p2", ShopScopeRef.MALL, BatchOp.ADD, added, ids);
        BatchProcessor.apply(request, store, null);
        Set<TagKey> expected = new LinkedHashSet<>(initial);
        expected.addAll(added);
        for (String id : request.entryIds()) {
            assertEquals(expected, store.raw(id));
        }
    }

    /** Property 3: 移除只移除被选中的标签（含已禁用/已断源标签）。 */
    @Property(tries = 100)
    void property3_removeOnlyRemovesSelected(@ForAll("entryIds") List<String> ids,
                                             @ForAll("tagSets") Set<TagKey> initial,
                                             @ForAll("tagSets") Set<TagKey> removed) {
        InMemoryBatchStore store = storeWith(initial);
        BatchRequest request = new BatchRequest("p3", ShopScopeRef.MALL, BatchOp.REMOVE, removed, ids);
        BatchProcessor.apply(request, store, key -> false);
        Set<TagKey> expected = new LinkedHashSet<>(initial);
        expected.removeAll(removed);
        for (String id : request.entryIds()) {
            assertEquals(expected, store.raw(id));
        }
    }

    /** Property 4: 覆盖后集合等于所选集合。 */
    @Property(tries = 100)
    void property4_overwriteEqualsSelection(@ForAll("entryIds") List<String> ids,
                                            @ForAll("tagSets") Set<TagKey> initial,
                                            @ForAll("tagSets") Set<TagKey> selected) {
        InMemoryBatchStore store = storeWith(initial);
        BatchRequest request = new BatchRequest("p4", ShopScopeRef.MALL, BatchOp.OVERWRITE, selected, ids);
        BatchProcessor.apply(request, store, null);
        for (String id : request.entryIds()) {
            assertEquals(selected, store.raw(id));
        }
    }

    /** Property 13: 批改统计守恒且失败明细完整。 */
    @Property(tries = 100)
    void property13_statsAreConserved(@ForAll("mixedEntryIds") List<String> ids,
                                      @ForAll("tagSets") Set<TagKey> initial,
                                      @ForAll BatchOp op,
                                      @ForAll("tagSets") Set<TagKey> tags) {
        InMemoryBatchStore store = storeWith(initial);
        BatchRequest request = new BatchRequest("p13", ShopScopeRef.MALL, op, tags, ids);
        BatchResult result = BatchProcessor.apply(request, store, null);
        assertEquals(request.entryIds().size(), result.total());
        assertEquals(result.failed(), result.failures().size());
        for (ItemFailure failure : result.failures()) {
            assertTrue(request.entryIds().contains(failure.entryId()));
            assertTrue(failure.reasonCode() != null && !failure.reasonCode().isBlank());
        }
        // 未知条目的失败数恰好等于请求中不属于本商店的条目数。
        long unknown = request.entryIds().stream().filter(id -> !KNOWN.contains(id)).count();
        assertEquals(unknown, result.failed());
    }
}
