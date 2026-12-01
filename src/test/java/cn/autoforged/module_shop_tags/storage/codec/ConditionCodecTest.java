package cn.autoforged.module_shop_tags.storage.codec;

import cn.autoforged.module_shop_tags.core.expr.AndNode;
import cn.autoforged.module_shop_tags.core.expr.ConditionNode;
import cn.autoforged.module_shop_tags.core.expr.NotNode;
import cn.autoforged.module_shop_tags.core.expr.OrNode;
import cn.autoforged.module_shop_tags.core.expr.TagNode;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 条件树 JSON 往返（P14 的条件部分）。 */
class ConditionCodecTest {

    @Test
    void roundTripNestedTree() {
        ConditionNode tree = new AndNode(List.of(
                new TagNode(TagKey.of("stage", "iron")),
                new OrNode(List.of(
                        new TagNode(TagKey.of("profession", "warrior")),
                        new NotNode(new TagNode(TagKey.of("permission", "vip")))))));
        String json = ConditionCodec.write(tree);
        assertEquals(tree, ConditionCodec.parse(json));
    }

    @Test
    void tagOnlyShortForm() {
        ConditionNode node = ConditionCodec.parse("{\"key\":\"stage:gold\"}");
        assertEquals(new TagNode(TagKey.of("stage", "gold")), node);
    }

    @Test
    void blankAndInvalidReturnNull() {
        assertNull(ConditionCodec.parse(null));
        assertNull(ConditionCodec.parse("  "));
        assertNull(ConditionCodec.parse("not json"));
        assertNull(ConditionCodec.parse("{\"type\":\"xor\"}"));
        assertNull(ConditionCodec.parse("{\"type\":\"tag\",\"key\":\"broken\"}"));
    }

    @Test
    void readValidatedRejectsOversize() {
        ConditionNode node = new TagNode(TagKey.of("stage", "iron"));
        for (int i = 0; i < 7; i++) {
            node = new NotNode(node);
        }
        assertNull(ConditionCodec.readValidated(ConditionCodec.write(node)));
        assertTrue(ConditionCodec.write(new NotNode(node)).contains("not"));
    }
}
