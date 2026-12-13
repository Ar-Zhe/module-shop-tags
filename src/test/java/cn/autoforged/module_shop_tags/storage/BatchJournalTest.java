package cn.autoforged.module_shop_tags.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.autoforged.module_shop_tags.core.batch.ShopScopeRef;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 事务日志：准备前像、提交点与崩溃恢复。 */
class BatchJournalTest {

    private static final String OLD = "{\"schemaVersion\":1,\"bindings\":{\"e-a\":{\"tags\":[\"stage:iron\"]}}}";
    private static final String NEW = "{\"schemaVersion\":1,\"bindings\":{\"e-a\":{\"tags\":[\"stage:gold\"]}}}";

    @Test
    void prepareCopiesPreImage(@TempDir Path dir) throws IOException {
        StorageIO io = new StorageIO(dir);
        Files.writeString(io.resolve(BindingRepository.FILE_NAME), OLD);
        UUID tx = UUID.randomUUID();
        String backup = new BatchJournal().prepare(io, tx, ShopScopeRef.MALL, "req-1");
        assertEquals(BindingRepository.FILE_NAME + ".bak." + tx, backup);
        assertEquals(OLD, Files.readString(io.resolve(backup)));
        assertTrue(Files.readString(io.resolve(BatchJournal.JOURNAL_FILE)).contains(BatchJournal.PREPARED));
    }

    @Test
    void recoverRollsBackPreparedTransaction(@TempDir Path dir) throws IOException {
        StorageIO io = new StorageIO(dir);
        Files.writeString(io.resolve(BindingRepository.FILE_NAME), OLD);
        BindingRepository repository = new BindingRepository(io);
        repository.load();
        new BatchJournal().prepare(io, UUID.randomUUID(), ShopScopeRef.MALL, "req-1");
        // 模拟「写盘成功但提交日志之前断电」：文件已经是新内容，日志仍停在 prepared。
        Files.writeString(io.resolve(BindingRepository.FILE_NAME), NEW);

        int recovered = new BatchJournal().recover(io, repository);

        assertEquals(1, recovered);
        assertEquals(OLD, Files.readString(io.resolve(BindingRepository.FILE_NAME)));
        assertTrue(repository.tagsOf("e-a").toString().contains("stage:iron"));
    }

    @Test
    void committedTransactionIsNotRolledBack(@TempDir Path dir) throws IOException {
        StorageIO io = new StorageIO(dir);
        Files.writeString(io.resolve(BindingRepository.FILE_NAME), OLD);
        BindingRepository repository = new BindingRepository(io);
        repository.load();
        BatchJournal journal = new BatchJournal();
        UUID tx = UUID.randomUUID();
        String backup = journal.prepare(io, tx, ShopScopeRef.MALL, "req-1");
        Files.writeString(io.resolve(BindingRepository.FILE_NAME), NEW);
        journal.mark(io, tx, BatchJournal.COMMITTED, ShopScopeRef.MALL, "req-1", backup);

        assertEquals(0, journal.recover(io, repository));
        assertEquals(NEW, Files.readString(io.resolve(BindingRepository.FILE_NAME)));
    }

    @Test
    void preparedWithoutPreImageDeletesPartialFile(@TempDir Path dir) throws IOException {
        StorageIO io = new StorageIO(dir);
        BindingRepository repository = new BindingRepository(io);
        repository.load();
        new BatchJournal().prepare(io, UUID.randomUUID(), ShopScopeRef.MALL, "req-1");
        Files.writeString(io.resolve(BindingRepository.FILE_NAME), NEW);

        assertEquals(1, new BatchJournal().recover(io, repository));
        assertFalse(Files.exists(io.resolve(BindingRepository.FILE_NAME)));
    }

    @Test
    void malformedJournalLinesAreSkipped(@TempDir Path dir) throws IOException {
        StorageIO io = new StorageIO(dir);
        Files.writeString(io.resolve(BindingRepository.FILE_NAME), OLD);
        Files.writeString(io.resolve(BatchJournal.JOURNAL_FILE),
                "not-json" + System.lineSeparator() + "{\"tx\":\"x\",\"state\":\"prepared\""
                        + System.lineSeparator());
        BindingRepository repository = new BindingRepository(io);
        repository.load();
        assertEquals(0, new BatchJournal().recover(io, repository));
        assertEquals(OLD, Files.readString(io.resolve(BindingRepository.FILE_NAME)));
    }
}
