package cn.autoforged.module_shop_tags.storage;

import cn.autoforged.module_shop_tags.core.inheritance.StageOrder;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 阶段图存储：{@code config/moduleshop_tags/stage_order.json}。
 *
 * <p>文件同时保存扁平顺序 {@code order}、父节点 {@code parents} 与模式 {@code tree}。
 * 旧文件只有 {@code order}，按线性前缀语义读取；新页面保存后写入树模式。</p>
 */
public final class StageOrderRepository {

    public static final String FILE_NAME = "stage_order.json";

    private static final Logger LOGGER = LoggerFactory.getLogger("module_shop_tags/storage");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Migrations MIGRATIONS = Migrations.current();
    private static final int MAX_STAGES = 64;

    private final StorageIO io;
    private final Path file;
    private final List<TagKey> order = new ArrayList<>();
    private final Map<TagKey, TagKey> parents = new LinkedHashMap<>();
    private boolean tree;
    private boolean dirty;
    private long version;

    public StageOrderRepository(StorageIO io) {
        this.io = io;
        this.file = io.resolve(FILE_NAME);
    }

    public Path file() {
        return this.file;
    }

    /** 版本号：每次内容变化自增，供玩家标签缓存判断失效。 */
    public long version() {
        return this.version;
    }

    public void load() {
        this.order.clear();
        this.parents.clear();
        this.tree = false;
        this.dirty = false;
        JsonObject root = this.io.read(this.file, text -> GSON.fromJson(text, JsonObject.class));
        if (root == null) {
            return;
        }
        if (!MIGRATIONS.migrate(root)) {
            LOGGER.error("stage_order.json 的版本高于当前插件，已跳过读取：{}", this.file);
            return;
        }
        JsonElement element = root.get("order");
        if (element == null || !element.isJsonArray()) {
            return;
        }
        for (JsonElement item : element.getAsJsonArray()) {
            if (!item.isJsonPrimitive()) {
                continue;
            }
            TagKey key = TagKey.parse(item.getAsString());
            if (key != null && !key.isBlank() && this.order.size() < MAX_STAGES && !this.order.contains(key)) {
                this.order.add(key);
            }
        }
        this.tree = root.has("tree") && root.get("tree").isJsonPrimitive() && root.get("tree").getAsBoolean();
        if (!this.tree) {
            return;
        }
        Map<TagKey, TagKey> loaded = new LinkedHashMap<>();
        JsonElement parentsElement = root.get("parents");
        if (parentsElement != null && parentsElement.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : parentsElement.getAsJsonObject().entrySet()) {
                TagKey child = TagKey.parse(entry.getKey());
                TagKey parent = entry.getValue().isJsonPrimitive() ? TagKey.parse(entry.getValue().getAsString()) : null;
                if (child != null && parent != null && !child.equals(parent)
                        && this.order.contains(child) && this.order.contains(parent)) {
                    loaded.put(child, parent);
                }
            }
        }
        // 文件损坏时不放大影响：只丢弃成环的边，保留其余树。
        for (TagKey key : new ArrayList<>(loaded.keySet())) {
            if (hasCycle(key, loaded)) {
                loaded.remove(key);
            }
        }
        this.parents.putAll(loaded);
    }

    public List<TagKey> list() {
        return List.copyOf(this.order);
    }

    public StageOrder order() {
        return new StageOrder(this.order, this.parents, this.tree);
    }

    /** @return 是否发生变化 */
    public boolean setOrder(List<TagKey> next) {
        List<TagKey> copy = normalize(next);
        if (copy.equals(this.order) && !this.tree && this.parents.isEmpty()) {
            return false;
        }
        this.order.clear();
        this.order.addAll(copy);
        this.parents.clear();
        this.tree = false;
        this.dirty = true;
        this.version++;
        return true;
    }

    /** 保存树形阶段图；父节点必须在 order 中且不能形成环。 */
    public boolean setTree(List<TagKey> next, Map<TagKey, TagKey> nextParents) {
        List<TagKey> copy = normalize(next);
        String error = validateTree(copy, nextParents);
        if (!error.isEmpty()) {
            throw new IllegalArgumentException(error);
        }
        Map<TagKey, TagKey> normalized = normalizeParents(copy, nextParents);
        if (copy.equals(this.order) && this.tree && normalized.equals(this.parents)) {
            return false;
        }
        this.order.clear();
        this.order.addAll(copy);
        this.parents.clear();
        this.parents.putAll(normalized);
        this.tree = true;
        this.dirty = true;
        this.version++;
        return true;
    }

    /** 校验阶段图；返回空串表示合法，否则返回错误码。 */
    public static String validateTree(List<TagKey> order, Map<TagKey, TagKey> parents) {
        List<TagKey> keys = normalize(order);
        if (parents != null) {
            for (Map.Entry<TagKey, TagKey> entry : parents.entrySet()) {
                TagKey child = entry.getKey();
                TagKey parent = entry.getValue();
                if (child == null || parent == null || !keys.contains(child) || !keys.contains(parent)
                        || child.equals(parent)) {
                    return "invalid_parent";
                }
            }
        }
        Map<TagKey, TagKey> normalized = normalizeParents(keys, parents);
        Set<TagKey> check = new HashSet<>();
        for (TagKey key : normalized.keySet()) {
            check.clear();
            TagKey current = key;
            while (current != null && normalized.containsKey(current)) {
                if (!check.add(current)) {
                    return "invalid_tree";
                }
                current = normalized.get(current);
            }
        }
        return "";
    }

    public void save() throws IOException {
        if (!this.dirty) {
            return;
        }
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", MIGRATIONS.currentVersion());
        JsonArray array = new JsonArray();
        for (TagKey key : this.order) {
            array.add(key.id());
        }
        root.add("order", array);
        root.addProperty("tree", this.tree);
        if (!this.parents.isEmpty()) {
            JsonObject parentObject = new JsonObject();
            for (Map.Entry<TagKey, TagKey> entry : this.parents.entrySet()) {
                parentObject.addProperty(entry.getKey().id(), entry.getValue().id());
            }
            root.add("parents", parentObject);
        }
        this.io.writeText(this.file, GSON.toJson(root));
        this.dirty = false;
    }

    public boolean isDirty() {
        return this.dirty;
    }

    private static List<TagKey> normalize(List<TagKey> next) {
        List<TagKey> copy = new ArrayList<>();
        if (next != null) {
            for (TagKey key : next) {
                if (key != null && !key.isBlank() && copy.size() < MAX_STAGES && !copy.contains(key)) {
                    copy.add(key);
                }
            }
        }
        return copy;
    }

    private static Map<TagKey, TagKey> normalizeParents(List<TagKey> keys, Map<TagKey, TagKey> next) {
        Map<TagKey, TagKey> copy = new LinkedHashMap<>();
        if (next != null) {
            for (Map.Entry<TagKey, TagKey> entry : next.entrySet()) {
                TagKey child = entry.getKey();
                TagKey parent = entry.getValue();
                if (child != null && parent != null && keys.contains(child) && keys.contains(parent)
                        && !child.equals(parent)) {
                    copy.put(child, parent);
                }
            }
        }
        return copy;
    }

    private static boolean hasCycle(TagKey start, Map<TagKey, TagKey> parents) {
        Set<TagKey> seen = new HashSet<>();
        TagKey current = start;
        while (current != null && parents.containsKey(current)) {
            if (!seen.add(current)) {
                return true;
            }
            current = parents.get(current);
        }
        return false;
    }
}
