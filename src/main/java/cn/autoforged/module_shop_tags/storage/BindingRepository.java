package cn.autoforged.module_shop_tags.storage;

import cn.autoforged.module_shop_tags.core.batch.BatchStore;
import cn.autoforged.module_shop_tags.core.access.DisplayStrategy;
import cn.autoforged.module_shop_tags.core.batch.ShopScopeRef;
import cn.autoforged.module_shop_tags.core.expr.ConditionNode;
import cn.autoforged.module_shop_tags.storage.codec.ConditionCodec;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 商品-标签关联存储：{@code config/moduleshop_tags/bindings.json}。
 *
 * <p>以商品 {@code entryId} 为键，当前只保存标签集合；阶段 6 会在同一条目上追加
 * 条件（{@code ConditionNode}）、展示策略与锁定提示，因此条目结构保留为对象而不是数组。</p>
 *
 * <p>数据源失效或标签被禁用时<b>不清理</b>商品上的标签引用（需求 7.8/14.5）：
 * 本类不做任何标签有效性过滤，过滤只发生在展示与批改入口。</p>
 */
public final class BindingRepository implements BatchStore {

    public static final String FILE_NAME = "bindings.json";
    /** 最近一次成功写入前的完整文件（持久备份，供崩溃恢复与人工比对）。 */
    public static final String BACKUP_NAME = "bindings.json.bak";

    private static final Logger LOGGER = LoggerFactory.getLogger("module_shop_tags/storage");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Migrations MIGRATIONS = Migrations.current();

    /** 商品是否"存在且归属当前商店"的判定；阶段 4.11 起由目录索引提供。 */
    @FunctionalInterface
    public interface EntryScopeIndex {
        boolean contains(String entryId, ShopScopeRef scope);
    }

    /** 未接入目录索引时的宽松默认：只信任调用方给出的条目。 */
    public static final EntryScopeIndex ALL_SCOPES = (entryId, scope) -> true;

    private final StorageIO io;
    private final Path file;
    private final Map<String, Binding> bindings = new LinkedHashMap<>();

    /**
     * 该商品当前配置的「不满足条件时」策略；没有绑定时回退默认值。
     *
     * <p>批改页用它显示每件商品到底是「满足显现 / 不满足锁定 / 不满足隐藏」，
     * 让管理员在批量套用前能一眼分辨现状（需求 10.3/10.4/10.5 的可视化）。
     */
    public synchronized DisplayStrategy strategyOf(String entryId) {
        if (entryId == null) {
            return DisplayStrategy.DEFAULT;
        }
        Binding binding = this.bindings.get(entryId.trim());
        return binding == null ? DisplayStrategy.DEFAULT : binding.strategy();
    }
    private EntryScopeIndex scopeIndex = ALL_SCOPES;
    private boolean dirty;
    private long version;
    private final EnumMap<ShopScopeRef, Long> scopeVersions = new EnumMap<>(ShopScopeRef.class);

    public BindingRepository(StorageIO io) {
        this.io = io;
        this.file = io.resolve(FILE_NAME);
    }

    public Path file() {
        return this.file;
    }

    public void setScopeIndex(EntryScopeIndex index) {
        this.scopeIndex = index == null ? ALL_SCOPES : index;
    }

    /** 读取磁盘内容；文件缺失或损坏时保持空配置（损坏文件已被备份且阻止覆盖）。 */
    public synchronized void load() {
        this.bindings.clear();
        this.dirty = false;
        JsonObject root = this.io.read(this.file, text -> GSON.fromJson(text, JsonObject.class));
        if (root == null) {
            return;
        }
        if (!MIGRATIONS.migrate(root)) {
            LOGGER.error("bindings.json 的版本高于当前插件，已跳过读取：{}", this.file);
            return;
        }
        JsonElement element = root.get("bindings");
        if (element == null || !element.isJsonObject()) {
            return;
        }
        for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
            String entryId = entry.getKey() == null ? "" : entry.getKey().trim();
            if (entryId.isEmpty() || !entry.getValue().isJsonObject()) {
                continue;
            }
            Binding binding = new Binding();
            binding.read(entry.getValue().getAsJsonObject());
            if (!binding.isEmpty()) {
                this.bindings.put(entryId, binding);
            }
        }
    }

    /** 有改动时原子写盘；写失败抛 {@link IOException}，由事务层回滚。 */
    public synchronized void save() throws IOException {
        if (!this.dirty) {
            return;
        }
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", MIGRATIONS.currentVersion());
        JsonObject out = new JsonObject();
        for (Map.Entry<String, Binding> entry : this.bindings.entrySet()) {
            if (entry.getValue().isEmpty()) {
                continue;
            }
            out.add(entry.getKey(), entry.getValue().write());
        }
        root.add("bindings", out);
        String json = GSON.toJson(root);
        synchronized (this.io.writeLock()) {
            // 先留一份持久的前像：即使进程在写盘中途崩溃，也能从 .bak 恢复到最后一次成功状态。
            this.io.copyFile(this.file, this.io.resolve(BACKUP_NAME));
            this.io.writeText(this.file, json);
        }
        this.dirty = false;
    }

    public boolean isDirty() {
        return this.dirty;
    }

    /** 全局绑定版本号，任一绑定变化都会递增；供访问策略指纹使用。 */
    public synchronized long version() {
        return this.version;
    }

    /** 某商店的绑定版本号；未知作用域返回 0。 */
    public synchronized long version(ShopScopeRef scope) {
        return scope == null ? 0L : this.scopeVersions.getOrDefault(scope, 0L);
    }

    /** 写入方在改动某商店的绑定后调用，使该商店的玩家视图指纹失效。 */
    public synchronized void touch(ShopScopeRef scope) {
        this.version++;
        if (scope != null) {
            this.scopeVersions.merge(scope, 1L, Long::sum);
        }
    }

    /** 只读视图，供界面与命令展示。 */
    public synchronized Map<String, Binding> bindings() {
        // 快照：界面/命令遍历时不会被并发批改触发 ConcurrentModificationException。
        return Map.copyOf(this.bindings);
    }

    public synchronized Binding binding(String entryId) {
        return this.bindings.get(entryId == null ? "" : entryId);
    }

    /** 删除条目（阶段 6 的条件/策略清空后调用）。 */
    public synchronized void remove(String entryId) {
        if (this.bindings.remove(entryId) != null) {
            this.dirty = true;
            this.version++;
        }
    }

    /** 设置条件/策略/提示；条件为 {@code null} 表示清除绑定，条目其余部分为空时整条移除。 */
    public synchronized boolean setAccess(String entryId, ConditionNode condition, DisplayStrategy strategy, String lockReason) {
        String key = entryId == null ? "" : entryId.trim();
        if (key.isEmpty()) {
            return false;
        }
        Binding binding = this.bindings.computeIfAbsent(key, ignored -> new Binding());
        if (!binding.setAccess(condition, strategy, lockReason)) {
            return false;
        }
        this.dirty = true;
        this.version++;
        if (binding.isEmpty()) {
            this.bindings.remove(key);
        }
        return true;
    }

    @Override
    public synchronized Set<TagKey> tagsOf(String entryId) {
        Binding binding = this.bindings.get(entryId);
        return binding == null ? Set.of() : binding.tags();
    }

    @Override
    public synchronized void setTags(String entryId, Set<TagKey> tags) {
        String key = entryId == null ? "" : entryId.trim();
        if (key.isEmpty()) {
            return;
        }
        Binding binding = this.bindings.computeIfAbsent(key, ignored -> new Binding());
        if (binding.setTags(tags)) {
            this.dirty = true;
            this.version++;
        }
        if (binding.isEmpty()) {
            this.bindings.remove(key);
        }
    }

    @Override
    public synchronized boolean exists(String entryId, ShopScopeRef scope) {
        String key = entryId == null ? "" : entryId.trim();
        return !key.isEmpty() && scope != null && this.scopeIndex.contains(key, scope);
    }

    /** 单条商品的标签集合（阶段 6 之后还会带条件与展示策略）。 */
    public static final class Binding {

        private final Set<TagKey> tags = new LinkedHashSet<>();
        private ConditionNode condition;
        private DisplayStrategy strategy = DisplayStrategy.DEFAULT;
        private String lockReason = "";
        /** 条件无法解析/校验失败：保留原文回写，判定按不满足处理（不能静默变成无绑定）。 */
        private boolean invalid;
        private String invalidCondition = "";

        /** 转为纯逻辑内核的绑定对象（条件为空即无绑定）。 */
        public cn.autoforged.module_shop_tags.core.access.Binding access() {
            return new cn.autoforged.module_shop_tags.core.access.Binding(this.condition, this.strategy, this.lockReason, this.invalid);
        }

        public ConditionNode condition() {
            return this.condition;
        }

        public DisplayStrategy strategy() {
            return this.strategy;
        }

        public String lockReason() {
            return this.lockReason;
        }

        /** @return 是否发生变化 */
        public boolean setAccess(ConditionNode next, DisplayStrategy nextStrategy, String nextLockReason) {
            DisplayStrategy strategy = nextStrategy == null ? DisplayStrategy.DEFAULT : nextStrategy;
            String reason = nextLockReason == null ? "" : nextLockReason.trim();
            if (this.condition == next || (this.condition != null && this.condition.equals(next))) {
                if (this.strategy == strategy && this.lockReason.equals(reason)) {
                    return false;
                }
            }
            this.condition = next;
            this.strategy = strategy;
            this.lockReason = reason;
            this.invalid = false;
            this.invalidCondition = "";
            return true;
        }

        public Set<TagKey> tags() {
            return Collections.unmodifiableSet(this.tags);
        }

        /** @return 是否发生变化 */
        public boolean setTags(Set<TagKey> next) {
            Set<TagKey> copy = new LinkedHashSet<>();
            if (next != null) {
                for (TagKey tag : next) {
                    if (tag != null && !tag.isBlank()) {
                        copy.add(tag);
                    }
                }
            }
            if (copy.equals(this.tags)) {
                return false;
            }
            this.tags.clear();
            this.tags.addAll(copy);
            return true;
        }

        public boolean isEmpty() {
            return this.tags.isEmpty() && this.condition == null && !this.invalid;
        }

        /** 条件是否处于"配置损坏、已隔离"状态。 */
        public boolean invalid() {
            return this.invalid;
        }

        void read(JsonObject object) {
            JsonElement tagsElement = object.get("tags");
            if (tagsElement != null && tagsElement.isJsonArray()) {
                JsonArray array = tagsElement.getAsJsonArray();
                for (JsonElement element : array) {
                    if (!element.isJsonPrimitive()) {
                        continue;
                    }
                    TagKey key = TagKey.parse(element.getAsString());
                    if (key != null && !key.isBlank()) {
                        this.tags.add(key);
                    }
                }
            }
            JsonElement conditionElement = object.get("condition");
            if (conditionElement != null && conditionElement.isJsonPrimitive()) {
                String raw = conditionElement.getAsString();
                ConditionNode node = ConditionCodec.readValidated(raw);
                if (node == null) {
                    // 隔离为配置错误：保留原文并让判定按不满足处理，绝不退化成“无绑定放行”。
                    this.invalid = true;
                    this.invalidCondition = raw == null ? "" : raw.trim();
                    LOGGER.warn("bindings.json 中存在非法或超限的条件，已隔离为配置错误（不会放行）");
                } else {
                    this.condition = node;
                }
            }
            this.strategy = DisplayStrategy.byKeyOr(optString(object, "strategy"), DisplayStrategy.DEFAULT);
            this.lockReason = optString(object, "lockReason");
        }

        JsonObject write() {
            JsonObject object = new JsonObject();
            JsonArray array = new JsonArray();
            for (TagKey tag : this.tags) {
                array.add(tag.id());
            }
            object.add("tags", array);
            if (this.condition != null || this.invalid) {
                // 损坏条件按原样回写，管理员修复前不丢数据、不静默删除绑定。
                object.addProperty("condition", this.invalid ? this.invalidCondition : ConditionCodec.write(this.condition));
                object.addProperty("strategy", this.strategy.key());
                if (!this.lockReason.isBlank()) {
                    object.addProperty("lockReason", this.lockReason);
                }
            }
            return object;
        }
    }

    private static String optString(JsonObject object, String key) {
        JsonElement element = object.get(key);
        return element == null || !element.isJsonPrimitive() ? "" : element.getAsString().trim();
    }
}
