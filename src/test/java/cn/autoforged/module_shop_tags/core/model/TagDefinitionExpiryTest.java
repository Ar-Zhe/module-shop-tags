package cn.autoforged.module_shop_tags.core.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TagDefinitionExpiryTest {

    private static final long DAY = 86_400_000L;

    @Test
    void blankValidityIsPermanent() {
        TagDefinition definition = TagDefinition.create(TagKey.of("custom", "vip"), TagSourceType.CUSTOM, 0);
        definition.setValidity(0, 123L);
        assertEquals(0, definition.validityDays());
        assertEquals(0L, definition.expiresAt());
        assertFalse(definition.expired(Long.MAX_VALUE));
        assertTrue(definition.usable(Long.MAX_VALUE));
    }

    @Test
    void timedTagExpiresAtServerTimestamp() {
        long now = 1_800_000_000_000L;
        TagDefinition definition = TagDefinition.create(TagKey.of("custom", "vip"), TagSourceType.CUSTOM, 0);
        definition.setValidity(3, now + 3 * DAY);
        assertEquals(3, definition.validityDays());
        assertFalse(definition.expired(now));
        assertTrue(definition.usable(now));
        assertTrue(definition.expired(now + 3 * DAY));
        assertFalse(definition.usable(now + 3 * DAY));
    }

    @Test
    void disabledTagIsNotUsableEvenBeforeExpiry() {
        TagDefinition definition = TagDefinition.create(TagKey.of("custom", "vip"), TagSourceType.CUSTOM, 0);
        definition.setValidity(5, 2_000_000_000_000L);
        definition.setEnabled(false);
        assertFalse(definition.expired(1_900_000_000_000L));
        assertFalse(definition.usable(1_900_000_000_000L));
    }
}
