package cn.autoforged.module_shop_tags.storage;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 配置文件的 schemaVersion 链式升级。
 *
 * <p>每个文件把 {@code schemaVersion} 写进 JSON；读到低版本时按注册的迁移逐级升到当前版本，
 * 迁移只做结构变换，不负责写盘（写盘由调用方在本轮成功读取后统一完成）。</p>
 */
public final class Migrations {

    /** 当前 schema 版本。 */
    public static final int CURRENT_VERSION = 1;

    /** 一级迁移：把 {@code from} 版本的数据升到 {@code from + 1}。 */
    @FunctionalInterface
    public interface Step {
        void apply(JsonObject root);
    }

    private final int currentVersion;
    private final List<Step> steps = new ArrayList<>();

    public Migrations(int currentVersion) {
        this.currentVersion = currentVersion;
    }

    public static Migrations current() {
        Migrations migrations = new Migrations(CURRENT_VERSION);
        // 版本 1 是初始结构，没有历史版本需要迁移。后续版本在此注册步骤（下标 0 即 0 → 1）。
        return migrations;
    }

    public int currentVersion() {
        return currentVersion;
    }

    /** 读取文件里的 schemaVersion，缺失按 0 处理。 */
    public static int readVersion(JsonObject root) {
        JsonElement element = root.get("schemaVersion");
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            return 0;
        }
        return element.getAsInt();
    }

    /**
     * 把 {@code root} 升到当前版本；版本高于当前时返回 {@code false}（调用方应按"看不懂就不覆盖"处理）。
     */
    public boolean migrate(JsonObject root) {
        int version = readVersion(root);
        if (version > currentVersion) {
            return false;
        }
        while (version < currentVersion) {
            int index = version;
            if (index < steps.size()) {
                steps.get(index).apply(root);
            }
            version++;
        }
        root.addProperty("schemaVersion", currentVersion);
        return true;
    }

    /** 注册一级迁移步骤（按 from 版本升序，只允许追加）。 */
    public Migrations step(int fromVersion, Step step) {
        if (fromVersion < 0 || fromVersion >= currentVersion) {
            throw new IllegalArgumentException("迁移起点非法：" + fromVersion);
        }
        while (steps.size() <= fromVersion) {
            steps.add(json -> {
            });
        }
        steps.set(fromVersion, step);
        steps.sort(Comparator.comparingInt(ignored -> 0));
        return this;
    }
}
