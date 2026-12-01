package cn.autoforged.module_shop_tags.core.batch;

/**
 * 批改作用域（纯 Java）。
 *
 * <p>core 层不依赖 Minecraft 类型，因此不直接使用主模组的
 * {@code cn.autoforged.module_shop.api.catalog.ShopScope}；两者在 bridge 层按 {@link #key()} 一一对应。</p>
 */
public enum ShopScopeRef {

    /** 购物城。 */
    MALL("mall"),
    /** 每日商店。 */
    DAILY_SHOP("daily_shop"),
    /** 每日收购。 */
    DAILY_BUYBACK("daily_buyback");

    private final String key;

    ShopScopeRef(String key) {
        this.key = key;
    }

    /** 稳定文本形式（配置、网络与日志共用）。 */
    public String key() {
        return this.key;
    }

    /** 按 {@link #key()} 反查；未知返回 {@code null}。 */
    public static ShopScopeRef byKey(String key) {
        if (key == null) {
            return null;
        }
        for (ShopScopeRef scope : values()) {
            if (scope.key.equals(key)) {
                return scope;
            }
        }
        return null;
    }
}
