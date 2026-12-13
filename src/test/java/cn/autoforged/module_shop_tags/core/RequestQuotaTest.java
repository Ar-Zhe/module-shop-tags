package cn.autoforged.module_shop_tags.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/** 每玩家请求配额：窗口、上限、用途隔离与记录有界。 */
class RequestQuotaTest {

    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Test
    void allowsUpToLimitThenRejects() {
        RequestQuota quota = new RequestQuota(3, 1000L);
        assertTrue(quota.allow(PLAYER, "write", 0L));
        assertTrue(quota.allow(PLAYER, "write", 10L));
        assertTrue(quota.allow(PLAYER, "write", 20L));
        assertFalse(quota.allow(PLAYER, "write", 30L));
        assertEquals(3, quota.used(PLAYER, "write"));
    }

    @Test
    void windowResetsAfterWindowMs() {
        RequestQuota quota = new RequestQuota(1, 1000L);
        assertTrue(quota.allow(PLAYER, "write", 0L));
        assertFalse(quota.allow(PLAYER, "write", 999L));
        assertTrue(quota.allow(PLAYER, "write", 1000L));
    }

    @Test
    void bucketsAndPlayersAreIndependent() {
        RequestQuota quota = new RequestQuota(1, 1000L);
        assertTrue(quota.allow(PLAYER, "write", 0L));
        assertTrue(quota.allow(PLAYER, "read", 0L));
        assertTrue(quota.allow(UUID.randomUUID(), "write", 0L));
        assertFalse(quota.allow(PLAYER, "write", 1L));
    }

    @Test
    void clockGoingBackwardsStartsNewWindow() {
        RequestQuota quota = new RequestQuota(1, 1000L);
        assertTrue(quota.allow(PLAYER, "write", 5000L));
        assertTrue(quota.allow(PLAYER, "write", 1000L));
    }

    @Test
    void recordsStayBounded() {
        RequestQuota quota = new RequestQuota(5, 1000L);
        for (int i = 0; i < RequestQuota.CAPACITY * 3; i++) {
            quota.allow(UUID.randomUUID(), "write", i);
        }
        assertTrue(quota.size() <= RequestQuota.CAPACITY);
    }
}
