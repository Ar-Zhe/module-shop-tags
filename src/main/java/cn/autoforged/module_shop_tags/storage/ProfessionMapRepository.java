package cn.autoforged.module_shop_tags.storage;

import cn.autoforged.module_shop_tags.core.facts.ProfessionRule;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 职业映射：{@code config/moduleshop_tags/profession_map.json}。
 *
 * <p>只保存"玩家当前职业"这一个标量；切换职业就是覆盖本表，旧职业不会残留（需求 11.6）。</p>
 */
public final class ProfessionMapRepository {

    public static final String FILE_NAME = "profession_map.json";

    private static final Logger LOGGER = LoggerFactory.getLogger("module_shop_tags/storage");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Migrations MIGRATIONS = Migrations.current();
    private static final int MAX_ENTRIES = 4096;
    private static final int MAX_NAME = 64;

    private final StorageIO io;
    private final Path file;
    private final Map<UUID, String> professions = new LinkedHashMap<>();
    private final List<ProfessionRule> rules = new ArrayList<>();
    private boolean dirty;
    private long version;

    public ProfessionMapRepository(StorageIO io) {
        this.io = io;
        this.file = io.resolve(FILE_NAME);
    }

    public Path file() {
        return this.file;
    }

    public long version() {
        return this.version;
    }

    public void load() {
        this.professions.clear();
        this.rules.clear();
        this.dirty = false;
        JsonObject root = this.io.read(this.file, text -> GSON.fromJson(text, JsonObject.class));
        if (root == null) {
            return;
        }
        if (!MIGRATIONS.migrate(root)) {
            LOGGER.error("profession_map.json 的版本高于当前插件，已跳过读取：{}", this.file);
            return;
        }
        loadRules(root.get("rules"));
        JsonElement element = root.get("players");
        if (element == null || !element.isJsonObject()) {
            return;
        }
        for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
            if (this.professions.size() >= MAX_ENTRIES || !entry.getValue().isJsonPrimitive()) {
                continue;
            }
            try {
                UUID id = UUID.fromString(entry.getKey());
                String value = entry.getValue().getAsString().trim();
                if (!value.isEmpty() && value.length() <= MAX_NAME) {
                    this.professions.put(id, value);
                }
            } catch (IllegalArgumentException ignored) {
                LOGGER.debug("忽略非法玩家标识：{}", entry.getKey());
            }
        }
    }

    /**
     * 读取职业规则；非法规则逐条隔离并记录原因，不因一条坏规则拒绝整份配置（设计 D6）。
     *
     * <p>本文件仍是 {@code schemaVersion:1}：{@code rules} 是可选新增字段，旧版本读到时忽略，
     * 新版本读到没有 {@code rules} 的旧文件时规则为空，手工 {@code players} 指派照常生效。</p>
     */
    private void loadRules(JsonElement element) {
        if (element == null || !element.isJsonArray()) {
            return;
        }
        for (JsonElement item : element.getAsJsonArray()) {
            if (this.rules.size() >= ProfessionRule.MAX_RULES || !item.isJsonObject()) {
                break;
            }
            JsonObject object = item.getAsJsonObject();
            String id = readString(object, "id");
            String source = readString(object, "source");
            String selector = readString(object, "selector");
            String profession = readString(object, "profession");
            ProfessionRule.Match match = ProfessionRule.Match.parse(readString(object, "match"));
            int priority = 0;
            JsonElement priorityTag = object.get("priority");
            if (priorityTag != null && priorityTag.isJsonPrimitive() && priorityTag.getAsJsonPrimitive().isNumber()) {
                priority = priorityTag.getAsInt();
            }
            boolean enabled = !object.has("enabled") || object.get("enabled").getAsBoolean();
            ProfessionRule rule = new ProfessionRule(id, enabled, priority, source, selector, match, profession);
            if (!rule.valid()) {
                LOGGER.warn("忽略非法的职业规则（id={}，source={}，match={}）", id, source, match);
                continue;
            }
            if (findRule(rule.id()) != null) {
                LOGGER.warn("忽略重复的职业规则 id：{}", rule.id());
                continue;
            }
            this.rules.add(rule);
        }
    }

    private static String readString(JsonObject object, String key) {
        JsonElement element = object.get(key);
        if (element == null || !element.isJsonPrimitive()) {
            return null;
        }
        return element.getAsString();
    }

    private ProfessionRule findRule(String id) {
        for (ProfessionRule rule : this.rules) {
            if (rule.id().equals(id)) {
                return rule;
            }
        }
        return null;
    }

    /** 规则快照（只读）。 */
    public List<ProfessionRule> rules() {
        return List.copyOf(this.rules);
    }

    /** 整体替换规则表；按 id 去重、丢弃非法规则，返回是否发生变化。 */
    public boolean setRules(List<ProfessionRule> next) {
        List<ProfessionRule> cleaned = new ArrayList<>();
        if (next != null) {
            for (ProfessionRule rule : next) {
                if (rule == null || !rule.valid() || cleaned.size() >= ProfessionRule.MAX_RULES) {
                    continue;
                }
                if (cleaned.stream().anyMatch(existing -> existing.id().equals(rule.id()))) {
                    continue;
                }
                cleaned.add(rule);
            }
        }
        if (cleaned.equals(this.rules)) {
            return false;
        }
        this.rules.clear();
        this.rules.addAll(cleaned);
        this.dirty = true;
        this.version++;
        return true;
    }

    public Optional<String> profession(UUID playerId) {
        return Optional.ofNullable(this.professions.get(playerId));
    }

    /** @return 是否发生变化 */
    public boolean setProfession(UUID playerId, String profession) {
        if (playerId == null) {
            return false;
        }
        String value = profession == null ? "" : profession.trim();
        if (value.isEmpty()) {
            return removeProfession(playerId);
        }
        if (value.length() > MAX_NAME) {
            return false;
        }
        if (value.equals(this.professions.get(playerId))) {
            return false;
        }
        this.professions.put(playerId, value);
        this.dirty = true;
        this.version++;
        return true;
    }

    public boolean removeProfession(UUID playerId) {
        if (playerId != null && this.professions.remove(playerId) != null) {
            this.dirty = true;
            this.version++;
            return true;
        }
        return false;
    }

    public Map<UUID, String> professions() {
        return Map.copyOf(this.professions);
    }

    public void save() throws IOException {
        if (!this.dirty) {
            return;
        }
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", MIGRATIONS.currentVersion());
        JsonObject players = new JsonObject();
        for (Map.Entry<UUID, String> entry : this.professions.entrySet()) {
            players.addProperty(entry.getKey().toString(), entry.getValue());
        }
        root.add("players", players);
        JsonArray rulesArray = new JsonArray();
        for (ProfessionRule rule : this.rules) {
            JsonObject object = new JsonObject();
            object.addProperty("id", rule.id());
            object.addProperty("enabled", rule.enabled());
            object.addProperty("priority", rule.priority());
            object.addProperty("source", rule.source());
            object.addProperty("selector", rule.selector() == null ? "" : rule.selector());
            object.addProperty("match", rule.match().name().toLowerCase(java.util.Locale.ROOT));
            object.addProperty("profession", rule.profession());
            rulesArray.add(object);
        }
        root.add("rules", rulesArray);
        this.io.writeText(this.file, GSON.toJson(root));
        this.dirty = false;
    }

    public boolean isDirty() {
        return this.dirty;
    }
}
