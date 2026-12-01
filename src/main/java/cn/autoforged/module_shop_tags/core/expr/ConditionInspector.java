package cn.autoforged.module_shop_tags.core.expr;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.LinkedHashSet;
import java.util.Set;

/** 只读遍历条件树，收集引用的全部标签（诊断/测试判定用）。 */
public final class ConditionInspector {

    private ConditionInspector() {
    }

    public static Set<TagKey> tagsOf(ConditionNode node) {
        LinkedHashSet<TagKey> out = new LinkedHashSet<>();
        collect(node, out);
        return out;
    }

    private static void collect(ConditionNode node, Set<TagKey> out) {
        if (node == null) {
            return;
        }
        if (node instanceof TagNode tag) {
            out.add(tag.key());
        } else if (node instanceof AndNode and) {
            for (ConditionNode child : and.children()) {
                collect(child, out);
            }
        } else if (node instanceof OrNode or) {
            for (ConditionNode child : or.children()) {
                collect(child, out);
            }
        } else if (node instanceof NotNode not) {
            collect(not.child(), out);
        }
    }
}
