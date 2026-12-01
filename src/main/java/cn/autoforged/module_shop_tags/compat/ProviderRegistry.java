package cn.autoforged.module_shop_tags.compat;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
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

    /** 汇总某玩家在各来源上的标签。 */
    public static Collection<TagKey> enumerateAll(ServerPlayer player) {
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
        return out;
    }

    /** 汇总某物品在物品维度来源上的标签。 */
    public static Collection<TagKey> enumerateItem(ServerPlayer player, ItemStack stack) {
        Set<TagKey> out = new LinkedHashSet<>();
        if (stack == null || stack.isEmpty()) {
            return out;
        }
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
        register(new PlayerNbtProvider());
        register(new LuckPermsProvider());
        register(new FtbLibraryStageProvider());
        register(new KubeJsStageProvider());
        register(new KubeJsPersistentDataProvider());
        register(new FtbQuestsProvider());
        register(new ItemComponentProvider());
    }

    /** 测试用：清空注册表。 */
    static void clearForTests() {
        PROVIDERS.clear();
        FAILED.clear();
    }

    private static void warnOnce(String sourceId, Throwable throwable) {
        if (FAILED.add(sourceId)) {
            LOGGER.warn("标签来源 {} 调用失败，已跳过（后续同样错误不再刷屏）：{}", sourceId, throwable.toString());
        }
    }
}
