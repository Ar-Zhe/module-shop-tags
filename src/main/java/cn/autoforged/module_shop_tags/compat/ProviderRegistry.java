package cn.autoforged.module_shop_tags.compat;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 标签来源注册表。
 *
 * <p>逐个来源隔离：某个来源抛任何 {@link Throwable}（含 {@link LinkageError}）都只记日志并跳过，
 * 其余来源照常贡献标签；依赖缺失（{@link TagProvider#available()} 为 false）的来源不参与枚举。</p>
 */
public final class ProviderRegistry {

    private static final Logger LOGGER = LoggerFactory.getLogger("module_shop_tags/compat");
    private static final List<TagProvider> PROVIDERS = new CopyOnWriteArrayList<>();
    private static final Set<String> FAILED = new LinkedHashSet<>();
    private static final LongAdder PLAYER_SCANS = new LongAdder();
    private static final LongAdder ITEM_SCANS = new LongAdder();
    private static final LongAdder FAILURES = new LongAdder();
    private static final AtomicLong LAST_TAGS = new AtomicLong();
    private static final AtomicLong LAST_NANOS = new AtomicLong();

    private ProviderRegistry() {
    }

    /** 注册一个来源；sourceId 为空或重复时忽略后者。 */
    public static void register(TagProvider provider) {
        if (provider == null || provider.sourceId() == null || provider.sourceId().isBlank()) {
            return;
        }
        for (TagProvider existing : PROVIDERS) {
            if (existing.sourceId().equals(provider.sourceId())) {
                LOGGER.warn("标签来源 {} 已注册，忽略重复注册", provider.sourceId());
                return;
            }
        }
        PROVIDERS.add(provider);
    }

    /** 当前依赖就绪的来源。 */
    public static List<TagProvider> active() {
        List<TagProvider> list = new ArrayList<>();
        for (TagProvider provider : PROVIDERS) {
            try {
                if (provider.available()) {
                    list.add(provider);
                }
            } catch (Throwable throwable) {
                warnOnce(provider.sourceId(), throwable);
            }
        }
        return list;
    }

    /** 全部已注册来源（含依赖缺失的），供管理界面展示。 */
    public static List<TagProvider> all() {
        return List.copyOf(PROVIDERS);
    }

    /** 全量扫描计数桩（任务 8.8 / 7.13）：扫描次数、失败次数、最近一次耗时与标签数。 */
    public record ScanStats(long playerScans, long itemScans, long failures, long lastTags, long lastNanos,
            int providers, int failedProviders) {
    }

    public static ScanStats stats() {
        return new ScanStats(PLAYER_SCANS.sum(), ITEM_SCANS.sum(), FAILURES.sum(), LAST_TAGS.get(), LAST_NANOS.get(),
                PROVIDERS.size(), FAILED.size());
    }

    /** 重置计数；不清空来源注册。 */
    public static void resetStats() {
        PLAYER_SCANS.reset();
        ITEM_SCANS.reset();
        FAILURES.reset();
        LAST_TAGS.set(0L);
        LAST_NANOS.set(0L);
    }

    /** 汇总某玩家在各来源上的标签。 */
    public static Collection<TagKey> enumerateAll(ServerPlayer player) {
        long started = System.nanoTime();
        PLAYER_SCANS.increment();
        Set<TagKey> out = new LinkedHashSet<>();
        for (TagProvider provider : active()) {
            try {
                Collection<TagKey> keys = provider.enumerate(player);
                if (keys != null) {
                    for (TagKey key : keys) {
                        if (key != null && !key.isBlank()) {
                            out.add(key);
                        }
                    }
                }
            } catch (Throwable throwable) {
                warnOnce(provider.sourceId(), throwable);
            }
        }
        LAST_TAGS.set(out.size());
        LAST_NANOS.set(System.nanoTime() - started);
        return out;
    }

    /** 汇总某物品在物品维度来源上的标签。 */
    public static Collection<TagKey> enumerateItem(ServerPlayer player, ItemStack stack) {
        Set<TagKey> out = new LinkedHashSet<>();
        if (stack == null || stack.isEmpty()) {
            return out;
        }
        ITEM_SCANS.increment();
        for (TagProvider provider : active()) {
            try {
                Collection<TagKey> keys = provider.rawTagsOf(player, stack);
                if (keys != null) {
                    for (TagKey key : keys) {
                        if (key != null && !key.isBlank()) {
                            out.add(key);
                        }
                    }
                }
            } catch (Throwable throwable) {
                warnOnce(provider.sourceId(), throwable);
            }
        }
        return out;
    }

    /** 让每个来源把失效回调交给注册表；来源抛异常同样只记日志。 */
    public static void subscribeAll(Consumer<Runnable> sink) {
        for (TagProvider provider : active()) {
            try {
                provider.subscribe(sink);
            } catch (Throwable throwable) {
                warnOnce(provider.sourceId(), throwable);
            }
        }
    }

    /**
     * 注册全部内置来源（需求 7.9）。
     *
     * <p>第三方依赖一律走反射探测，不需要额外的 compileOnly 依赖；依赖缺失的来源
     * 会把 {@link TagProvider#available()} 报成 false，由 {@link #active()} 过滤掉。
     * 重复调用是安全的（{@link #register(TagProvider)} 按 sourceId 去重）。</p>
     */
    public static void discoverAndRegister() {
        register(new EntityTagProvider());
        // 自定义标签用同名实体标签作为零依赖授予入口（定义存在时才镜像，避免跨来源同名合并）。
        register(new CustomTagProvider());
        register(new PlayerNbtProvider());
        register(new LuckPermsProvider());
        register(new FtbLibraryStageProvider());
        register(new KubeJsStageProvider());
        register(new KubeJsPersistentDataProvider());
        register(new FtbQuestsProvider());
        register(new ItemComponentProvider());
    }

    /**
     * 某来源当前是否可用（依赖缺失或探测抛异常都为 false）。
     *
     * <p>{@code custom} 与 {@code profession} 是内部来源，没有对应适配器，视为可用。</p>
     */
    public static boolean isSourceAvailable(String sourceId) {
        if (sourceId == null || sourceId.isBlank()) {
            return false;
        }
        if ("custom".equals(sourceId) || "profession".equals(sourceId)) {
            return true;
        }
        for (TagProvider provider : PROVIDERS) {
            if (sourceId.equals(provider.sourceId())) {
                try {
                    return provider.available();
                } catch (Throwable throwable) {
                    warnOnce(sourceId, throwable);
                    return false;
                }
            }
        }
        return false;
    }

    /** 测试用：清空注册表。 */
    static void clearForTests() {
        PROVIDERS.clear();
        FAILED.clear();
    }

    private static void warnOnce(String sourceId, Throwable throwable) {
        FAILURES.increment();
        if (FAILED.add(sourceId)) {
            LOGGER.warn("标签来源 {} 调用失败，已跳过（后续同样错误不再刷屏）：{}", sourceId, throwable.toString());
        }
    }
}
