package cn.autoforged.module_shop_tags.core.batch;

/**
 * 批改目标的单条商品引用（作用域 + 稳定商品 ID）。
 *
 * @param scope   所属商店
 * @param entryId 商品稳定 ID
 */
public record BatchItem(ShopScopeRef scope, String entryId) {

    public BatchItem {
        entryId = entryId == null ? "" : entryId.trim();
    }
}
