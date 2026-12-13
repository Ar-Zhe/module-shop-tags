package cn.autoforged.module_shop_tags.compat;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * 物品 NBT 来源，只在物品维度生效（{@link TagProvider#rawTagsOf}）。
 *
 * <p>1.20.1 没有 Data Components，这里读取 {@code ItemStack.getTag()} 的顶层键：
 * 键存在记 {@code <键>}；数字/字符串额外记 {@code <键>=<值>}。复合/列表只记存在，
 * 不展开值，避免把整棵 NBT 变成标签。</p>
 */
public final class ItemComponentProvider implements TagProvider {

    /** 来源 ID。 */
    public static final String SOURCE = "item_component";
    private static final int MAX_VALUE = 64;

    @Override
    public String sourceId() {
        return SOURCE;
    }

    @Override
    public Collection<TagKey> rawTagsOf(ServerPlayer player, ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return Set.of();
        }
        CompoundTag tag = stack.getTag();
        if (tag == null) {
            return Set.of();
        }
        Set<TagKey> out = new LinkedHashSet<>();
        for (String key : tag.getAllKeys()) {
            out.add(TagKey.of(SOURCE, key));
            Tag value = tag.get(key);
            String text = null;
            if (value instanceof NumericTag numeric) {
                text = numeric.getAsString();
            } else if (value instanceof StringTag string) {
                text = string.getAsString();
            }
            if (text != null && !text.isEmpty()) {
                out.add(TagKey.of(SOURCE, key + "=" + (text.length() <= MAX_VALUE ? text
                        : text.substring(0, MAX_VALUE))));
            }
        }
        return out;
    }
}
