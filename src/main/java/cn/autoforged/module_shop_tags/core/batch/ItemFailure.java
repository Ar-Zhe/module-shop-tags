package cn.autoforged.module_shop_tags.core.batch;

/**
 * 单条批改失败明细。
 *
 * @param entryId    失败商品 ID
 * @param reasonCode 原因码，见本类常量；界面按原因码翻译，避免把中文写进贯通逻辑
 */
public record ItemFailure(String entryId, String reasonCode) {

    /** 商品在当前商店中不存在（或不属于该商店）。 */
    public static final String MISSING_IN_SCOPE = "missing_in_scope";
    /** 条目 ID 非法（空串等）。 */
    public static final String INVALID_ENTRY = "invalid_entry";
    /** 请求中的标签不可用（已禁用/已断源）。 */
    public static final String TAG_UNAVAILABLE = "tag_unavailable";
    /** 写盘或底层存储异常。 */
    public static final String STORAGE_ERROR = "storage_error";

    public ItemFailure {
        entryId = entryId == null ? "" : entryId;
        reasonCode = reasonCode == null || reasonCode.isBlank() ? MISSING_IN_SCOPE : reasonCode;
    }
}
