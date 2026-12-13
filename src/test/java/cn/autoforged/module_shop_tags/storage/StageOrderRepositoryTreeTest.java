package cn.autoforged.module_shop_tags.storage;

import cn.autoforged.module_shop_tags.core.inheritance.StageOrder;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 树形阶段图持久化与校验。 */
class StageOrderRepositoryTreeTest {

    private static StorageIO tempIo() throws Exception {
        Path dir = Files.createTempDirectory("ms-tags-tree-");
        return new StorageIO(dir);
    }

    @Test
    void treeRoundTripKeepsParents() throws Exception {
        StorageIO io = tempIo();
        TagKey root = TagKey.of("stage", "root");
        TagKey mage = TagKey.of("stage", "mage");
        TagKey priest = TagKey.of("stage", "priest");
        StageOrderRepository repository = new StageOrderRepository(io);
        assertTrue(repository.setTree(List.of(root, mage, priest), Map.of(mage, root, priest, mage)));
        repository.save();

        StageOrderRepository reloaded = new StageOrderRepository(io);
        reloaded.load();
        StageOrder order = reloaded.order();
        assertTrue(order.tree());
        assertEquals(List.of(root, mage, priest), order.ordered());
        assertEquals(root, order.parentOf(mage));
        assertEquals(mage, order.parentOf(priest));
        assertFalse(reloaded.isDirty());
    }

    @Test
    void missingParentAndCycleAreRejected() {
        TagKey a = TagKey.of("stage", "a");
        TagKey b = TagKey.of("stage", "b");
        assertEquals("invalid_parent",
                StageOrderRepository.validateTree(List.of(a), Map.of(a, b)));
        assertEquals("invalid_tree",
                StageOrderRepository.validateTree(List.of(a, b), Map.of(a, b, b, a)));
        assertEquals("", StageOrderRepository.validateTree(List.of(a, b), Map.of(b, a)));
    }

    @Test
    void setTreeRejectsInvalidGraph() {
        StageOrderRepository repository;
        try {
            repository = new StageOrderRepository(tempIo());
        } catch (Exception exception) {
            throw new AssertionError(exception);
        }
        TagKey a = TagKey.of("stage", "a");
        TagKey b = TagKey.of("stage", "b");
        assertThrows(IllegalArgumentException.class,
                () -> repository.setTree(List.of(a), Map.of(a, b)));
        assertThrows(IllegalArgumentException.class,
                () -> repository.setTree(List.of(a, b), Map.of(a, b, b, a)));
    }

    @Test
    void linearModeStillWorks() throws Exception {
        StorageIO io = tempIo();
        TagKey a = TagKey.of("stage", "a");
        TagKey b = TagKey.of("stage", "b");
        StageOrderRepository repository = new StageOrderRepository(io);
        repository.setOrder(List.of(a, b));
        repository.save();
        StageOrderRepository reloaded = new StageOrderRepository(io);
        reloaded.load();
        assertFalse(reloaded.order().tree());
        assertEquals(List.of(a, b), reloaded.order().ordered());
    }
}
