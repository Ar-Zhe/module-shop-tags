package cn.autoforged.module_shop_tags.bridge;

import cn.autoforged.module_shop.api.ModuleShopApi;
import cn.autoforged.module_shop.api.catalog.CatalogEntryView;
import cn.autoforged.module_shop.api.catalog.ShopScope;
import cn.autoforged.module_shop.api.event.ShopCatalogChangedEvent;
import cn.autoforged.module_shop_tags.core.batch.ShopScopeRef;
import cn.autoforged.module_shop_tags.storage.BindingRepository;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 目录作用域索引：把主模组只读目录的商品 ID 按商店缓存起来，供
 * {@link BindingRepository#exists(String, ShopScopeRef)} 判断"存在且归属当前商店"。
 *
 * <p>收到 {@link ShopCatalogChangedEvent} 时失效对应商店；只在服务端主线程读取主模组目录。</p>
 */
public final class CatalogScopeIndex implements BindingRepository.EntryScopeIndex {

    private static final Logger LOGGER = LoggerFactory.getLogger("module_shop_tags/bridge");

    private final Map<ShopScopeRef, Set<String>> ids = new EnumMap<>(ShopScopeRef.class);
    private final Set<ShopScopeRef> stale = EnumSet.allOf(ShopScopeRef.class);

    public static ShopScope toApi(ShopScopeRef ref) {
        return switch (ref) {
            case MALL -> ShopScope.MALL;
            case DAILY_SHOP -> ShopScope.DAILY_SHOP;
            case DAILY_BUYBACK -> ShopScope.DAILY_BUYBACK;
        };
    }

    /** 主模组作用域转附属作用域；未知返回 {@code null}。 */
    public static ShopScopeRef fromApi(ShopScope scope) {
        if (scope == null) {
            return null;
        }
        return switch (scope) {
            case MALL -> ShopScopeRef.MALL;
            case DAILY_SHOP -> ShopScopeRef.DAILY_SHOP;
            case DAILY_BUYBACK -> ShopScopeRef.DAILY_BUYBACK;
        };
    }

    /** 某商店当前的商品 ID 集合（惰性读取并在失效前复用）。 */
    public synchronized Set<String> ids(ShopScopeRef ref) {
        if (ref == null) {
            return Set.of();
        }
        if (this.stale.contains(ref)) {
            this.ids.put(ref, load(ref));
            this.stale.remove(ref);
        }
        return this.ids.getOrDefault(ref, Set.of());
    }

    @Override
    public boolean contains(String entryId, ShopScopeRef scope) {
        return entryId != null && !entryId.isBlank() && ids(scope).contains(entryId);
    }

    /** 整池失效。 */
    public synchronized void invalidate() {
        this.ids.clear();
        this.stale.addAll(EnumSet.allOf(ShopScopeRef.class));
    }

    /** 只失效某个商店。 */
    public synchronized void invalidate(ShopScope apiScope) {
        ShopScopeRef ref = fromApi(apiScope);
        if (ref == null) {
            invalidate();
            return;
        }
        this.ids.remove(ref);
        this.stale.add(ref);
    }

    /** 接到存储上并监听目录变化。 */
    public void install(BindingRepository repository) {
        repository.setScopeIndex(this);
        ModuleShopApi.events().addListener((ShopCatalogChangedEvent event) -> invalidate(event.scope()));
    }

    private static Set<String> load(ShopScopeRef ref) {
        Set<String> out = new LinkedHashSet<>();
        try {
            for (CatalogEntryView view : ModuleShopApi.catalog().entries(toApi(ref))) {
                if (view != null && view.entryId() != null && !view.entryId().isBlank()) {
                    out.add(view.entryId());
                }
            }
        } catch (Throwable error) {
            LOGGER.error("读取主模组商品目录失败，作用域 {} 暂时按空目录处理", ref, error);
        }
        return Set.copyOf(out);
    }
}
