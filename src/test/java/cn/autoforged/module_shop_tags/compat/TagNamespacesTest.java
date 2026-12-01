package cn.autoforged.module_shop_tags.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TagNamespacesTest {

    @Test
    void rawTagStaysEntityTag() {
        Set<TagKey> keys = TagNamespaces.expand(List.of("vip"));
        assertTrue(keys.contains(TagKey.of("entity_tag", "vip")));
        assertEquals(1, keys.size());
    }

    @Test
    void prefixedTagYieldsBothSources() {
        Set<TagKey> keys = TagNamespaces.expand(List.of("ftb:stage_1", "kubejs:nether_unlocked", "nbt:profession_warrior"));
        assertTrue(keys.contains(TagKey.of("entity_tag", "ftb:stage_1")));
        assertTrue(keys.contains(TagKey.of("stage", "stage_1")));
        assertTrue(keys.contains(TagKey.of("kubejs_stage", "nether_unlocked")));
        assertTrue(keys.contains(TagKey.of("player_nbt", "profession_warrior")));
        assertEquals(6, keys.size());
    }

    @Test
    void duplicatesCollapse() {
        Set<TagKey> keys = TagNamespaces.expand(List.of("ftb:iron", "stage:iron", "iron"));
        assertEquals(1, keys.stream().filter(k -> k.source().equals("stage") && k.rawId().equals("iron")).count());
        assertTrue(keys.contains(TagKey.of("entity_tag", "iron")));
    }

    @Test
    void prefixAliasesShareSource() {
        assertEquals(Set.of("iron"), TagNamespaces.idsForSource(List.of("ftb:iron", "stage:iron"), "stage"));
        assertEquals(Set.of("gold"), TagNamespaces.idsForSource(List.of("kubejs:gold"), "kubejs_stage"));
        assertTrue(TagNamespaces.idsForSource(List.of("vip"), "stage").isEmpty());
    }

    @Test
    void stageProvidersWorkWithoutThirdPartyMods() {
        assertTrue(new FtbLibraryStageProvider().available());
        assertTrue(new KubeJsStageProvider().available());
    }

    @Test
    void namespacesAndCategories() {
        assertEquals("minecraft", TagNamespaces.namespace("entity_tag"));
        assertEquals("nbt", TagNamespaces.namespace("player_nbt"));
        assertEquals("ftb", TagNamespaces.namespace("stage"));
        assertEquals("entity_tag", TagNamespaces.sourceOf("minecraft"));
        assertNull(TagNamespaces.sourceOf("unknown"));
        assertEquals("vanilla", TagNamespaces.categoryKey("entity_tag"));
        assertEquals("stage", TagNamespaces.categoryKey("kubejs_stage"));
        assertEquals("nbt", TagNamespaces.categoryKey("player_nbt"));
        assertEquals("thirdparty", TagNamespaces.categoryKey("permission"));
        assertEquals("custom", TagNamespaces.categoryKey("something_else"));
        assertTrue(TagNamespaces.isVanilla("entity_tag"));
        assertFalse(TagNamespaces.isVanilla("stage"));
    }
}
