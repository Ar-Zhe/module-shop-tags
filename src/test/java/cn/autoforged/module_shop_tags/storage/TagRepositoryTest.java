package cn.autoforged.module_shop_tags.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.autoforged.module_shop_tags.core.model.TagDefinition;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import cn.autoforged.module_shop_tags.core.model.TagSourceType;
import cn.autoforged.module_shop_tags.core.model.TagGroups;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TagRepositoryTest {

    @TempDir
    Path dir;

    @Test
    void defaultsContainSevenGroupsAndNoTags() {
        TagRepository repository = new TagRepository(new StorageIO(this.dir));
        repository.load();
        assertEquals(7, repository.groups().size());
        assertEquals(TagGroups.defaults().size(), repository.groups().size());
        assertTrue(repository.tags().isEmpty());
        assertFalse(repository.isDirty());
    }

    @Test
    void putAndRemoveToggleDirtyFlag() {
        TagRepository repository = new TagRepository(new StorageIO(this.dir));
        TagDefinition definition = TagDefinition.create(TagKey.of("custom", "vip"), TagSourceType.CUSTOM, 1);
        repository.put(definition);
        assertTrue(repository.isDirty());
        assertTrue(repository.tag(definition.key()).isPresent());
        assertTrue(repository.remove(definition.key()));
        assertFalse(repository.remove(definition.key()));
    }

    @Test
    void saveThenReloadKeepsDefinitions() {
        StorageIO io = new StorageIO(this.dir);
        TagRepository repository = new TagRepository(io);
        TagDefinition definition = TagDefinition.create(TagKey.of("stage", "hard"), TagSourceType.STAGE, 2);
        definition.setDisplayName("高难阶段");
        definition.setEnabled(false);
        repository.put(definition);
        repository.save();
        assertFalse(repository.isDirty());

        TagRepository reloaded = new TagRepository(io);
        reloaded.load();
        TagDefinition loaded = reloaded.tag(definition.key()).orElseThrow();
        assertEquals("高难阶段", loaded.displayName());
        assertEquals(TagGroups.STAGE, loaded.groupId());
        assertFalse(loaded.enabled());
    }

    @Test
    void cleanRepositoryDoesNotWriteFile() {
        StorageIO io = new StorageIO(this.dir);
        TagRepository repository = new TagRepository(io);
        repository.save();
        assertFalse(Files.exists(repository.file()));
    }

    @Test
    void corruptFileFallsBackToDefaultsAndBlocksOverwrite() throws Exception {
        StorageIO io = new StorageIO(this.dir);
        Path file = io.resolve(TagRepository.FILE_NAME);
        Files.createDirectories(this.dir);
        Files.writeString(file, "not json at all");
        TagRepository repository = new TagRepository(io);
        repository.load();
        assertEquals(7, repository.groups().size());
        assertTrue(io.isWriteBlocked(file));
        repository.put(TagDefinition.create(TagKey.of("custom", "x"), TagSourceType.CUSTOM, 0));
        repository.save();
        assertEquals("not json at all", Files.readString(file));
    }
}
