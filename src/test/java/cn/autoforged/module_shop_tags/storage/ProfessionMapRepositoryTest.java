package cn.autoforged.module_shop_tags.storage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 职业映射只保留当前值。 */
class ProfessionMapRepositoryTest {

    private static StorageIO tempIo() throws Exception {
        return new StorageIO(Files.createTempDirectory("ms-tags-prof-"));
    }

    @Test
    void switchOverwritesCurrentProfession() throws Exception {
        ProfessionMapRepository repository = new ProfessionMapRepository(tempIo());
        UUID id = UUID.randomUUID();
        assertTrue(repository.setProfession(id, "warrior"));
        assertTrue(repository.setProfession(id, "mage"));
        assertEquals("mage", repository.profession(id).orElseThrow());
        assertEquals(1, repository.professions().size());
    }

    @Test
    void saveAndReload() throws Exception {
        StorageIO io = tempIo();
        ProfessionMapRepository repository = new ProfessionMapRepository(io);
        UUID id = UUID.randomUUID();
        repository.setProfession(id, "hunter");
        repository.save();
        assertFalse(repository.isDirty());

        ProfessionMapRepository reloaded = new ProfessionMapRepository(io);
        reloaded.load();
        assertEquals("hunter", reloaded.profession(id).orElseThrow());
    }

    @Test
    void removeClearsEntry() throws Exception {
        ProfessionMapRepository repository = new ProfessionMapRepository(tempIo());
        UUID id = UUID.randomUUID();
        repository.setProfession(id, "warrior");
        assertTrue(repository.removeProfession(id));
        assertTrue(repository.profession(id).isEmpty());
        assertFalse(repository.removeProfession(id));
    }
}
