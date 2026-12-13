package cn.autoforged.module_shop_tags.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.autoforged.module_shop_tags.core.model.TagDefinition;
import cn.autoforged.module_shop_tags.core.model.TagGroup;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import cn.autoforged.module_shop_tags.core.model.TagSourceType;
import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 分组增删与写盘错误传播（管理端 CRUD 的存储层）。 */
class TagRepositoryGroupsTest {

    @Test
    void putGroupPersistsAcrossReload(@TempDir Path dir) throws IOException {
        StorageIO io = new StorageIO(dir);
        TagRepository repository = new TagRepository(io);
        repository.load();
        repository.putGroup(new TagGroup("season", "赛季", 9));
        repository.saveChecked();

        TagRepository reloaded = new TagRepository(io);
        reloaded.load();
        assertTrue(reloaded.groups().stream().anyMatch(group -> "season".equals(group.id())
                && "赛季".equals(group.displayName()) && group.sortOrder() == 9));
    }

    @Test
    void builtinGroupCannotBeRemoved(@TempDir Path dir) {
        TagRepository repository = new TagRepository(new StorageIO(dir));
        assertFalse(repository.removeGroup("stage"));
        assertTrue(TagRepository.isBuiltinGroup("stage"));
        assertFalse(TagRepository.isBuiltinGroup("season"));
    }

    @Test
    void nonEmptyGroupCannotBeRemoved(@TempDir Path dir) {
        TagRepository repository = new TagRepository(new StorageIO(dir));
        repository.load();
        repository.putGroup(new TagGroup("season", "赛季", 9));
        TagKey key = TagKey.of("custom", "season_pass");
        TagDefinition definition = TagDefinition.create(key, TagSourceType.CUSTOM, 0);
        definition.setGroupId("season");
        repository.put(definition);

        assertFalse(repository.removeGroup("season"));
        repository.remove(key);
        assertTrue(repository.removeGroup("season"));
    }

    @Test
    void saveCheckedPropagatesWriteFailure(@TempDir Path dir) throws IOException {
        StorageIO io = new StorageIO(dir);
        // 让目标路径变成目录：原子替换会失败，异常必须抛给调用方而不是只记日志。
        io.resolve(TagRepository.FILE_NAME).toFile().mkdirs();
        TagRepository repository = new TagRepository(io);
        repository.putGroup(new TagGroup("season", "赛季", 9));
        assertThrows(IOException.class, repository::saveChecked);
    }
}
