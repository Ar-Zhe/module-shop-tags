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
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 阶段顺序存储：{@code config/moduleshop_tags/stage_order.json}。
 *
 * <p>顺序由管理员显式配置，<b>不按字母序推断</b>（需求 11.1）。空文件表示未配置，
 * 此时阶段继承不产生任何有效阶段。</p>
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
            if (key != null && !key.isBlank() && this.order.size() < MAX_STAGES) {
                this.order.add(key);
            }
        }
    }

    public List<TagKey> list() {
        return List.copyOf(this.order);
    }

    public StageOrder order() {
        return StageOrder.of(this.order);
    }

    /** @return 是否发生变化 */
    public boolean setOrder(List<TagKey> next) {
        List<TagKey> copy = new ArrayList<>();
        if (next != null) {
            for (TagKey key : next) {
                if (key != null && !key.isBlank() && copy.size() < MAX_STAGES && !copy.contains(key)) {
                    copy.add(key);
                }
            }
        }
        if (copy.equals(this.order)) {
            return false;
        }
        this.order.clear();
        this.order.addAll(copy);
        this.dirty = true;
        this.version++;
        return true;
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
        this.io.writeText(this.file, GSON.toJson(root));
        this.dirty = false;
    }

    public boolean isDirty() {
        return this.dirty;
    }
}
