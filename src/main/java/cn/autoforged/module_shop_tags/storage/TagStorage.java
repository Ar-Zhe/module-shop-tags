package cn.autoforged.module_shop_tags.storage;

import cn.autoforged.module_shop_tags.bridge.BatchService;
import cn.autoforged.module_shop_tags.bridge.CatalogScopeIndex;
import java.nio.file.Path;
import net.minecraftforge.fml.loading.FMLPaths;

/**
 * 配置目录与仓库的单例持有者。
 *
 * <p>目录固定为 {@code config/moduleshop_tags/}；首次访问时创建并载入 {@code tags.json}。</p>
 */
public final class TagStorage {

    private static final String DIR_NAME = "moduleshop_tags";
    private static volatile StorageIO io;
    private static volatile TagRepository repository;
    private static volatile BindingRepository bindings;
    private static volatile BatchService batchService;
    private static volatile StageOrderRepository stageOrder;
    private static volatile ProfessionMapRepository professions;
    private static volatile boolean catalogInstalled;

    private TagStorage() {
    }

    public static StorageIO io() {
        StorageIO local = io;
        if (local == null) {
            synchronized (TagStorage.class) {
                local = io;
                if (local == null) {
                    local = new StorageIO(FMLPaths.CONFIGDIR.get().resolve(DIR_NAME));
                    io = local;
                }
            }
        }
        return local;
    }

    public static TagRepository repository() {
        TagRepository local = repository;
        if (local == null) {
            synchronized (TagStorage.class) {
                local = repository;
                if (local == null) {
                    local = new TagRepository(io());
                    local.load();
                    repository = local;
                }
            }
        }
        return local;
    }

    /** 商品-标签关联（{@code bindings.json}）。 */
    public static BindingRepository bindings() {
        BindingRepository local = bindings;
        if (local == null) {
            synchronized (TagStorage.class) {
                local = bindings;
                if (local == null) {
                    local = new BindingRepository(io());
                    local.load();
                    // 上一次进程若在「准备」与「提交」之间中断，这里按未提交回滚，避免半提交状态被继续使用。
                    new BatchJournal().recover(io(), local);
                    bindings = local;
                }
            }
        }
        return local;
    }

    /** 批改事务服务（进程内单例，撤销栈随进程存活）。 */
    public static BatchService batchService() {
        BatchService local = batchService;
        if (local == null) {
            synchronized (TagStorage.class) {
                local = batchService;
                if (local == null) {
                    local = new BatchService(io(), bindings());
                    batchService = local;
                }
            }
        }
        return local;
    }

    /** 阶段顺序（{@code stage_order.json}）。 */
    public static StageOrderRepository stageOrder() {
        StageOrderRepository local = stageOrder;
        if (local == null) {
            synchronized (TagStorage.class) {
                local = stageOrder;
                if (local == null) {
                    local = new StageOrderRepository(io());
                    local.load();
                    stageOrder = local;
                }
            }
        }
        return local;
    }

    /** 职业映射（{@code profession_map.json}）。 */
    public static ProfessionMapRepository professions() {
        ProfessionMapRepository local = professions;
        if (local == null) {
            synchronized (TagStorage.class) {
                local = professions;
                if (local == null) {
                    local = new ProfessionMapRepository(io());
                    local.load();
                    professions = local;
                }
            }
        }
        return local;
    }

    /** 把目录索引接到关联存储上（幂等，只在服务端主线程调用）。 */
    public static synchronized void installCatalogIndex() {
        if (catalogInstalled) {
            return;
        }
        new CatalogScopeIndex().install(bindings());
        catalogInstalled = true;
    }

    /** 测试/重载用：丢弃缓存，下次访问重新读盘。 */
    public static synchronized void reload() {
        repository = null;
        bindings = null;
        batchService = null;
        stageOrder = null;
        professions = null;
        catalogInstalled = false;
    }

    /** 测试用：指向临时目录。 */
    public static synchronized void override(Path dir) {
        io = new StorageIO(dir);
        repository = null;
        bindings = null;
        batchService = null;
        stageOrder = null;
        professions = null;
        catalogInstalled = false;
    }
}
