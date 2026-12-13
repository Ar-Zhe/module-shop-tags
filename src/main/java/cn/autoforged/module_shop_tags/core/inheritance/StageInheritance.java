package cn.autoforged.module_shop_tags.core.inheritance;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 阶段继承。
 *
 * <p>线性模式：玩家原始阶段在显式顺序中的最高命中下标 {@code h}，有效阶段为前缀
 * {@code ordered[0..h]}。树模式：每个原始阶段沿父链回溯，只加入自己的祖先路径；
 * 同一棵树上的兄弟分支互不继承。</p>
 *
 * <p>降级就是重算得到更短的路径，立刻失去高阶段标签（需求 11.4）；结果只用于计算，不写回来源。</p>
 */
public final class StageInheritance {

    private StageInheritance() {
    }

    public static Set<TagKey> effectiveStages(StageOrder order, Set<TagKey> rawStages) {
        if (order == null || order.isEmpty() || rawStages == null || rawStages.isEmpty()) {
            return Set.of();
        }
        Set<TagKey> out = new LinkedHashSet<>();
        if (order.tree()) {
            for (TagKey raw : rawStages) {
                if (raw == null || order.indexOf(raw) < 0) {
                    continue;
                }
                TagKey current = raw;
                int guard = 0;
                while (current != null && order.indexOf(current) >= 0 && guard++ <= order.ordered().size()) {
                    if (!out.add(current)) {
                        break;
                    }
                    current = order.parents().get(current);
                }
            }
            return Collections.unmodifiableSet(out);
        }
        int highest = -1;
        for (TagKey key : rawStages) {
            int index = order.indexOf(key);
            if (index > highest) {
                highest = index;
            }
        }
        if (highest < 0) {
            return Set.of();
        }
        for (int i = 0; i <= highest; i++) {
            out.add(order.ordered().get(i));
        }
        return Collections.unmodifiableSet(out);
    }
}
