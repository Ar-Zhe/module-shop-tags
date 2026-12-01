package cn.autoforged.module_shop_tags.core.batch;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 一次批改请求（纯内存数据）。
 *
 * <p>构造时对 {@code tags} 与 {@code entryIds} 做防御性复制：去空白、去重并保序，
 * 保证后续统计（成功/未变化/失败）与请求条数一一对应。</p>
 *
 * @param requestId 客户端生成的请求 ID，服务端用于去重
 * @param scope     作用域
 * @param op        操作类型
 * @param tags      本次涉及的标签集合
 * @param entryIds  本次涉及的商品 ID 列表
 */
public record BatchRequest(String requestId, ShopScopeRef scope, BatchOp op,
                           Set<TagKey> tags, List<String> entryIds) {

    public BatchRequest {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(op, "op");
        requestId = requestId == null ? "" : requestId.trim();
        Set<TagKey> tagCopy = new LinkedHashSet<>();
        if (tags != null) {
            for (TagKey tag : tags) {
                if (tag != null && !tag.isBlank()) {
                    tagCopy.add(tag);
                }
            }
        }
        tags = Collections.unmodifiableSet(tagCopy);
        List<String> idCopy = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        if (entryIds != null) {
            for (String raw : entryIds) {
                String id = raw == null ? "" : raw.trim();
                if (!id.isEmpty() && seen.add(id)) {
                    idCopy.add(id);
                }
            }
        }
        entryIds = List.copyOf(idCopy);
    }
}
