package cn.autoforged.module_shop_tags.core.access;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.autoforged.module_shop.api.access.AccessDecision;
import cn.autoforged.module_shop.api.access.AccessState;
import cn.autoforged.module_shop_tags.core.expr.TagNode;
import org.junit.jupiter.api.Test;
import net.minecraft.network.chat.contents.TranslatableContents;
import cn.autoforged.module_shop_tags.core.model.EffectiveTagSet;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/** 展示策略的纯逻辑约束：无绑定恒放行、满足即放行、不满足按策略映射。 */
class AccessResolverPropertyTest {

    private static final TagKey NEEDED = TagKey.parse("stage:iron");

    // Feature: module_shop_tags, Property 11: 无绑定时访问判定恒为 ALLOW
    @Property(tries = 100)
    void noBindingAlwaysAllows(@ForAll("tagSets") Set<TagKey> tags) {
        EffectiveTagSet set = EffectiveTagSet.of(tags);
        assertSame(AccessDecision.ALLOW, AccessResolver.decide(null, set));
        assertSame(AccessDecision.ALLOW, AccessResolver.decide(Binding.of(null, null, ""), set));
        assertSame(AccessDecision.ALLOW, AccessResolver.decide(new Binding(null, DisplayStrategy.LOCK_IF_UNMET, "x"), set));
    }

    @Property(tries = 100)
    void metConditionAlwaysAllows(@ForAll("tagSets") Set<TagKey> tags,
            @ForAll("strategies") DisplayStrategy strategy) {
        Set<TagKey> with = new LinkedHashSet<>(tags);
        with.add(NEEDED);
        Binding binding = new Binding(new TagNode(NEEDED), strategy, "需要铁阶段");
        assertSame(AccessDecision.ALLOW, AccessResolver.decide(binding, EffectiveTagSet.of(with)));
    }

    // Feature: module_shop_tags, Property 12: 展示策略与判定结果的映射固定
    @Property(tries = 100)
    void unmetMapsByStrategy(@ForAll("tagSets") Set<TagKey> tags,
            @ForAll("strategies") DisplayStrategy strategy) {
        Set<TagKey> without = new LinkedHashSet<>(tags);
        without.remove(NEEDED);
        Binding binding = new Binding(new TagNode(NEEDED), strategy, "需要铁阶段");
        AccessDecision decision = AccessResolver.decide(binding, EffectiveTagSet.of(without));
        if (strategy == DisplayStrategy.LOCK_IF_UNMET) {
            assertSame(AccessState.LOCKED, decision.state());
            assertNotNull(decision.lockReason());
            assertEquals("需要铁阶段", decision.lockReason().getString());
        } else {
            assertSame(AccessState.HIDDEN, decision.state());
            assertNull(decision.lockReason());
        }
    }

    @Test
    void invalidConditionNeverAllows() {
        // 配置损坏的绑定必须按“不满足”处理，而不是退化成无绑定放行。
        for (DisplayStrategy strategy : DisplayStrategy.values()) {
            AccessDecision decision = AccessResolver.decide(
                    Binding.invalid(strategy, ""), EffectiveTagSet.of(Set.of(NEEDED)));
            if (strategy == DisplayStrategy.LOCK_IF_UNMET) {
                assertSame(AccessState.LOCKED, decision.state());
                assertTrue(decision.lockReason().getContents() instanceof TranslatableContents);
                assertEquals("msg.module_shop_tags.lock_config_error",
                        ((TranslatableContents) decision.lockReason().getContents()).getKey());
            } else {
                assertSame(AccessState.HIDDEN, decision.state());
                assertNull(decision.lockReason());
            }
        }
    }

    @Test
    void unknownTagUnderNotIsNotAllow() {
        TagKey orphan = TagKey.parse("kubejs:not_loaded");
        Binding binding = new Binding(new cn.autoforged.module_shop_tags.core.expr.NotNode(new TagNode(orphan)),
                DisplayStrategy.LOCK_IF_UNMET, "");
        assertSame(AccessState.LOCKED, AccessResolver.decide(binding, EffectiveTagSet.empty(), key -> true).state());
    }

    @Property(tries = 100)
    void blankReasonFallsBackToDefault(@ForAll("tagSets") Set<TagKey> tags) {
        Set<TagKey> without = new LinkedHashSet<>(tags);
        without.remove(NEEDED);
        AccessDecision decision = AccessResolver.decide(
                new Binding(new TagNode(NEEDED), DisplayStrategy.LOCK_IF_UNMET, "  "),
                EffectiveTagSet.of(without));
        assertSame(AccessState.LOCKED, decision.state());
        assertNotNull(decision.lockReason());
        // 默认文案是翻译键；测试 JVM 没有 MC 语言资源，getString() 会触发 Language.<clinit> 崩溃，
        // 因此直接校验"可翻译组件 + 键名"，语义等价且不依赖运行时资源。
        assertTrue(decision.lockReason().getContents() instanceof TranslatableContents);
        assertEquals("msg.module_shop_tags.lock_default",
                ((TranslatableContents) decision.lockReason().getContents()).getKey());
    }

    @Provide
    Arbitrary<Set<TagKey>> tagSets() {
        return Arbitraries.of("stage:iron", "vip:gold", "quest:done", "profession:mage")
                .map(TagKey::parse)
                .list()
                .ofMaxSize(4)
                .map(list -> new LinkedHashSet<>(List.copyOf(list)));
    }

    @Provide
    Arbitrary<DisplayStrategy> strategies() {
        return Arbitraries.of(DisplayStrategy.values());
    }
}
