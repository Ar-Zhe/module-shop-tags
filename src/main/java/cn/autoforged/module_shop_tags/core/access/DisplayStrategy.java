package cn.autoforged.module_shop_tags.core.access;

/**
 * 不满足条件时商品的展示方式（需求 10.3/10.4/10.5）。
 *
 * <p>{@link #SHOW_IF_MATCH} 与 {@link #HIDE_IF_UNMET} 在服务端都映射为"剥离不下发"，
 * 对客户端不可区分；{@link #LOCK_IF_UNMET} 保留条目并带锁定提示。</p>
 */
public enum DisplayStrategy {

    SHOW_IF_MATCH("show_if_match"),
    LOCK_IF_UNMET("lock_if_unmet"),
    HIDE_IF_UNMET("hide_if_unmet");

    /** 新建绑定或字段缺失时的默认策略：先列出并锁定，避免商品凭空消失。 */
    public static final DisplayStrategy DEFAULT = LOCK_IF_UNMET;

    private final String key;

    DisplayStrategy(String key) {
        this.key = key;
    }

    public String key() {
        return this.key;
    }

    /** 未知或空白返回 {@code null}，由调用方决定回退。 */
    public static DisplayStrategy byKey(String key) {
        if (key == null) {
            return null;
        }
        String value = key.trim();
        for (DisplayStrategy strategy : values()) {
            if (strategy.key.equalsIgnoreCase(value)) {
                return strategy;
            }
        }
        return null;
    }

    public static DisplayStrategy byKeyOr(String key, DisplayStrategy fallback) {
        DisplayStrategy strategy = byKey(key);
        return strategy == null ? fallback : strategy;
    }
}
