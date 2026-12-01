package cn.autoforged.module_shop_tags.storage.codec;

import cn.autoforged.module_shop_tags.core.expr.AndNode;
import cn.autoforged.module_shop_tags.core.expr.ConditionNode;
import cn.autoforged.module_shop_tags.core.expr.NotNode;
import cn.autoforged.module_shop_tags.core.expr.OrNode;
import cn.autoforged.module_shop_tags.core.expr.TagNode;
import cn.autoforged.module_shop_tags.core.expr.ConditionValidator;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;

/**
 * 条件树的 JSON 编解码（需求 14.3 的存储格式）。
 *
 * <p>形态：{@code {"type":"tag","key":"stage:iron"}}、{@code {"type":"and","children":[...]}}、
 * {@code {"type":"or",...}}、{@code {"type":"not","child":{...}}}。读取时结构非法一律返回 {@code null}
 * 并保留原文件（不覆盖），由调用方决定是否提示。</p>
 */
public final class ConditionCodec {

    private ConditionCodec() {
    }

    public static JsonObject toJson(ConditionNode node) {
        JsonObject out = new JsonObject();
        if (node == null) {
            return out;
        }
        switch (node) {
            case TagNode tag -> {
                out.addProperty("type", "tag");
                out.addProperty("key", tag.key().id());
            }
            case NotNode not -> {
                out.addProperty("type", "not");
                out.add("child", toJson(not.child()));
            }
            case AndNode and -> {
                out.addProperty("type", "and");
                out.add("children", children(and.children()));
            }
            case OrNode or -> {
                out.addProperty("type", "or");
                out.add("children", children(or.children()));
            }
        }
        return out;
    }

    public static String write(ConditionNode node) {
        return toJson(node).toString();
    }

    private static JsonArray children(List<ConditionNode> list) {
        JsonArray array = new JsonArray();
        for (ConditionNode child : list) {
            array.add(toJson(child));
        }
        return array;
    }

    /** 解析 JSON 文本；空串返回 {@code null}（表示"无绑定"），非法结构也返回 {@code null}。 */
    public static ConditionNode parse(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return fromJson(JsonParser.parseString(json));
        } catch (RuntimeException exception) {
            return null;
        }
    }

    public static ConditionNode fromJson(JsonElement element) {
        if (element == null || !element.isJsonObject()) {
            return null;
        }
        JsonObject object = element.getAsJsonObject();
        String type = object.has("type") ? object.get("type").getAsString() : "";
        if (type.isEmpty() && object.has("key")) {
            type = "tag";
        }
        return switch (type) {
            case "tag" -> readTag(object);
            case "not" -> {
                ConditionNode child = fromJson(object.get("child"));
                yield child == null ? null : new NotNode(child);
            }
            case "and" -> readGroup(object, true);
            case "or" -> readGroup(object, false);
            default -> null;
        };
    }

    private static ConditionNode readTag(JsonObject object) {
        String text = object.has("key") ? object.get("key").getAsString() : "";
        TagKey key = TagKey.parse(text);
        return key == null ? null : new TagNode(key);
    }

    private static ConditionNode readGroup(JsonObject object, boolean and) {
        if (!object.has("children") || !object.get("children").isJsonArray()) {
            return null;
        }
        List<ConditionNode> children = new ArrayList<>();
        for (JsonElement child : object.getAsJsonArray("children")) {
            ConditionNode node = fromJson(child);
            if (node == null) {
                return null;
            }
            children.add(node);
        }
        return and ? new AndNode(children) : new OrNode(children);
    }

    /** 读取并校验：非法或超限都返回 {@code null}。 */
    public static ConditionNode readValidated(String json) {
        ConditionNode node = parse(json);
        if (node == null) {
            return null;
        }
        return ConditionValidator.validate(node).valid() ? node : null;
    }
}
