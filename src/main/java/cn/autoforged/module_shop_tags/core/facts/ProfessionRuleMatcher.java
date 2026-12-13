package cn.autoforged.module_shop_tags.core.facts;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 职业规则求值（需求 11.6 / 设计 D6）。
 *
 * <p>语义：管理员显式指派优先；否则取"命中的最高优先级"规则；同一最高优先级命中多个不同职业时
 * 视为配置冲突，本维度返回空（既不合并成一组权限，也不猜其中一个），由上层按缺失处理。</p>
 */
public final class ProfessionRuleMatcher {

    private ProfessionRuleMatcher() {
    }

    /** 求值结果：{@code profession} 为空表示未命中或冲突；{@code conflict} 标记冲突。 */
    public record Result(String profession, boolean conflict, int matched) {

        public static final Result NONE = new Result(null, false, 0);

        public Optional<String> value() {
            return Optional.ofNullable(this.profession);
        }
    }

    /** 仅按规则求值。 */
    public static Result match(List<ProfessionRule> rules, Map<String, Set<String>> raw) {
        if (rules == null || rules.isEmpty()) {
            return Result.NONE;
        }
        int best = Integer.MIN_VALUE;
        Set<String> winners = new LinkedHashSet<>();
        int matched = 0;
        for (ProfessionRule rule : rules) {
            if (!rule.enabled() || !rule.valid() || !hits(rule, raw)) {
                continue;
            }
            matched++;
            if (rule.priority() > best) {
                best = rule.priority();
                winners.clear();
                winners.add(rule.profession());
            } else if (rule.priority() == best) {
                winners.add(rule.profession());
            }
        }
        if (winners.isEmpty()) {
            return new Result(null, false, matched);
        }
        if (winners.size() > 1) {
            return new Result(null, true, matched);
        }
        return new Result(winners.iterator().next(), false, matched);
    }

    /** 显式指派优先于任何规则（需求 D6）；分派值不使用运行期派生结果覆盖。 */
    public static Optional<String> resolve(Optional<String> manualOverride, List<ProfessionRule> rules,
            Map<String, Set<String>> raw) {
        if (manualOverride != null && manualOverride.isPresent()) {
            String value = manualOverride.get();
            if (value != null && !value.isBlank()) {
                return Optional.of(value.trim());
            }
        }
        return match(rules, raw).value();
    }

    /** 按来源分桶后判断单条规则是否命中。 */
    public static boolean hits(ProfessionRule rule, Map<String, Set<String>> raw) {
        if (rule == null || raw == null) {
            return false;
        }
        Set<String> values = raw.get(rule.source());
        if (values == null || values.isEmpty()) {
            return false;
        }
        if (rule.match() == ProfessionRule.Match.PRESENT) {
            return true;
        }
        for (String value : values) {
            if (rule.match().test(value, rule.selector())) {
                return true;
            }
        }
        return false;
    }

    /** 便捷方法：把"来源→值"的原始事实按来源分桶（保留插入顺序）。 */
    public static Map<String, Set<String>> bucket(Iterable<String[]> pairs) {
        Map<String, Set<String>> raw = new LinkedHashMap<>();
        if (pairs == null) {
            return raw;
        }
        for (String[] pair : pairs) {
            if (pair == null || pair.length < 2 || pair[0] == null || pair[1] == null) {
                continue;
            }
            raw.computeIfAbsent(pair[0], ignored -> new LinkedHashSet<>()).add(pair[1]);
        }
        return raw;
    }
}
