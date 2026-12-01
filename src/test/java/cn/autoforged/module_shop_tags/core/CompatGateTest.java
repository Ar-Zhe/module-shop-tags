package cn.autoforged.module_shop_tags.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CompatGateTest {

    @Test
    void enabledWhenVersionCheckPasses() {
        assertEquals(CompatGate.State.ENABLED, CompatGate.evaluate(() -> true));
        assertTrue(CompatGate.check(() -> true).enabled());
    }

    @Test
    void disabledWhenVersionTooOld() {
        assertEquals(CompatGate.State.COMPAT_DISABLED, CompatGate.evaluate(() -> false));
        CompatGate.Result result = CompatGate.check(() -> false);
        assertFalse(result.enabled());
        assertTrue(result.detail().contains("1.6.0"));
    }

    @Test
    void anyThrowableDisablesCompat() {
        CompatGate.Result result = CompatGate.check(() -> {
            throw new LinkageError("主模组不在");
        });
        assertFalse(result.enabled());
        assertTrue(result.detail().contains("LinkageError"));
        assertEquals(CompatGate.State.COMPAT_DISABLED, CompatGate.evaluate(() -> {
            throw new IllegalStateException("boom");
        }));
    }
}
