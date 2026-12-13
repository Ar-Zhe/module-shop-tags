package cn.autoforged.module_shop_tags.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.autoforged.module_shop_tags.core.batch.ShopScopeRef;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** bindings.json 的读写、存在性判定与损坏保护。 */
class BindingRepositoryTest {

    private static Set<TagKey> tags(String... ids) {
        Set<TagKey> out = new LinkedHashSet<>();
        for (String id : ids) {
            out.add(TagKey.parse(id));
        }
        return out;
    }

    @Test
    void saveThenReloadKeepsBindings(@TempDir Path dir) throws IOException {
        BindingRepository repository = new BindingRepository(new StorageIO(dir));
        repository.load();
        repository.setTags("e-a", tags("stage:iron", "permission:shop.vip"));
        assertTrue(repository.isDirty());
        repository.save();
        assertFalse(repository.isDirty());

        BindingRepository reloaded = new BindingRepository(new StorageIO(dir));
        reloaded.load();
        assertEquals(tags("stage:iron", "permission:shop.vip"), reloaded.tagsOf("e-a"));
    }

    @Test
    void emptyTagSetDropsTheEntry(@TempDir Path dir) throws IOException {
        BindingRepository repository = new BindingRepository(new StorageIO(dir));
        repository.load();
        repository.setTags("e-a", tags("stage:iron"));
        repository.setTags("e-a", Set.of());
        repository.save();
        BindingRepository reloaded = new BindingRepository(new StorageIO(dir));
        reloaded.load();
        assertEquals(Set.of(), reloaded.tagsOf("e-a"));
        assertNull(reloaded.binding("e-a"));
    }

    @Test
    void existsDelegatesToScopeIndex(@TempDir Path dir) {
        BindingRepository repository = new BindingRepository(new StorageIO(dir));
        repository.load();
        assertTrue(repository.exists("e-a", ShopScopeRef.MALL));
        repository.setScopeIndex((entryId, scope) -> scope == ShopScopeRef.MALL && entryId.startsWith("e-"));
        assertTrue(repository.exists("e-a", ShopScopeRef.MALL));
        assertFalse(repository.exists("e-a", ShopScopeRef.DAILY_SHOP));
        assertFalse(repository.exists("x-1", ShopScopeRef.MALL));
        assertFalse(repository.exists("", ShopScopeRef.MALL));
    }

    @Test
    void disabledOrOrphanedTagsAreKept(@TempDir Path dir) throws IOException {
        BindingRepository repository = new BindingRepository(new StorageIO(dir));
        repository.load();
        // 来源已卸载、标签已禁用都不影响存储层保留引用（需求 7.8）。
        repository.setTags("e-a", tags("kubejs:gone", "stage:disabled"));
        repository.save();
        BindingRepository reloaded = new BindingRepository(new StorageIO(dir));
        reloaded.load();
        assertEquals(tags("kubejs:gone", "stage:disabled"), reloaded.tagsOf("e-a"));
    }

    @Test
    void corruptFileFallsBackToEmptyAndStopsOverwrite(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(BindingRepository.FILE_NAME);
        Files.writeString(file, "{not json");
        BindingRepository repository = new BindingRepository(new StorageIO(dir));
        repository.load();
        assertEquals(Set.of(), repository.tagsOf("e-a"));
        try (var stream = Files.list(dir)) {
            assertTrue(stream.anyMatch(path -> path.getFileName().toString().contains(".corrupt.")));
        }
        repository.setTags("e-a", tags("stage:iron"));
        repository.save();
        assertEquals("{not json", Files.readString(file));
    }

    @Test
    void invalidConditionIsQuarantinedAndPreserved(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(BindingRepository.FILE_NAME);
        Files.writeString(file,
                "{\"schemaVersion\":1,\"bindings\":{\"e-a\":{\"tags\":[],\"condition\":\"not-a-condition\",\"strategy\":\"lock_if_unmet\"}}}");
        BindingRepository repository = new BindingRepository(new StorageIO(dir));
        repository.load();
        BindingRepository.Binding binding = repository.binding("e-a");
        assertFalse(binding == null);
        assertTrue(binding.invalid());
        assertTrue(binding.access().invalid());
        assertFalse(binding.isEmpty());

        // 再保存时原文必须保留，管理员修复前不丢数据、不静默删除。
        repository.setTags("e-b", tags("stage:iron"));
        repository.save();
        assertTrue(Files.readString(file).contains("not-a-condition"));

        BindingRepository reloaded = new BindingRepository(new StorageIO(dir));
        reloaded.load();
        assertTrue(reloaded.binding("e-a").invalid());

        // 写入合法条件后隔离状态解除。
        reloaded.setAccess("e-a", new cn.autoforged.module_shop_tags.core.expr.TagNode(TagKey.parse("stage:iron")),
                cn.autoforged.module_shop_tags.core.access.DisplayStrategy.LOCK_IF_UNMET, "");
        assertFalse(reloaded.binding("e-a").invalid());
    }

    @Test
    void entriesWithoutTagsAreIgnoredOnLoad(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve(BindingRepository.FILE_NAME),
                "{\"schemaVersion\":1,\"bindings\":{\"e-a\":{\"tags\":[]},\"e-b\":{\"tags\":[\"stage:iron\"]}}}");
        BindingRepository repository = new BindingRepository(new StorageIO(dir));
        repository.load();
        assertNull(repository.binding("e-a"));
        assertEquals(tags("stage:iron"), repository.tagsOf("e-b"));
    }
}
