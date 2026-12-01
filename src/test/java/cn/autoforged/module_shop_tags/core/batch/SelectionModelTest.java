package cn.autoforged.module_shop_tags.core.batch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** 选区计数与筛选条件（任务 4.13）。 */
class SelectionModelTest {

    private static BatchItemView item(String entryId, String name, String itemId, String... tags) {
        Set<TagKey> keys = new LinkedHashSet<>();
        for (String tag : tags) {
            keys.add(TagKey.parse(tag));
        }
        return new BatchItemView(entryId, name, itemId, null, keys);
    }

    @Test
    void countsAreSplitBetweenCurrentPageAndOthers() {
        SelectionModel model = new SelectionModel();
        List<String> page1 = List.of("e-1", "e-2");
        List<String> page2 = List.of("e-3", "e-4");
        model.selectAll(page1);
        model.select("e-4");
        assertEquals(3, model.size());
        assertEquals(2, model.selectedOnPage(page1));
        assertEquals(1, model.selectedElsewhere(page1));
        assertEquals(1, model.selectedOnPage(page2));
        assertEquals(2, model.selectedElsewhere(page2));
    }

    @Test
    void toggleSelectsAndDeselects() {
        SelectionModel model = new SelectionModel();
        assertTrue(model.toggle("e-1"));
        assertTrue(model.isSelected("e-1"));
        assertFalse(model.toggle("e-1"));
        assertFalse(model.isSelected("e-1"));
        assertFalse(model.toggle(" "));
        assertEquals(0, model.size());
    }

    @Test
    void clearEmptiesEverything() {
        SelectionModel model = new SelectionModel();
        model.selectAll(List.of("e-1", "e-2"));
        model.clear();
        assertEquals(0, model.size());
        assertEquals(0, model.selectedElsewhere(List.of("e-1")));
    }

    @Test
    void selectMatchingOnlyAddsHitsAndKeepsPreviousSelection() {
        SelectionModel model = new SelectionModel();
        model.select("e-9");
        List<BatchItemView> items = List.of(
                item("e-1", "钻石", "minecraft:diamond", "stage:iron"),
                item("e-2", "金锭", "minecraft:gold_ingot"),
                item("e-3", "钻石块", "minecraft:diamond_block"));
        int added = model.selectMatching(items, new ItemFilter().name("钻石"));
        assertEquals(2, added);
        assertEquals(3, model.size());
        assertTrue(model.isSelected("e-1"));
        assertTrue(model.isSelected("e-3"));
        assertFalse(model.isSelected("e-2"));
        assertTrue(model.isSelected("e-9"));
    }

    @Test
    void replaceWithMatchingDropsOldSelection() {
        SelectionModel model = new SelectionModel();
        model.select("e-9");
        model.replaceWithMatching(List.of(item("e-1", "钻石", "minecraft:diamond")), new ItemFilter());
        assertEquals(1, model.size());
        assertFalse(model.isSelected("e-9"));
    }

    @Test
    void retainOnlyDropsInvisibleSelections() {
        SelectionModel model = new SelectionModel();
        model.selectAll(List.of("e-1", "e-2", "e-3"));
        model.retainOnly(List.of("e-1", "e-3"));
        assertEquals(Set.of("e-1", "e-3"), model.selected());
    }

    @Test
    void filterMatchesEachConditionAloneAndCombined() {
        BatchItemView diamond = item("e-1", "钻石", "minecraft:diamond", "stage:iron", "permission:vip");
        BatchItemView gold = item("e-2", "金锭", "minecraft:gold_ingot", "stage:gold");
        assertTrue(new ItemFilter().name("钻").matches(diamond));
        assertFalse(new ItemFilter().name("钻").matches(gold));
        assertTrue(new ItemFilter().id("e-2").matches(gold));
        assertTrue(new ItemFilter().id("gold").matches(gold));
        assertTrue(new ItemFilter().category("minecraft").matches(diamond));
        assertFalse(new ItemFilter().category("mekanism").matches(diamond));
        assertTrue(new ItemFilter().tag("permission:vip").matches(diamond));
        assertFalse(new ItemFilter().tag("permission:vip").matches(gold));
        assertTrue(new ItemFilter().name("钻").category("minecraft").tag("stage:iron").matches(diamond));
        assertFalse(new ItemFilter().name("钻").category("mekanism").matches(diamond));
        assertTrue(new ItemFilter().matches(diamond));
        assertTrue(new ItemFilter().isEmpty());
    }

    @Test
    void categoryDefaultsToItemNamespace() {
        assertEquals("minecraft", item("e-1", "钻石", "minecraft:diamond").category());
        assertEquals("", ItemFilter.namespaceOf(null));
        assertEquals("", ItemFilter.namespaceOf("diamond"));
    }
}
