package cn.autoforged.module_shop_tags.core.batch;

/**
 * 批改操作类型。
 *
 * <ul>
 *   <li>{@link #ADD}：并入请求中的标签，已有标签保持不动；</li>
 *   <li>{@link #REMOVE}：只移除请求中的标签（允许移除已禁用或已断源的标签）；</li>
 *   <li>{@link #OVERWRITE}：整集替换为请求中的标签。</li>
 * </ul>
 */
public enum BatchOp {

    ADD("add"),
    REMOVE("remove"),
    OVERWRITE("overwrite");

    private final String key;

    BatchOp(String key) {
        this.key = key;
    }

    public String key() {
        return this.key;
    }

    /** 按 {@link #key()} 反查；未知返回 {@code null}。 */
    public static BatchOp byKey(String key) {
        if (key == null) {
            return null;
        }
        for (BatchOp op : values()) {
            if (op.key.equals(key)) {
                return op;
            }
        }
        return null;
    }
}
