package cn.autoforged.module_shop_tags.client;

import cn.autoforged.module_shop_tags.core.access.DisplayStrategy;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/** 条件绑定的客户端快照：最近读取的条目与最近一次写入结果。 */
public final class ClientBindingState {

    private static volatile String entryId = "";
    private static volatile String condition = "";
    private static volatile String strategy = DisplayStrategy.DEFAULT.key();
    private static volatile String lockReason = "";
    private static volatile String error = "";
    private static volatile int updated;
    private static volatile int failed;
    private static volatile List<String> failures = List.of();
    private static volatile long revision;

    private ClientBindingState() {
    }

    public static void apply(CompoundTag tag) {
        switch (tag.getString("kind")) {
            case "binding" -> {
                entryId = tag.getString("entryId");
                condition = tag.getString("condition");
                strategy = DisplayStrategy.byKeyOr(tag.getString("strategy"), DisplayStrategy.DEFAULT).key();
                lockReason = tag.getString("lockReason");
                error = "";
                revision++;
            }
            case "binding_result" -> {
                error = tag.getString("error");
                updated = tag.getInt("updated");
                failed = tag.getInt("failed");
                List<String> next = new ArrayList<>();
                ListTag list = tag.getList("failures", Tag.TAG_STRING);
                for (int i = 0; i < list.size(); i++) {
                    next.add(list.getString(i));
                }
                failures = List.copyOf(next);
                condition = tag.getString("condition");
                strategy = DisplayStrategy.byKeyOr(tag.getString("strategy"), DisplayStrategy.DEFAULT).key();
                revision++;
            }
            default -> {
            }
        }
    }

    public static String entryId() {
        return entryId;
    }

    public static String condition() {
        return condition;
    }

    public static String strategy() {
        return strategy;
    }

    public static String lockReason() {
        return lockReason;
    }

    public static String error() {
        return error;
    }

    public static int updated() {
        return updated;
    }

    public static int failed() {
        return failed;
    }

    public static List<String> failures() {
        return failures;
    }

    public static long revision() {
        return revision;
    }

    static void clear() {
        entryId = "";
        condition = "";
        strategy = DisplayStrategy.DEFAULT.key();
        lockReason = "";
        error = "";
        updated = 0;
        failed = 0;
        failures = List.of();
        revision++;
    }
}
