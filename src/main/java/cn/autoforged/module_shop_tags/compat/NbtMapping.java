package cn.autoforged.module_shop_tags.compat;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.Tag;

/**
 * 一条 NBT → 标签的映射规则（可配置，来自 {@code tags.json} 的 {@code nbtMappings}）。
 *
 * <p>只读取显式配置的路径，不做全量 NBT 扫描，也不修改任何数据。支持四种取值：</p>
 * <ul>
 *     <li>{@code string}：路径上是字符串；{@code match} 为空表示"存在即算"，否则相等（忽略大小写）</li>
 *     <li>{@code boolean}：路径上是布尔值且为 {@code true}（{@code match} 可为 {@code false} 反向匹配）</li>
 *     <li>{@code number}：路径上是数值；{@code match} 为空表示存在即算，否则按数值相等</li>
 *     <li>{@code string_list}：路径上是字符串列表；{@code match} 为空表示非空即算，否则包含匹配</li>
 * </ul>
 *
 * @param path  点分路径，如 {@code profession} 或 {@code data.job}
 * @param type  取值类型（见上）
 * @param match 期望值，可空
 * @param tag   命中后产出的标签原始 ID（来源固定 {@code player_nbt}）
 */
public record NbtMapping(String path, Type type, String match, String tag) {

    /** 取值类型。 */
    public enum Type {
        STRING("string"),
        BOOLEAN("boolean"),
        NUMBER("number"),
        STRING_LIST("string_list");

        private final String id;

        Type(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }

        public static Type byId(String id) {
            if (id != null) {
                for (Type type : values()) {
                    if (type.id.equalsIgnoreCase(id)) {
                        return type;
                    }
                }
            }
            return STRING;
        }
    }

    public NbtMapping {
        path = path == null ? "" : path.trim();
        match = match == null ? "" : match.trim();
        tag = tag == null ? "" : tag.trim();
        type = type == null ? Type.STRING : type;
    }

    public boolean valid() {
        return !path.isBlank() && !tag.isBlank();
    }

    /** 该玩家持久数据是否命中本规则；任何异常都按未命中处理。 */
    public boolean matches(CompoundTag root) {
        if (root == null || !valid()) {
            return false;
        }
        try {
            Tag value = navigate(root);
            if (value == null) {
                return false;
            }
            return switch (type) {
                case STRING -> value.getId() == Tag.TAG_STRING && matchString(value.getAsString());
                case BOOLEAN -> value.getId() == Tag.TAG_BYTE && matchBoolean(((NumericTag) value).getAsByte() != 0);
                case NUMBER -> isNumber(value) && matchNumber(value);
                case STRING_LIST -> value instanceof ListTag list && matchList(list);
            };
        } catch (Throwable throwable) {
            return false;
        }
    }

    private Tag navigate(CompoundTag root) {
        String[] parts = path.split("\\.");
        Tag current = root;
        for (String part : parts) {
            if (!(current instanceof CompoundTag compound) || part.isBlank()) {
                return null;
            }
            if (!compound.contains(part)) {
                return null;
            }
            current = compound.get(part);
        }
        return current;
    }

    private boolean matchString(String value) {
        return match.isEmpty() || value.equalsIgnoreCase(match);
    }

    private boolean matchBoolean(boolean value) {
        if (match.isEmpty()) {
            return value;
        }
        return value == Boolean.parseBoolean(match);
    }

    private boolean matchNumber(Tag value) {
        if (match.isEmpty()) {
            return true;
        }
        try {
            return Double.compare(((NumericTag) value).getAsDouble(), Double.parseDouble(match)) == 0;
        } catch (NumberFormatException exception) {
            return false;
        }
    }

    private boolean matchList(ListTag list) {
        if (match.isEmpty()) {
            return !list.isEmpty();
        }
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).getId() == Tag.TAG_STRING && list.getString(i).equalsIgnoreCase(match)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isNumber(Tag value) {
        return value.getId() == Tag.TAG_BYTE || value.getId() == Tag.TAG_SHORT
                || value.getId() == Tag.TAG_INT || value.getId() == Tag.TAG_LONG
                || value.getId() == Tag.TAG_FLOAT || value.getId() == Tag.TAG_DOUBLE;
    }

    /** 读取 JSON；字段缺失或非法返回 {@code null}，由调用方跳过并保留其余规则。 */
    public static NbtMapping parse(JsonObject object) {
        if (object == null) {
            return null;
        }
        String path = string(object, "path", "");
        String tag = string(object, "tag", "");
        if (path.isBlank() || tag.isBlank()) {
            return null;
        }
        return new NbtMapping(path, Type.byId(string(object, "type", Type.STRING.id())),
                string(object, "match", ""), tag);
    }

    public JsonObject toJson() {
        JsonObject object = new JsonObject();
        object.addProperty("path", path);
        object.addProperty("type", type.id().toLowerCase(Locale.ROOT));
        if (!match.isEmpty()) {
            object.addProperty("match", match);
        }
        object.addProperty("tag", tag);
        return object;
    }

    private static String string(JsonObject object, String name, String fallback) {
        JsonElement element = object.get(name);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            return fallback;
        }
        return element.getAsString();
    }

    /** 便捷：把规则集合转成命中标签名（用于测试与自检）。 */
    public static Set<String> evaluateAll(CompoundTag root, Iterable<NbtMapping> mappings) {
        Set<String> out = new LinkedHashSet<>();
        for (NbtMapping mapping : mappings) {
            if (mapping.matches(root)) {
                out.add(mapping.tag());
            }
        }
        return out;
    }

    /** 便捷：把 JSON 数组解析成规则表，非法项跳过。 */
    public static Set<NbtMapping> parseAll(JsonArray array) {
        Set<NbtMapping> out = new LinkedHashSet<>();
        if (array == null) {
            return out;
        }
        for (JsonElement element : array) {
            if (element != null && element.isJsonObject()) {
                NbtMapping mapping = parse(element.getAsJsonObject());
                if (mapping != null && mapping.valid()) {
                    out.add(mapping);
                }
            }
        }
        return out;
    }
}
