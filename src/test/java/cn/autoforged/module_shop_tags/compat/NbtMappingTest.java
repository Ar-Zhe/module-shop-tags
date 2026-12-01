package cn.autoforged.module_shop_tags.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

class NbtMappingTest {

    private static CompoundTag data() {
        CompoundTag root = new CompoundTag();
        root.putString("profession", "warrior");
        root.putBoolean("vip", true);
        root.putInt("level", 42);
        ListTag list = new ListTag();
        list.add(StringTag.valueOf("alpha"));
        list.add(StringTag.valueOf("beta"));
        root.put("ranks", list);
        CompoundTag nested = new CompoundTag();
        nested.putString("job", "farmer");
        root.put("data", nested);
        return root;
    }

    @Test
    void stringRule() {
        assertTrue(new NbtMapping("profession", NbtMapping.Type.STRING, "warrior", "profession_warrior").matches(data()));
        assertTrue(new NbtMapping("profession", NbtMapping.Type.STRING, "", "any").matches(data()));
        assertFalse(new NbtMapping("profession", NbtMapping.Type.STRING, "mage", "t").matches(data()));
        assertTrue(new NbtMapping("data.job", NbtMapping.Type.STRING, "farmer", "t").matches(data()));
    }

    @Test
    void booleanRule() {
        assertTrue(new NbtMapping("vip", NbtMapping.Type.BOOLEAN, "", "vip").matches(data()));
        assertFalse(new NbtMapping("vip", NbtMapping.Type.BOOLEAN, "false", "vip").matches(data()));
        assertFalse(new NbtMapping("missing", NbtMapping.Type.BOOLEAN, "", "vip").matches(data()));
    }

    @Test
    void numberRule() {
        assertTrue(new NbtMapping("level", NbtMapping.Type.NUMBER, "", "lvl").matches(data()));
        assertTrue(new NbtMapping("level", NbtMapping.Type.NUMBER, "42", "lvl").matches(data()));
        assertFalse(new NbtMapping("level", NbtMapping.Type.NUMBER, "41", "lvl").matches(data()));
    }

    @Test
    void stringListRule() {
        assertTrue(new NbtMapping("ranks", NbtMapping.Type.STRING_LIST, "beta", "rank_beta").matches(data()));
        assertTrue(new NbtMapping("ranks", NbtMapping.Type.STRING_LIST, "", "any_rank").matches(data()));
        assertFalse(new NbtMapping("ranks", NbtMapping.Type.STRING_LIST, "gamma", "t").matches(data()));
    }

    @Test
    void noScanNoWrite() {
        CompoundTag root = data();
        assertFalse(new NbtMapping("unknown.path", NbtMapping.Type.STRING, "", "t").matches(root));
        assertEquals(5, root.size());
    }

    @Test
    void jsonRoundTripSkipsInvalid() {
        JsonObject object = new JsonObject();
        object.addProperty("path", "profession");
        object.addProperty("type", "string");
        object.addProperty("match", "warrior");
        object.addProperty("tag", "profession_warrior");
        NbtMapping parsed = NbtMapping.parse(object);
        assertNotNull(parsed);
        assertEquals("warrior", parsed.match());
        assertTrue(parsed.toJson().has("match"));

        JsonObject missingTag = new JsonObject();
        missingTag.addProperty("path", "profession");
        assertNull(NbtMapping.parse(missingTag));
        assertEquals(1, NbtMapping.parseAll(JsonParser.parseString("[" + object + "]").getAsJsonArray()).size());
        assertEquals(List.of("profession_warrior"),
                List.copyOf(NbtMapping.evaluateAll(data(), List.of(parsed))));
        assertEquals(Tag.TAG_STRING, data().getTagType("profession"));
    }
}
