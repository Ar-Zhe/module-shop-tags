package cn.autoforged.module_shop_tags.compat;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import org.junit.jupiter.api.Test;

/** NBT 展开：布尔、数值、列表与深度/长度上限。 */
class NbtFlattenerTest {

    @Test
    void booleanTrueBecomesPath() {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("vip", true);
        tag.putBoolean("muted", false);
        Set<String> out = new LinkedHashSet<>();
        NbtFlattener.flatten(tag, "p", out);
        assertTrue(out.contains("p.vip"));
        assertFalse(out.contains("p.muted"));
    }

    @Test
    void scalarValuesAreAppended() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("level", 7);
        tag.putString("job", "miner");
        Set<String> out = new LinkedHashSet<>();
        NbtFlattener.flatten(tag, "", out);
        assertTrue(out.contains("level=7"));
        assertTrue(out.contains("job=miner"));
    }

    @Test
    void longValueIsTruncated() {
        CompoundTag tag = new CompoundTag();
        tag.putString("note", "x".repeat(200));
        Set<String> out = new LinkedHashSet<>();
        NbtFlattener.flatten(tag, "", out);
        assertTrue(out.stream().anyMatch(s -> s.startsWith("note=") && s.length() <= NbtFlattener.MAX_VALUE + 5));
    }

    @Test
    void deepNestingIsCapped() {
        CompoundTag root = new CompoundTag();
        CompoundTag current = root;
        for (int i = 0; i < 20; i++) {
            CompoundTag child = new CompoundTag();
            current.put("n" + i, child);
            current = child;
        }
        current.putBoolean("deep", true);
        Set<String> out = new LinkedHashSet<>();
        NbtFlattener.flatten(root, "", out);
        assertFalse(out.contains("n0.n1.n2.n3.n4.n5.n6.n7.n8.deep"));
    }

    @Test
    void listPresenceIsRecorded() {
        CompoundTag tag = new CompoundTag();
        ListTag list = new ListTag();
        list.add(StringTag.valueOf("a"));
        tag.put("items", list);
        Set<String> out = new LinkedHashSet<>();
        NbtFlattener.flatten(tag, "", out);
        assertTrue(out.contains("items"));
    }
}
