package cn.autoforged.module_shop_tags.storage;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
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
        this.dirty = false;
        JsonObject root = this.io.read(this.file, text -> GSON.fromJson(text, JsonObject.class));
        if (root == null) {
            return;
        }
        if (!MIGRATIONS.migrate(root)) {
            LOGGER.error("profession_map.json 的版本高于当前插件，已跳过读取：{}", this.file);
            return;
        }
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
        this.io.writeText(this.file, GSON.toJson(root));
        this.dirty = false;
    }

    public boolean isDirty() {
        return this.dirty;
    }
}
