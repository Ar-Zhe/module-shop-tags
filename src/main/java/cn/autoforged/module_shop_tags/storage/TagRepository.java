package cn.autoforged.module_shop_tags.storage;

import cn.autoforged.module_shop_tags.compat.NbtMapping;
import cn.autoforged.module_shop_tags.core.model.TagDefinition;
import cn.autoforged.module_shop_tags.core.model.TagGroup;
import cn.autoforged.module_shop_tags.core.model.TagGroups;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import cn.autoforged.module_shop_tags.core.model.TagSourceType;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 标签定义仓库，负责 {@code tags.json} 的读写。
 *
 * <p>文件里保存两部分：分组（含默认的 7 个中文分组）与标签定义。读取失败时沿用
 * {@link StorageIO} 的损坏保护：原文件备份、本次使用默认值、且不允许覆盖写。</p>
 */
public final class TagRepository {

    private static final Logger LOGGER = LoggerFactory.getLogger("module_shop_tags/storage");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    public static final String FILE_NAME = "tags.json";

    private final StorageIO io;
    private final Path file;
    private final Map<String, TagGroup> groups = new LinkedHashMap<>();
    private final Map<TagKey, TagDefinition> tags = new LinkedHashMap<>();
    private final Set<NbtMapping> nbtMappings = new LinkedHashSet<>();
    private volatile boolean dirty;
    /** 定义/分组变更版本，供玩家标签缓存判断是否需要重算自定义别名。 */
    private long revision;

    public TagRepository(StorageIO io) {
        this.io = io;
        this.file = io.resolve(FILE_NAME);
        this.resetToDefaults();
    }

    private void resetToDefaults() {
        this.groups.clear();
        for (TagGroup group : TagGroups.defaults()) {
            this.groups.put(group.id(), group);
        }
    }

    /** 从磁盘读取；文件不存在或损坏时保持默认分组。 */
    public synchronized void load() {
        JsonObject root = this.io.read(this.file, text -> JsonParser.parseString(text).getAsJsonObject());
        if (root == null) {
            this.resetToDefaults();
            return;
        }
        Migrations migrations = Migrations.current();
        if (!migrations.migrate(root)) {
            LOGGER.error("tags.json 的 schemaVersion 高于当前版本，本次忽略该文件");
            this.resetToDefaults();
            return;
        }
        this.resetToDefaults();
        this.tags.clear();
        this.nbtMappings.clear();
        if (root.has("nbtMappings") && root.get("nbtMappings").isJsonArray()) {
            this.nbtMappings.addAll(NbtMapping.parseAll(root.getAsJsonArray("nbtMappings")));
        }
        JsonArray groupArray = root.has("groups") && root.get("groups").isJsonArray()
                ? root.getAsJsonArray("groups") : new JsonArray();
        for (JsonElement element : groupArray) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject group = element.getAsJsonObject();
            String id = optString(group, "id", "");
            if (id.isBlank()) {
                continue;
            }
            this.groups.put(id, new TagGroup(id, optString(group, "displayName", id), optInt(group, "sortOrder", 99)));
        }
        JsonArray tagArray = root.has("tags") && root.get("tags").isJsonArray()
                ? root.getAsJsonArray("tags") : new JsonArray();
        for (JsonElement element : tagArray) {
            if (!element.isJsonObject()) {
                continue;
            }
            TagDefinition definition = readDefinition(element.getAsJsonObject());
            if (definition != null) {
                this.tags.put(definition.key(), definition);
            }
        }
        this.dirty = false;
        this.revision++;
    }

    private TagDefinition readDefinition(JsonObject object) {
        String source = optString(object, "source", TagSourceType.CUSTOM.id());
        String rawId = optString(object, "rawId", "");
        if (rawId.isBlank()) {
            return null;
        }
        TagKey key = TagKey.of(source, rawId);
        TagDefinition definition = TagDefinition.create(key, TagSourceType.byId(source), optInt(object, "sortOrder", 0));
        String displayName = optString(object, "displayName", "");
        if (!displayName.isBlank()) {
            definition.setDisplayName(displayName);
        }
        String groupId = optString(object, "groupId", "");
        if (!groupId.isBlank()) {
            definition.setGroupId(groupId);
        }
        definition.setEnabled(optBool(object, "enabled", true));
        int validityDays = Math.max(0, optInt(object, "validityDays", 0));
        long expiresAt = Math.max(0L, optLong(object, "expiresAt", 0L));
        definition.setValidity(validityDays, expiresAt);
        return definition;
    }

    /** 写盘；没有改动时直接返回；失败只记日志（供内部/命令使用）。 */
    public synchronized void save() {
        try {
            this.saveChecked();
        } catch (IOException exception) {
            LOGGER.error("写入 tags.json 失败", exception);
        }
    }

    /** 写盘并把失败抛给调用方，供管理端 CRUD 判定结果。 */
    public synchronized void saveChecked() throws IOException {
        if (!this.dirty) {
            return;
        }
        if (!this.dirty) {
            return;
        }
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", Migrations.CURRENT_VERSION);
        JsonArray groupArray = new JsonArray();
        for (TagGroup group : this.groups.values()) {
            JsonObject object = new JsonObject();
            object.addProperty("id", group.id());
            object.addProperty("displayName", group.displayName());
            object.addProperty("sortOrder", group.sortOrder());
            groupArray.add(object);
        }
        root.add("groups", groupArray);
        JsonArray tagArray = new JsonArray();
        for (TagDefinition definition : this.tags.values()) {
            JsonObject object = new JsonObject();
            object.addProperty("source", definition.key().source());
            object.addProperty("rawId", definition.key().rawId());
            object.addProperty("displayName", definition.displayName());
            object.addProperty("groupId", definition.groupId());
            object.addProperty("sortOrder", definition.sortOrder());
            object.addProperty("enabled", definition.enabled());
            if (definition.validityDays() > 0) {
                object.addProperty("validityDays", definition.validityDays());
                object.addProperty("expiresAt", definition.expiresAt());
            }
            tagArray.add(object);
        }
        root.add("tags", tagArray);
        if (!this.nbtMappings.isEmpty()) {
            JsonArray mappingArray = new JsonArray();
            for (NbtMapping mapping : this.nbtMappings) {
                mappingArray.add(mapping.toJson());
            }
            root.add("nbtMappings", mappingArray);
        }
        this.io.writeText(this.file, GSON.toJson(root));
        this.dirty = false;
    }

    public synchronized List<TagGroup> groups() {
        List<TagGroup> list = new ArrayList<>(this.groups.values());
        list.sort(null);
        return list;
    }

    public synchronized Collection<TagDefinition> tags() {
        return List.copyOf(this.tags.values());
    }

    public synchronized Optional<TagDefinition> tag(TagKey key) {
        return Optional.ofNullable(this.tags.get(key));
    }

    public synchronized List<TagDefinition> tagsInGroup(String groupId) {
        List<TagDefinition> list = new ArrayList<>();
        for (TagDefinition definition : this.tags.values()) {
            if (definition.groupId().equals(groupId)) {
                list.add(definition);
            }
        }
        list.sort(null);
        return list;
    }

    /** 新增或替换分组（id 由调用方校验）。 */
    public synchronized void putGroup(TagGroup group) {
        this.groups.put(group.id(), group);
        this.dirty = true;
        this.revision++;
    }

    /** 删除分组；内置分组或仍挂着标签的分组不允许删除。 */
    public synchronized boolean removeGroup(String groupId) {
        if (groupId == null || groupId.isBlank() || isBuiltinGroup(groupId) || !this.tagsInGroup(groupId).isEmpty()) {
            return false;
        }
        if (this.groups.remove(groupId) == null) {
            return false;
        }
        this.dirty = true;
        this.revision++;
        return true;
    }

    /** 是否为内置默认分组（不允许删除/改 id）。 */
    public static boolean isBuiltinGroup(String groupId) {
        for (TagGroup group : TagGroups.defaults()) {
            if (group.id().equals(groupId)) {
                return true;
            }
        }
        return false;
    }

    /** 新增或替换标签定义。 */
    public synchronized void put(TagDefinition definition) {
        this.tags.put(definition.key(), definition);
        this.dirty = true;
        this.revision++;
    }

    public synchronized boolean remove(TagKey key) {
        if (this.tags.remove(key) != null) {
            this.dirty = true;
            this.revision++;
            return true;
        }
        return false;
    }

    /** NBT 映射规则（只读快照）；没有配置时为空，来源不产任何 NBT 标签。 */
    public synchronized Set<NbtMapping> nbtMappings() {
        return Set.copyOf(this.nbtMappings);
    }

    /** 替换 NBT 映射规则；非法项（缺 path/tag）直接丢弃。 */
    public synchronized void setNbtMappings(Collection<NbtMapping> mappings) {
        this.nbtMappings.clear();
        if (mappings != null) {
            for (NbtMapping mapping : mappings) {
                if (mapping != null && mapping.valid()) {
                    this.nbtMappings.add(mapping);
                }
            }
        }
        this.dirty = true;
        this.revision++;
    }

    /** 定义/分组变更版本；只用于缓存失效，不持久化。 */
    public synchronized long revision() {
        return this.revision;
    }

    public synchronized boolean isDirty() {
        return this.dirty;
    }

    static String optString(JsonObject object, String name, String fallback) {
        JsonElement element = object.get(name);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            return fallback;
        }
        return element.getAsString();
    }

    static int optInt(JsonObject object, String name, int fallback) {
        JsonElement element = object.get(name);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            return fallback;
        }
        return element.getAsInt();
    }

    static long optLong(JsonObject object, String name, long fallback) {
        JsonElement element = object.get(name);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            return fallback;
        }
        return element.getAsLong();
    }

    static boolean optBool(JsonObject object, String name, boolean fallback) {
        JsonElement element = object.get(name);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            return fallback;
        }
        return element.getAsBoolean();
    }

    public Path file() {
        return this.file;
    }
}
