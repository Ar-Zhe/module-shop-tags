package cn.autoforged.module_shop_tags.core.expr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.autoforged.module_shop_tags.core.model.EffectiveTagSet;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.List;
import org.junit.jupiter.api.Test;
import java.util.Set;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;

/** 三值语义：未知不能被 NOT 翻成放行，非法/超限一律未知。 */
class ConditionEvaluatorTruthTest {

    private static final TagKey IRON = TagKey.parse("stage:iron");
    private static final TagKey VIP = TagKey.parse("permission:shop.vip");

    private static ConditionNode tag(TagKey key) {
        return new TagNode(key);
    }

    @Test
    void unknownStaysUnknownUnderNot() {
        ConditionNode not = new NotNode(tag(IRON));
        assertEquals(Truth.UNKNOWN, ConditionEvaluator.evaluate(not, EffectiveTagSet.empty(), key -> true));
        assertEquals(Truth.FALSE, ConditionEvaluator.evaluate(not, EffectiveTagSet.of(Set.of(IRON)), key -> true));
        assertEquals(Truth.TRUE, ConditionEvaluator.evaluate(not, EffectiveTagSet.empty(), key -> false));
    }

    @Test
    void andOrTruthTable() {
        ConditionNode unknown = tag(IRON);
        ConditionNode absent = tag(VIP);
        // AND: FALSE 压过 UNKNOWN；全 TRUE 才 TRUE。
        assertEquals(Truth.FALSE, ConditionEvaluator.evaluate(
                new AndNode(List.of(unknown, absent)), EffectiveTagSet.empty(), key -> IRON.equals(key)));
        assertEquals(Truth.UNKNOWN, ConditionEvaluator.evaluate(
                new AndNode(List.of(unknown)), EffectiveTagSet.empty(), key -> true));
        assertEquals(Truth.TRUE, ConditionEvaluator.evaluate(
                new AndNode(List.of(absent)), EffectiveTagSet.of(Set.of(VIP)), key -> false));
        // OR: TRUE 压过 UNKNOWN；全 FALSE 才 FALSE。
        assertEquals(Truth.TRUE, ConditionEvaluator.evaluate(
                new OrNode(List.of(unknown, absent)), EffectiveTagSet.of(Set.of(VIP)), key -> true));
        assertEquals(Truth.UNKNOWN, ConditionEvaluator.evaluate(
                new OrNode(List.of(unknown, absent)), EffectiveTagSet.empty(), key -> true));
        assertEquals(Truth.FALSE, ConditionEvaluator.evaluate(
                new OrNode(List.of(absent)), EffectiveTagSet.empty(), key -> false));
    }

    @Test
    void emptyOrInvalidTreeIsUnknown() {
        assertEquals(Truth.UNKNOWN, ConditionEvaluator.evaluate(null, EffectiveTagSet.empty()));
        assertEquals(Truth.UNKNOWN, ConditionEvaluator.evaluate(new AndNode(List.of()), EffectiveTagSet.empty()));
        assertEquals(Truth.UNKNOWN, ConditionEvaluator.evaluate(new OrNode(List.of()), EffectiveTagSet.empty()));
    }

    // Feature: module_shop_tags, Property 15: 未知标签在 NOT 下仍为未知，绝不授权
    @Property(tries = 100)
    void notNeverTurnsUnknownIntoAllow(@ForAll("sources") String source) {
        TagKey key = new TagKey(source, "x");
        ConditionNode not = new NotNode(tag(key));
        // 未知（来源不可用）时 NOT 只能是 UNKNOWN，不能授权。
        assertEquals(Truth.UNKNOWN, ConditionEvaluator.evaluate(not, EffectiveTagSet.empty(), key::equals));
        assertFalse(ConditionEvaluator.evaluate(not, EffectiveTagSet.empty(), key::equals).satisfied());
        // 明确持有该标签时 NOT 才是 FALSE。
        assertEquals(Truth.FALSE, ConditionEvaluator.evaluate(not, EffectiveTagSet.of(Set.of(key)), key::equals));
    }

    @net.jqwik.api.Provide
    net.jqwik.api.Arbitrary<String> sources() {
        return net.jqwik.api.Arbitraries.of("stage", "permission", "entity_tag", "custom", "quest", "kubejs_stage");
    }
}
