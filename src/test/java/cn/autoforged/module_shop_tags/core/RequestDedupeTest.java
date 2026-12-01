package cn.autoforged.module_shop_tags.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class RequestDedupeTest {

    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Test
    void sameRequestWithinWindowIsDuplicate() {
        RequestDedupe dedupe = new RequestDedupe();
        assertFalse(dedupe.duplicate(PLAYER, "snapshot:1", 1000L));
        assertTrue(dedupe.duplicate(PLAYER, "snapshot:1", 2000L));
        assertEquals(1, dedupe.size());
    }

    @Test
    void expiredRequestIsAcceptedAgain() {
        RequestDedupe dedupe = new RequestDedupe(1000L);
        assertFalse(dedupe.duplicate(PLAYER, "a", 0L));
        assertFalse(dedupe.duplicate(PLAYER, "a", 1001L));
    }

    @Test
    void differentPlayersAndRequestsAreIndependent() {
        RequestDedupe dedupe = new RequestDedupe();
        assertFalse(dedupe.duplicate(PLAYER, "a", 0L));
        assertFalse(dedupe.duplicate(PLAYER, "b", 0L));
        assertFalse(dedupe.duplicate(UUID.randomUUID(), "a", 0L));
        assertEquals(3, dedupe.size());
    }

    @Test
    void capacityStaysBounded() {
        RequestDedupe dedupe = new RequestDedupe();
        for (int i = 0; i < RequestDedupe.CAPACITY * 3; i++) {
            dedupe.duplicate(PLAYER, "req-" + i, i);
        }
        assertTrue(dedupe.size() <= RequestDedupe.CAPACITY);
    }
}
