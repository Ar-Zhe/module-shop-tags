package cn.autoforged.module_shop_tags.core.facts;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Feature: module_shop_tags, 职业通用规则（需求 9.8 / 11.6）。 */
class ProfessionRuleMatcherTest {

    private static Map<String, Set<String>> raw(String source, String... values) {
        Map<String, Set<String>> map = new LinkedHashMap<>();
        map.put(source, new LinkedHashSet<>(List.of(values)));
        return map;
    }

    private static ProfessionRule rule(String id, boolean enabled, int priority, String source, String selector,
            ProfessionRule.Match match, String profession) {
        return new ProfessionRule(id, enabled, priority, source, selector, match, profession);
    }

    @Test
    void highestPriorityWins() {
        List<ProfessionRule> rules = List.of(
                rule("low", true, 1, "entity_tag", "class:", ProfessionRule.Match.PREFIX, "villager"),
                rule("high", true, 5, "entity_tag", "class:warrior", ProfessionRule.Match.EQUALS, "warrior"));
        ProfessionRuleMatcher.Result result = ProfessionRuleMatcher.match(rules, raw("entity_tag", "class:warrior"));
        assertEquals("warrior", result.profession());
        assertFalse(result.conflict());
        assertEquals(2, result.matched());
    }

    @Test
    void samePrioritySameProfessionIsNotConflict() {
        List<ProfessionRule> rules = List.of(
                rule("a", true, 3, "entity_tag", "warrior", ProfessionRule.Match.EQUALS, "warrior"),
                rule("b", true, 3, "permission", "group.warrior", ProfessionRule.Match.EQUALS, "warrior"));
        Map<String, Set<String>> facts = raw("entity_tag", "warrior");
        facts.put("permission", Set.of("group.warrior"));
        ProfessionRuleMatcher.Result result = ProfessionRuleMatcher.match(rules, facts);
        assertEquals("warrior", result.profession());
        assertFalse(result.conflict());
    }

    @Test
    void samePriorityDifferentProfessionIsConflict() {
        List<ProfessionRule> rules = List.of(
                rule("a", true, 3, "entity_tag", "warrior", ProfessionRule.Match.EQUALS, "warrior"),
                rule("b", true, 3, "permission", "group.mage", ProfessionRule.Match.EQUALS, "mage"));
        Map<String, Set<String>> facts = raw("entity_tag", "warrior");
        facts.put("permission", Set.of("group.mage"));
        ProfessionRuleMatcher.Result result = ProfessionRuleMatcher.match(rules, facts);
        assertNull(result.profession());
        assertTrue(result.conflict());
        assertTrue(result.value().isEmpty());
    }

    @Test
    void disabledRuleIsIgnored() {
        List<ProfessionRule> rules = List.of(
                rule("off", false, 9, "entity_tag", "warrior", ProfessionRule.Match.EQUALS, "warrior"));
        ProfessionRuleMatcher.Result result = ProfessionRuleMatcher.match(rules, raw("entity_tag", "warrior"));
        assertTrue(result.value().isEmpty());
        assertEquals(0, result.matched());
    }

    @Test
    void presentModeNeedsAnyFactFromSource() {
        List<ProfessionRule> rules = List.of(
                rule("p", true, 1, "quest", "-", ProfessionRule.Match.PRESENT, "adventurer"));
        assertTrue(ProfessionRuleMatcher.match(rules, raw("quest")).value().isEmpty());
        assertEquals("adventurer",
                ProfessionRuleMatcher.match(rules, raw("quest", "done:abc")).value().orElseThrow());
    }

    @Test
    void prefixAndContainsSelectors() {
        List<ProfessionRule> rules = List.of(
                rule("pre", true, 1, "player_nbt", "profession", ProfessionRule.Match.CONTAINS, "mage"));
        assertEquals("mage", ProfessionRuleMatcher.match(rules,
                raw("player_nbt", "profession=archmage")).value().orElseThrow());
    }

    @Test
    void manualOverrideBeatsRules() {
        List<ProfessionRule> rules = List.of(
                rule("r", true, 1, "entity_tag", "class:warrior", ProfessionRule.Match.EQUALS, "warrior"));
        Optional<String> value = ProfessionRuleMatcher.resolve(Optional.of("admin_picked"), rules,
                raw("entity_tag", "class:warrior"));
        assertEquals("admin_picked", value.orElseThrow());
    }

    @Test
    void blankOverrideFallsBackToRules() {
        List<ProfessionRule> rules = List.of(
                rule("r", true, 1, "entity_tag", "class:warrior", ProfessionRule.Match.EQUALS, "warrior"));
        assertEquals("warrior", ProfessionRuleMatcher.resolve(Optional.of("  "), rules,
                raw("entity_tag", "class:warrior")).orElseThrow());
    }

    @Test
    void conflictDoesNotFallBackToLowerPriority() {
        List<ProfessionRule> rules = List.of(
                rule("a", true, 9, "entity_tag", "warrior", ProfessionRule.Match.EQUALS, "warrior"),
                rule("b", true, 9, "permission", "group.mage", ProfessionRule.Match.EQUALS, "mage"),
                rule("c", true, 1, "entity_tag", "class:warrior", ProfessionRule.Match.EQUALS, "warrior"));
        Map<String, Set<String>> facts = raw("entity_tag", "warrior");
        facts.put("permission", Set.of("group.mage"));
        assertTrue(ProfessionRuleMatcher.match(rules, facts).value().isEmpty());
    }
}
