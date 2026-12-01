package cn.autoforged.module_shop_tags.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

class MigrationsTest {

    @Test
    void readVersionDefaultsToZero() {
        assertEquals(0, Migrations.readVersion(new JsonObject()));
        JsonObject object = new JsonObject();
        object.addProperty("schemaVersion", 3);
        assertEquals(3, Migrations.readVersion(object));
    }

    @Test
    void migrateRunsStepsUpToCurrentVersion() {
        Migrations migrations = new Migrations(2);
        StringBuilder order = new StringBuilder();
        migrations.step(0, root -> {
            order.append("0");
            root.addProperty("step0", true);
        });
        migrations.step(1, root -> {
            order.append("1");
            root.addProperty("step1", true);
        });
        JsonObject root = new JsonObject();
        assertTrue(migrations.migrate(root));
        assertEquals("01", order.toString());
        assertEquals(2, Migrations.readVersion(root));
        assertTrue(root.get("step1").getAsBoolean());
    }

    @Test
    void newerSchemaIsRejected() {
        Migrations migrations = new Migrations(1);
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 5);
        assertFalse(migrations.migrate(root));
    }
}
