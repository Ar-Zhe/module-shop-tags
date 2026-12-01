package cn.autoforged.module_shop_tags.core.batch;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.Set;

/**
 * 批改所需的最小存储接口：core 只依赖它，真正的读写与事务由 storage / bridge 实现。
 */
public interface BatchStore {

    /** 读取商品当前标签；不存在返回空集，不返回 {@code null}。 */
    Set<TagKey> tagsOf(String entryId);

    /** 覆盖写入商品标签集合。 */
    void setTags(String entryId, Set<TagKey> tags);

    /** 商品是否存在于该作用域（不存在或归属其它商店返回 {@code false}）。 */
    boolean exists(String entryId, ShopScopeRef scope);
}
