package cn.autoforged.module_shop_tags.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** 自定义标签的零依赖授予入口：只有已定义的 custom:<id> 才从同名实体标签镜像。 */
class CustomTagProviderTest {

    @Test
    void bareEntityTagMirrorsDefinedCustomTag() {
        Set<TagKey> out = CustomTagProvider.map(List.of("vip"), key -> true);
        assertEquals(Set.of(TagKey.of("custom", "vip")), out);
    }

    @Test
    void undefinedCustomTagIsNotInvented() {
        assertTrue(CustomTagProvider.map(List.of("vip"), key -> false).isEmpty());
    }

    @Test
    void explicitPrefixAndUppercaseWork() {
        Set<TagKey> out = CustomTagProvider.map(List.of("custom:vip", "VIP", " "), key -> true);
        assertEquals(Set.of(TagKey.of("custom", "vip"), TagKey.of("custom", "VIP")), out);
    }
}
