package cn.autoforged.module_shop_tags.core.model;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 某个玩家在某一刻的有效标签全集（各维度求并集后的结果）。
 *
 * <p>不可变：构造后只读，便于在缓存与多线程判定之间共享。</p>
 */
public final class EffectiveTagSet {

    private static final EffectiveTagSet EMPTY = new EffectiveTagSet(Set.of());

    private final Set<TagKey> keys;

    private EffectiveTagSet(Set<TagKey> keys) {
        this.keys = keys;
    }

    public static EffectiveTagSet empty() {
        return EMPTY;
    }

    /** 复制一份不可变集合；{@code null} 视为空集。 */
    public static EffectiveTagSet of(Collection<TagKey> keys) {
        if (keys == null || keys.isEmpty()) {
            return EMPTY;
        }
        return new EffectiveTagSet(Collections.unmodifiableSet(new LinkedHashSet<>(keys)));
    }

    public boolean contains(TagKey key) {
        return key != null && keys.contains(key);
    }

    public Set<TagKey> all() {
        return keys;
    }

    public int size() {
        return keys.size();
    }

    public boolean isEmpty() {
        return keys.isEmpty();
    }

    @Override
    public String toString() {
        return "EffectiveTagSet" + keys;
    }
}
