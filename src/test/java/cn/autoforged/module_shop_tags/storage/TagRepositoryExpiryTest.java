package cn.autoforged.module_shop_tags.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cn.autoforged.module_shop_tags.core.model.TagDefinition;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import cn.autoforged.module_shop_tags.core.model.TagSourceType;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TagRepositoryExpiryTest {

    @TempDir
    Path dir;

    @Test
    void validityRoundTripsThroughTagsJson() throws Exception {
        TagRepository repository = new TagRepository(new StorageIO(this.dir));
        TagDefinition definition = TagDefinition.create(TagKey.of("custom", "vip"), TagSourceType.CUSTOM, 1);
        definition.setValidity(30, 1_900_000_000_000L);
        repository.put(definition);
        repository.saveChecked();

        TagRepository reloaded = new TagRepository(new StorageIO(this.dir));
        reloaded.load();
        TagDefinition loaded = reloaded.tag(definition.key()).orElseThrow();
        assertEquals(30, loaded.validityDays());
        assertEquals(1_900_000_000_000L, loaded.expiresAt());
    }
}
