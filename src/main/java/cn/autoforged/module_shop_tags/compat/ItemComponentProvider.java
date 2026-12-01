package cn.autoforged.module_shop_tags.compat;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.core.component.TypedDataComponent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * 物品 Data Components 来源，只在物品维度生效（{@link TagProvider#rawTagsOf}）。
 *
 * <p>组件存在记 {@code <组件 ID>}；布尔/数字/字符串组件额外记 {@code <组件 ID>=<值>}。
 * 复合组件只记存在，不展开值，避免把整棵 NBT 变成标签。</p>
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
        Set<TagKey> out = new LinkedHashSet<>();
        for (TypedDataComponent<?> component : stack.getComponents()) {
            ResourceLocation id = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(component.type());
            if (id == null) {
                continue;
            }
            String key = id.toString();
            out.add(TagKey.of(SOURCE, key));
            Object value = component.value();
            if (value instanceof Boolean flag) {
                if (flag) {
                    out.add(TagKey.of(SOURCE, key + "=true"));
                }
            } else if (value instanceof Number || value instanceof String) {
                String text = String.valueOf(value).trim();
                if (!text.isEmpty()) {
                    out.add(TagKey.of(SOURCE, key + "=" + (text.length() <= MAX_VALUE ? text
                            : text.substring(0, MAX_VALUE))));
                }
            }
        }
        return out;
    }
}
