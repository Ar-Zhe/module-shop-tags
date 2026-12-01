package cn.autoforged.module_shop_tags.compat;

import java.util.Set;
import java.util.TreeSet;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.Tag;

/**
 * 把 NBT 展开成"标签原始 ID"的通用工具，供玩家 NBT 与 KubeJS 持久数据共用。
 *
 * <p>约定（管理员按这些形态建标签）：布尔 true 记为 {@code path}；数字与字符串记为
 * {@code path=value}；非空列表/其余叶子只记 {@code path}。递归深度上限 {@link #MAX_DEPTH}，
 * 空节点与深层嵌套一律跳过，避免恶意/异常数据拖垮判定。</p>
 */
public final class NbtFlattener {

    /** 递归深度上限。 */
    public static final int MAX_DEPTH = 8;
    /** 字符串值的最大保留长度，超出截断。 */
    public static final int MAX_VALUE = 64;

    private NbtFlattener() {
    }

    /** 展开一个复合标签；{@code prefix} 用于指定顶层前缀（一般传空串）。 */
    public static void flatten(CompoundTag tag, String prefix, Set<String> out) {
        flatten(tag, prefix == null ? "" : prefix, 0, out);
    }

    private static void flatten(CompoundTag tag, String prefix, int depth, Set<String> out) {
        if (tag == null || out == null || depth >= MAX_DEPTH || tag.isEmpty()) {
            return;
        }
        for (String key : new TreeSet<>(tag.getAllKeys())) {
            if (key == null || key.isBlank()) {
                continue;
            }
            Tag value = tag.get(key);
            if (value == null) {
                continue;
            }
            String path = prefix.isEmpty() ? key : prefix + "." + key;
            switch (value.getId()) {
                case Tag.TAG_COMPOUND -> flatten(tag.getCompound(key), path, depth + 1, out);
                case Tag.TAG_BYTE -> {
                    if (tag.getBoolean(key)) {
                        out.add(path);
                    }
                }
                case Tag.TAG_SHORT, Tag.TAG_INT, Tag.TAG_LONG, Tag.TAG_FLOAT, Tag.TAG_DOUBLE ->
                        out.add(path + "=" + ((NumericTag) value).getAsNumber());
                case Tag.TAG_STRING -> {
                    String text = tag.getString(key);
                    if (!text.isBlank()) {
                        out.add(path + "=" + shorten(text));
                    }
                }
                case Tag.TAG_LIST -> {
                    ListTag list = (ListTag) value;
                    if (!list.isEmpty()) {
                        out.add(path);
                    }
                }
                default -> {
                    // 其余类型（byte[]/int[]/long[] 等）不作为标签，避免无意义的巨量组合。
                }
            }
        }
    }

    private static String shorten(String text) {
        String trimmed = text.trim();
        return trimmed.length() <= MAX_VALUE ? trimmed : trimmed.substring(0, MAX_VALUE);
    }
}
