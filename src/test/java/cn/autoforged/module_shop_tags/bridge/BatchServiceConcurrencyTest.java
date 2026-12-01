package cn.autoforged.module_shop_tags.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.autoforged.module_shop_tags.core.batch.BatchOp;
import cn.autoforged.module_shop_tags.core.batch.BatchRequest;
import cn.autoforged.module_shop_tags.core.batch.ShopScopeRef;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import cn.autoforged.module_shop_tags.storage.BindingRepository;
import cn.autoforged.module_shop_tags.storage.StorageIO;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 并发写入：同一作用域的多笔批改不得丢标签、不得写坏审计或存档。 */
class BatchServiceConcurrencyTest {

    private static final UUID OPERATOR = UUID.fromString("00000000-0000-0000-0000-0000000000bb");

    private static TagKey tag(String id) {
        return TagKey.parse(id);
    }

    @Test
    void concurrentBatchesKeepAllTagsAndAuditLines(@TempDir Path dir) throws Exception {
        StorageIO io = new StorageIO(dir);
        BindingRepository repository = new BindingRepository(io);
        repository.load();
        BatchService service = new BatchService(io, repository);

        int count = 8;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String requestId = "req-" + i;
            Set<TagKey> tags = new LinkedHashSet<>();
            tags.add(tag("stage:s" + i));
            futures.add(pool.submit(() -> {
                start.await();
                service.apply(OPERATOR,
                        new BatchRequest(requestId, ShopScopeRef.MALL, BatchOp.ADD, tags, List.of("e-shared")),
                        key -> true);
                return null;
            }));
        }
        start.countDown();
        for (Future<?> future : futures) {
            future.get(30, TimeUnit.SECONDS);
        }
        pool.shutdownNow();

        Set<TagKey> expected = new LinkedHashSet<>();
        for (int i = 0; i < count; i++) {
            expected.add(tag("stage:s" + i));
        }
        assertEquals(expected, repository.tagsOf("e-shared"));
        List<String> audit = Files.readAllLines(dir.resolve(BatchService.AUDIT_FILE));
        assertEquals(count, audit.size());
        assertTrue(audit.stream().allMatch(line -> line.startsWith("{") && line.endsWith("}")));
    }

    @Test
    void concurrentApplyAndUndoDoNotCorruptFile(@TempDir Path dir) throws Exception {
        StorageIO io = new StorageIO(dir);
        BindingRepository repository = new BindingRepository(io);
        repository.load();
        BatchService service = new BatchService(io, repository);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        Future<?> apply = pool.submit(() -> {
            start.await();
            for (int i = 0; i < 6; i++) {
                Set<TagKey> tags = new LinkedHashSet<>();
                tags.add(tag("custom:t" + i));
                service.apply(OPERATOR,
                        new BatchRequest("a-" + i, ShopScopeRef.MALL, BatchOp.ADD, tags, List.of("e-1")),
                        key -> true);
            }
            return null;
        });
        Future<?> undo = pool.submit(() -> {
            start.await();
            for (int i = 0; i < 6; i++) {
                service.undoLast(OPERATOR, ShopScopeRef.MALL);
            }
            return null;
        });
        start.countDown();
        apply.get(30, TimeUnit.SECONDS);
        undo.get(30, TimeUnit.SECONDS);
        pool.shutdownNow();

        // 重载后仍可解析：原子写没有留下半截 JSON。
        BindingRepository reloaded = new BindingRepository(new StorageIO(dir));
        reloaded.load();
        assertEquals(reloaded.tagsOf("e-1").size(), repository.tagsOf("e-1").size());
    }
}
