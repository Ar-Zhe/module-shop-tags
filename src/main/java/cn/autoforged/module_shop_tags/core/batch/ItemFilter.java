package cn.autoforged.module_shop_tags.core.batch;

import java.util.Locale;

/**
 * 批改页筛选：名称、商品 ID、分类、现有标签，可任意组合。
 *
 * <p>分类口径：主模组公开 API（{@code ShopItemView} / {@code CatalogEntryView}）不提供商品分类，
 * 因此默认取物品注册名的命名空间（{@code minecraft:diamond} → {@code minecraft}）。
 * 未来若主模组公开分类字段，只需在构造 {@link BatchItemView} 时传入即可，本类不用改。</p>
 */
public final class ItemFilter {

    private String name = "";
    private String id = "";
    private String category = "";
    private String tag = "";

    /** 取物品注册名的命名空间；无命名空间时返回空串。 */
    public static String namespaceOf(String itemId) {
        if (itemId == null) {
            return "";
        }
        int at = itemId.indexOf(':');
        return at <= 0 ? "" : itemId.substring(0, at);
    }

    public ItemFilter name(String value) {
        this.name = value == null ? "" : value.trim();
        return this;
    }

    public ItemFilter id(String value) {
        this.id = value == null ? "" : value.trim();
        return this;
    }

    public ItemFilter category(String value) {
        this.category = value == null ? "" : value.trim();
        return this;
    }

    public ItemFilter tag(String value) {
        this.tag = value == null ? "" : value.trim();
        return this;
    }

    public String nameQuery() {
        return this.name;
    }

    public String idQuery() {
        return this.id;
    }

    public String categoryQuery() {
        return this.category;
    }

    public String tagQuery() {
        return this.tag;
    }

    public boolean isEmpty() {
        return this.name.isEmpty() && this.id.isEmpty() && this.category.isEmpty() && this.tag.isEmpty();
    }

    /** 商品是否命中全部已填写条件。 */
    public boolean matches(BatchItemView item) {
        if (item == null) {
            return false;
        }
        if (!this.name.isEmpty() && !containsIgnoreCase(item.displayName(), this.name)) {
            return false;
        }
        if (!this.id.isEmpty() && !containsIgnoreCase(item.entryId(), this.id)
                && !containsIgnoreCase(item.itemId(), this.id)) {
            return false;
        }
        if (!this.category.isEmpty() && !containsIgnoreCase(item.category(), this.category)) {
            return false;
        }
        if (!this.tag.isEmpty()) {
            boolean hit = false;
            for (var key : item.tags()) {
                if (containsIgnoreCase(key.id(), this.tag)) {
                    hit = true;
                    break;
                }
            }
            if (!hit) {
                return false;
            }
        }
        return true;
    }

    private static boolean containsIgnoreCase(String haystack, String needle) {
        return haystack != null && haystack.toLowerCase(Locale.ROOT).contains(needle.toLowerCase(Locale.ROOT));
    }
}
