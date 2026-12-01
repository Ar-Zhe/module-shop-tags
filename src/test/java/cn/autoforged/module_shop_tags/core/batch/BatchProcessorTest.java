package cn.autoforged.module_shop_tags.core.batch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** 批改核心语义（design B4）。 */
class BatchProcessorTest {

    private static TagKey tag(String raw) {
        return new TagKey("stage", raw);
    }

    private static Set<TagKey> tags(TagKey... keys) {
        return new LinkedHashSet<>(List.of(keys));
    }

    private static BatchRequest request(BatchOp op, Set<TagKey> tags, List<String> ids) {
        return new BatchRequest("req-1", ShopScopeRef.MALL, op, tags, ids);
    }

    @Test
    void addMergesAndKeepsExistingTags() {
        InMemoryBatchStore store = new InMemoryBatchStore();
        store.put("e-a", tags(tag("old")));
        BatchResult result = BatchProcessor.apply(
                request(BatchOp.ADD, tags(tag("new")), List.of("e-a")), store, key -> true);
        assertEquals(1, result.success());
        assertEquals(0, result.unchanged());
        assertEquals(0, result.failed());
        assertEquals(tags(tag("old"), tag("new")), store.raw("e-a"));
    }

    @Test
    void removeDeletesOnlyRequestedTagsEvenIfUnusable() {
        InMemoryBatchStore store = new InMemoryBatchStore();
        store.put("e-a", tags(tag("keep"), tag("gone")));
        BatchResult result = BatchProcessor.apply(
                request(BatchOp.REMOVE, tags(tag("gone")), List.of("e-a")), store, key -> false);
        assertEquals(1, result.success());
        assertEquals(tags(tag("keep")), store.raw("e-a"));
    }

    @Test
    void overwriteReplacesWholeSet() {
        InMemoryBatchStore store = new InMemoryBatchStore();
        store.put("e-a", tags(tag("old"), tag("older")));
        BatchResult result = BatchProcessor.apply(
                request(BatchOp.OVERWRITE, tags(tag("new")), List.of("e-a")), store, key -> true);
        assertEquals(1, result.success());
        assertEquals(tags(tag("new")), store.raw("e-a"));
    }

    @Test
    void missingEntryIsRecordedAndProcessingContinues() {
        InMemoryBatchStore store = new InMemoryBatchStore();
        store.put("e-a", tags(tag("old")));
        BatchResult result = BatchProcessor.apply(
                request(BatchOp.ADD, tags(tag("new")), List.of("e-missing", "e-a")), store, key -> true);
        assertEquals(1, result.success());
        assertEquals(1, result.failed());
        assertEquals("e-missing", result.failures().get(0).entryId());
        assertEquals(ItemFailure.MISSING_IN_SCOPE, result.failures().get(0).reasonCode());
        assertEquals(tags(tag("old"), tag("new")), store.raw("e-a"));
    }

    @Test
    void unchangedEntriesAreCountedWithoutWriting() {
        InMemoryBatchStore store = new InMemoryBatchStore();
        store.put("e-a", tags(tag("same")));
        BatchResult result = BatchProcessor.apply(
                request(BatchOp.ADD, tags(tag("same")), List.of("e-a")), store, key -> true);
        assertEquals(0, result.success());
        assertEquals(1, result.unchanged());
        assertEquals(tags(tag("same")), store.raw("e-a"));
    }

    @Test
    void unusableTagsAreSkippedForAddAndOverwrite() {
        InMemoryBatchStore store = new InMemoryBatchStore();
        store.put("e-a", tags(tag("old")));
        BatchResult add = BatchProcessor.apply(
                request(BatchOp.ADD, tags(tag("disabled")), List.of("e-a")), store, key -> false);
        assertEquals(1, add.unchanged());
        assertEquals(tags(tag("old")), store.raw("e-a"));

        BatchResult overwrite = BatchProcessor.apply(
                request(BatchOp.OVERWRITE, tags(tag("disabled")), List.of("e-a")), store, key -> false);
        assertEquals(1, overwrite.success());
        assertEquals(Set.of(), store.raw("e-a"));
    }

    @Test
    void duplicatesAreCollapsedAndRequestIsDefensive() {
        InMemoryBatchStore store = new InMemoryBatchStore();
        store.put("e-a", tags(tag("old")));
        Set<TagKey> mutable = new LinkedHashSet<>(List.of(tag("new")));
        BatchRequest request = new BatchRequest(" req ", ShopScopeRef.MALL, BatchOp.ADD, mutable,
                java.util.Arrays.asList("e-a", " e-a ", null, ""));
        mutable.clear();
        assertEquals(1, request.tags().size());
        assertEquals(List.of("e-a"), request.entryIds());
        BatchResult result = BatchProcessor.apply(request, store, null);
        assertEquals(1, result.success());
        assertEquals(tags(tag("old"), tag("new")), store.raw("e-a"));
    }

    @Test
    void previewMatchesApplyForEveryOperation() {
        Set<TagKey> before = tags(tag("old"), tag("keep"));
        Set<TagKey> requested = tags(tag("keep"), tag("fresh"));
        for (BatchOp op : BatchOp.values()) {
            InMemoryBatchStore store = new InMemoryBatchStore();
            store.put("e-a", before);
            BatchProcessor.apply(request(op, requested, List.of("e-a")), store, null);
            assertEquals(BatchProcessor.preview(before, op, requested, null), store.raw("e-a"), op.name());
        }
        assertTrue(BatchProcessor.preview(before, BatchOp.REMOVE, requested, null).contains(tag("old")));
    }
}
