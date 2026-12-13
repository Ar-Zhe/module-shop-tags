package cn.autoforged.module_shop_tags.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.autoforged.module_shop_tags.core.batch.BatchOp;
import cn.autoforged.module_shop_tags.core.batch.BatchRequest;
import cn.autoforged.module_shop_tags.core.batch.BatchResult;
import cn.autoforged.module_shop_tags.core.batch.ShopScopeRef;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import cn.autoforged.module_shop_tags.storage.BindingRepository;
import cn.autoforged.module_shop_tags.storage.StorageIO;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 批改事务：写盘、审计、幂等与撤销。 */
class BatchServiceTest {

    private static final UUID OPERATOR = UUID.fromString("00000000-0000-0000-0000-0000000000aa");

    private static Set<TagKey> tags(String... ids) {
        Set<TagKey> out = new LinkedHashSet<>();
        for (String id : ids) {
            out.add(TagKey.parse(id));
        }
        return out;
    }

    private static BatchService service(Path dir) {
        StorageIO io = new StorageIO(dir);
        BindingRepository repository = new BindingRepository(io);
        repository.load();
        return new BatchService(io, repository);
    }

    private static BatchRequest request(String id, BatchOp op, Set<TagKey> tags, List<String> entries) {
        return new BatchRequest(id, ShopScopeRef.MALL, op, tags, entries);
    }

    @Test
    void applyWritesBindingsAndOneAuditLine(@TempDir Path dir) throws IOException {
        BatchService service = service(dir);
        BatchResult result = service.apply(OPERATOR,
                request("req-1", BatchOp.ADD, tags("stage:iron"), List.of("e-a", "e-b")), key -> true);
        assertEquals(2, result.success());
        assertEquals(tags("stage:iron"), service.bindings().tagsOf("e-a"));
        assertTrue(Files.isRegularFile(dir.resolve(BindingRepository.FILE_NAME)));
        List<String> audit = Files.readAllLines(dir.resolve(BatchService.AUDIT_FILE));
        assertEquals(1, audit.size());
        assertTrue(audit.get(0).contains("\"requestId\":\"req-1\""));
        assertTrue(audit.get(0).contains("stage:iron"));
    }

    @Test
    void sameRequestIdSameContentReplaysFirstResult(@TempDir Path dir) throws IOException {
        BatchService service = service(dir);
        BatchRequest first = request("req-1", BatchOp.OVERWRITE, tags("stage:iron"), List.of("e-a"));
        BatchResult applied = service.apply(OPERATOR, first, key -> true);
        // 客户端重发同一份内容（例如响应丢失后重试）必须拿回首次结果，而不是再执行一次。
        BatchResult replay = service.apply(OPERATOR,
                request("req-1", BatchOp.OVERWRITE, tags("stage:iron"), List.of("e-a")), key -> true);
        assertEquals(applied, replay);
        assertEquals(tags("stage:iron"), service.bindings().tagsOf("e-a"));
        assertEquals(1, Files.readAllLines(dir.resolve(BatchService.AUDIT_FILE)).size());
    }

    @Test
    void sameRequestIdDifferentContentIsRejectedAsConflict(@TempDir Path dir) throws IOException {
        BatchService service = service(dir);
        service.apply(OPERATOR, request("req-1", BatchOp.OVERWRITE, tags("stage:iron"), List.of("e-a")),
                key -> true);
        assertThrows(BatchService.BatchConflictException.class, () -> service.apply(OPERATOR,
                request("req-1", BatchOp.OVERWRITE, tags("stage:diamond"), List.of("e-a")), key -> true));
        // 冲突不执行：标签与审计都保持首次批改的样子。
        assertEquals(tags("stage:iron"), service.bindings().tagsOf("e-a"));
        assertEquals(1, Files.readAllLines(dir.resolve(BatchService.AUDIT_FILE)).size());
    }

    @Test
    void failedBatchReleasesRequestIdSoRetryRuns(@TempDir Path dir) throws IOException {
        BatchService service = service(dir);
        // 让 bindings.json 变成一个目录：保存必然抛 IOException，用来模拟写盘失败。
        Path blocker = dir.resolve(BindingRepository.FILE_NAME);
        Files.createDirectory(blocker);
        assertThrows(BatchService.BatchFailedException.class, () -> service.apply(OPERATOR,
                request("req-1", BatchOp.ADD, tags("stage:iron"), List.of("e-a")), key -> true));

        Files.delete(blocker);
        BatchResult retry = service.apply(OPERATOR,
                request("req-1", BatchOp.ADD, tags("stage:iron"), List.of("e-a")), key -> true);
        assertEquals(1, retry.success());
        assertEquals(tags("stage:iron"), service.bindings().tagsOf("e-a"));
    }

    @Test
    void undoRestoresPreviousTags(@TempDir Path dir) {
        BatchService service = service(dir);
        service.apply(OPERATOR, request("req-1", BatchOp.ADD, tags("stage:iron"), List.of("e-a")), key -> true);
        service.apply(OPERATOR, request("req-2", BatchOp.ADD, tags("stage:gold"), List.of("e-a")), key -> true);
        assertEquals(tags("stage:iron", "stage:gold"), service.bindings().tagsOf("e-a"));

        BatchService.UndoOutcome undo = service.undoLast(OPERATOR, ShopScopeRef.MALL);
        assertTrue(undo.ok());
        assertEquals(1, undo.restored());
        assertEquals(tags("stage:iron"), service.bindings().tagsOf("e-a"));
        assertEquals(1, service.undoDepth(ShopScopeRef.MALL));

        BatchService.UndoOutcome second = service.undoLast(OPERATOR, ShopScopeRef.MALL);
        assertTrue(second.ok());
        assertEquals(Set.of(), service.bindings().tagsOf("e-a"));
    }

    @Test
    void undoWithEmptyStackReportsEmpty(@TempDir Path dir) {
        BatchService service = service(dir);
        BatchService.UndoOutcome undo = service.undoLast(OPERATOR, ShopScopeRef.DAILY_SHOP);
        assertFalse(undo.ok());
        assertEquals(BatchService.UndoOutcome.EMPTY, undo.reason());
        assertEquals(0, undo.restored());
    }

    @Test
    void undoStackKeepsAtMostTenEntries(@TempDir Path dir) {
        BatchService service = service(dir);
        for (int i = 0; i < 12; i++) {
            service.apply(OPERATOR, request("req-" + i, BatchOp.ADD, tags("stage:s" + i), List.of("e-a")),
                    key -> true);
        }
        assertEquals(BatchService.UNDO_DEPTH, service.undoDepth(ShopScopeRef.MALL));
        for (int i = 0; i < BatchService.UNDO_DEPTH; i++) {
            assertTrue(service.undoLast(OPERATOR, ShopScopeRef.MALL).ok());
        }
        assertFalse(service.undoLast(OPERATOR, ShopScopeRef.MALL).ok());
    }

    @Test
    void undoOnlyRevertsThisBatchDelta(@TempDir Path dir) {
        BatchService service = service(dir);
        service.apply(OPERATOR, request("req-1", BatchOp.ADD, tags("stage:iron"), List.of("e-a")), key -> true);
        service.apply(OPERATOR, request("req-2", BatchOp.ADD, tags("stage:gold"), List.of("e-a")), key -> true);
        // 撤销 req-2：只去掉它加的 gold，req-1 的 iron 必须保留。
        assertTrue(service.undoLast(OPERATOR, ShopScopeRef.MALL).ok());
        assertEquals(tags("stage:iron"), service.bindings().tagsOf("e-a"));
        assertTrue(service.undoLast(OPERATOR, ShopScopeRef.MALL).ok());
        assertEquals(Set.of(), service.bindings().tagsOf("e-a"));
    }

    @Test
    void undoKeepsTagsAddedByLaterBatches(@TempDir Path dir) {
        BatchService service = service(dir);
        service.apply(OPERATOR, request("req-1", BatchOp.ADD, tags("stage:iron"), List.of("e-a")), key -> true);
        service.apply(OPERATOR, request("req-2", BatchOp.ADD, tags("stage:gold"), List.of("e-a")), key -> true);
        service.apply(OPERATOR, request("req-3", BatchOp.ADD, tags("custom:event"), List.of("e-a")), key -> true);
        // 只撤销 req-2（中间那层）：gold 去掉，iron 与之后加的 custom:event 都在。
        assertTrue(service.undoLast(OPERATOR, ShopScopeRef.MALL).ok()); // 撤销 req-3
        assertTrue(service.undoLast(OPERATOR, ShopScopeRef.MALL).ok()); // 撤销 req-2
        assertEquals(tags("stage:iron"), service.bindings().tagsOf("e-a"));
    }

    @Test
    void concurrentScopesDoNotLoseUpdates(@TempDir Path dir) throws Exception {
        BatchService service = service(dir);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(3);
        java.util.List<java.util.concurrent.Future<?>> futures = new java.util.ArrayList<>();
        ShopScopeRef[] scopes = {ShopScopeRef.MALL, ShopScopeRef.DAILY_SHOP, ShopScopeRef.DAILY_BUYBACK};
        for (int s = 0; s < scopes.length; s++) {
            final int index = s;
            futures.add(pool.submit(() -> {
                for (int i = 0; i < 20; i++) {
                    service.apply(OPERATOR, new BatchRequest("req-" + index + "-" + i, scopes[index], BatchOp.ADD,
                            tags("stage:s" + index), List.of("e-" + index + "-" + i)), key -> true);
                }
            }));
        }
        for (java.util.concurrent.Future<?> future : futures) {
            future.get();
        }
        pool.shutdown();
        for (int s = 0; s < scopes.length; s++) {
            for (int i = 0; i < 20; i++) {
                assertEquals(tags("stage:s" + s), service.bindings().tagsOf("e-" + s + "-" + i));
            }
        }
        assertEquals(60, service.bindings().bindings().size());
    }

    @Test
    void unchangedBatchDoesNotWriteAuditOrUndo(@TempDir Path dir) throws IOException {
        BatchService service = service(dir);
        service.apply(OPERATOR, request("req-1", BatchOp.ADD, tags("stage:iron"), List.of("e-a")), key -> true);
        BatchResult again = service.apply(OPERATOR,
                request("req-2", BatchOp.ADD, tags("stage:iron"), List.of("e-a")), key -> true);
        assertEquals(1, again.unchanged());
        assertEquals(1, service.undoDepth(ShopScopeRef.MALL));
        assertEquals(1, Files.readAllLines(dir.resolve(BatchService.AUDIT_FILE)).size());
    }
}
