package cn.autoforged.module_shop_tags.storage;

import cn.autoforged.module_shop_tags.core.facts.ProfessionRule;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 职业映射：手工指派 + 通用规则共用一份文件。 */
class ProfessionMapRepositoryTest {

    private static StorageIO tempIo() throws Exception {
        return new StorageIO(Files.createTempDirectory("ms-tags-prof-"));
    }

    private static ProfessionRule rule(String id, String source, String selector, String profession) {
        return new ProfessionRule(id, true, 5, source, selector, ProfessionRule.Match.EQUALS, profession);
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

    @Test
    void rulesSurviveRoundTripAndKeepPlayers() throws Exception {
        StorageIO io = tempIo();
        ProfessionMapRepository repository = new ProfessionMapRepository(io);
        UUID id = UUID.randomUUID();
        repository.setProfession(id, "hunter");
        assertTrue(repository.setRules(List.of(
                new ProfessionRule("p1", true, 7, "entity_tag", "class:warrior",
                        ProfessionRule.Match.EQUALS, "warrior"))));
        repository.save();

        ProfessionMapRepository reloaded = new ProfessionMapRepository(io);
        reloaded.load();
        assertEquals(1, reloaded.rules().size());
        ProfessionRule loaded = reloaded.rules().get(0);
        assertEquals("p1", loaded.id());
        assertEquals(7, loaded.priority());
        assertEquals(ProfessionRule.Match.EQUALS, loaded.match());
        assertEquals("warrior", loaded.profession());
        assertEquals("hunter", reloaded.profession(id).orElseThrow());
    }

    @Test
    void invalidRulesAreQuarantinedOnLoad() throws Exception {
        StorageIO io = tempIo();
        io.writeText(io.resolve(ProfessionMapRepository.FILE_NAME), """
                {"schemaVersion":1,"players":{},"rules":[
                  {"id":"ok","enabled":true,"priority":1,"source":"entity_tag","selector":"a","match":"prefix","profession":"warrior"},
                  {"id":"","enabled":true,"priority":1,"source":"entity_tag","selector":"a","match":"equals","profession":"mage"},
                  {"id":"bad-match","enabled":true,"priority":1,"source":"entity_tag","selector":"a","match":"wildcard","profession":"mage"},
                  {"id":"no-selector","enabled":true,"priority":1,"source":"entity_tag","selector":"","match":"equals","profession":"mage"}
                ]}""");
        ProfessionMapRepository repository = new ProfessionMapRepository(io);
        repository.load();
        assertEquals(1, repository.rules().size());
        assertEquals("ok", repository.rules().get(0).id());
    }

    @Test
    void setRulesDedupesAndBumpsVersion() throws Exception {
        ProfessionMapRepository repository = new ProfessionMapRepository(tempIo());
        long start = repository.version();
        assertTrue(repository.setRules(List.of(
                rule("a", "entity_tag", "x", "warrior"),
                rule("a", "entity_tag", "y", "mage"))));
        assertEquals(1, repository.rules().size());
        assertEquals("warrior", repository.rules().get(0).profession());
        assertTrue(repository.version() > start);
        long after = repository.version();
        assertFalse(repository.setRules(repository.rules()));
        assertEquals(after, repository.version());
    }
}
