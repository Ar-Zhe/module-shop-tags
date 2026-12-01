package cn.autoforged.module_shop_tags.core.facts;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 玩家事实快照：不含任何 Minecraft 类型，保证 {@code core} 可独立测试。
 *
 * <p>{@code rawByDimension} 放多值维度（阶段、权限、任务…），{@code scalarByDimension} 放单值维度
 * （职业、维度）。键是维度名（如 {@code stage}/{@code profession}/{@code permission}）。</p>
 */
public record PlayerFacts(Map<String, Set<String>> rawByDimension, Map<String, String> scalarByDimension) {

    public static final PlayerFacts EMPTY = new PlayerFacts(Map.of(), Map.of());

    public PlayerFacts {
        Map<String, Set<String>> raw = new LinkedHashMap<>();
        if (rawByDimension != null) {
            rawByDimension.forEach((key, value) -> {
                if (key != null && value != null) {
                    raw.put(key, Collections.unmodifiableSet(new java.util.LinkedHashSet<>(value)));
                }
            });
        }
        Map<String, String> scalar = new LinkedHashMap<>();
        if (scalarByDimension != null) {
            scalarByDimension.forEach((key, value) -> {
                if (key != null && value != null && !value.isBlank()) {
                    scalar.put(key, value);
                }
            });
        }
        rawByDimension = Collections.unmodifiableMap(raw);
        scalarByDimension = Collections.unmodifiableMap(scalar);
    }

    public Set<String> raw(String dimension) {
        return this.rawByDimension.getOrDefault(dimension, Set.of());
    }

    public String scalar(String dimension) {
        return this.scalarByDimension.get(dimension);
    }

    public static PlayerFacts of(Map<String, Set<String>> raw, Map<String, String> scalar) {
        return new PlayerFacts(raw, scalar);
    }
}
