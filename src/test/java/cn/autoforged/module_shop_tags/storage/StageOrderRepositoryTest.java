package cn.autoforged.module_shop_tags.storage;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 阶段顺序持久化。 */
class StageOrderRepositoryTest {

    private static StorageIO tempIo() throws Exception {
        Path dir = Files.createTempDirectory("ms-tags-stage-");
        return new StorageIO(dir);
    }

    @Test
    void saveAndReloadKeepsOrder() throws Exception {
        StorageIO io = tempIo();
        StageOrderRepository repository = new StageOrderRepository(io);
        assertTrue(repository.list().isEmpty());
        assertTrue(repository.setOrder(List.of(TagKey.of("stage", "wood"), TagKey.of("stage", "iron"))));
        repository.save();
        assertFalse(repository.isDirty());

        StageOrderRepository reloaded = new StageOrderRepository(io);
        reloaded.load();
        assertEquals(List.of(TagKey.of("stage", "wood"), TagKey.of("stage", "iron")), reloaded.list());
    }

    @Test
    void duplicatesAndBlanksIgnored() {
        StageOrderRepository repository;
        try {
            repository = new StageOrderRepository(tempIo());
        } catch (Exception exception) {
            throw new AssertionError(exception);
        }
        repository.setOrder(List.of(TagKey.of("stage", "a"), TagKey.of("stage", "a"),
                TagKey.of("stage", ""), TagKey.of("stage", "b")));
        assertEquals(List.of(TagKey.of("stage", "a"), TagKey.of("stage", "b")), repository.list());
        assertEquals(1L, repository.version());
        assertFalse(repository.setOrder(List.of(TagKey.of("stage", "a"), TagKey.of("stage", "b"))));
    }

    @Test
    void emptyFileMeansUnconfigured() throws Exception {
        StageOrderRepository repository = new StageOrderRepository(tempIo());
        repository.load();
        assertTrue(repository.list().isEmpty());
        assertTrue(repository.order().isEmpty());
    }
}
