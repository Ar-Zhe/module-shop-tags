package cn.autoforged.module_shop_tags.client.panel;

import cn.autoforged.module_shop_tags.client.batch.BatchPage;
import cn.autoforged.module_shop.api.client.AddonFrame;
import cn.autoforged.module_shop.api.client.AddonPage;
import cn.autoforged.module_shop.api.client.AddonPageHost;
import cn.autoforged.module_shop.api.client.ShopTheme;
import cn.autoforged.module_shop.client.ui.render.Draw;
import cn.autoforged.module_shop.client.ui.render.Text;
import cn.autoforged.module_shop.client.ui.v2.V2;
import io.github.humbleui.skija.Canvas;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;

/**
 * 商店管理页「选择模块 → 标签」的内嵌页：把标签管理、批量打标签、维度与阶段三块收在同一个页面里，
 * 顶部用三个标签切换，不再另开原版 Screen，也不再占用左侧「扩展」分组。
 *
 * <p>三个子页各自保留原来的选区、滚动与输入状态；切换标签只取消上一个子页的按下/焦点，
 * 不会重建页面实例。</p>
 */
public final class TagAdminPage implements AddonPage {

    private static final String[] TAB_KEYS = {
            "gui.module_shop_tags.admin.tab.tags",
            "gui.module_shop_tags.admin.tab.batch",
            "gui.module_shop_tags.admin.tab.dimension"
    };
    private static final float TAB_H = 18.0F;
    /** 内嵌页底部原本留出一截空白，和「每日商店」管理列表对齐后向下补足。 */
    private static final float PAGE_EXTRA = 32.0F;

    private final AddonPage[] pages = {new TagPanelPage(), new BatchPage(), new DimensionPage()};
    private final List<float[]> tabRects = new ArrayList<>();
    private int active;

    @Override
    public void init(AddonPageHost host) {
        for (AddonPage page : pages) {
            page.init(host);
        }
        // 三个子页的输入框都登记到了同一个 Screen；只让当前页的可见，其余先藏起来。
        for (int i = 0; i < pages.length; i++) {
            if (i != active) {
                hideInputs(pages[i]);
            }
        }
    }

    private static void hideInputs(AddonPage page) {
        if (page instanceof TagPanelPage tagPage) {
            tagPage.hideInputs();
        } else if (page instanceof BatchPage batchPage) {
            batchPage.hideInputs();
        } else if (page instanceof DimensionPage dimensionPage) {
            dimensionPage.hideInputs();
        }
    }

    private AddonFrame body(AddonFrame f) {
        // 内嵌页可用高度 = 总高度 - 标签页按钮行 - 间距。
        // 教训：以前这里写的是 `+ PAGE_EXTRA`（比可用区域还高 32px）→ 底部「保存/删除/关闭」被推出可视区；
        // 后来又矫枉过正写成 `- PAGE_EXTRA` → 面板底部离窗口下沿还差一截（边框"太上了"）。
        // 正确值就是**正好等于可用高度**，不要额外加减。
        float bodyH = f.h() - TAB_H - 6.0F;
        return new AddonFrame(f.host(), f.x(), f.y() + TAB_H + 6.0F, f.w(),
                Math.max(40.0F, bodyH), f.mouseX(), f.mouseY(), f.dtMs());
    }

    private void switchTo(int index) {
        if (index < 0 || index >= pages.length || index == active) {
            return;
        }
        AddonPage previous = pages[active];
        previous.cancelInput();
        // 子页各自管理自己的输入框：切走时隐藏，避免不可见的 EditBox 继续接收键盘/点击。
        if (previous instanceof TagPanelPage tagPage) {
            tagPage.hideInputs();
        } else if (previous instanceof BatchPage batchPage) {
            batchPage.hideInputs();
        } else if (previous instanceof DimensionPage dimensionPage) {
            dimensionPage.hideInputs();
        }
        active = index;
    }

    @Override
    public void render(Canvas canvas, AddonFrame f) {
        tabRects.clear();
        float gap = 4.0F;
        float tw = Math.max(40.0F, (f.w() - gap * (TAB_KEYS.length - 1)) / TAB_KEYS.length);
        for (int i = 0; i < TAB_KEYS.length; i++) {
            float tx = f.x() + i * (tw + gap);
            tabRects.add(new float[]{tx, f.y(), tw, TAB_H});
            boolean hover = f.mouseX() >= tx && f.mouseX() < tx + tw
                    && f.mouseY() >= f.y() && f.mouseY() < f.y() + TAB_H;
            V2.button(canvas, Component.translatable(TAB_KEYS[i]).getString(),
                    i == active ? V2.Btn.PRIMARY : V2.Btn.NORMAL, tx, f.y(), tw, TAB_H, hover ? 1.0F : 0.0F);
            Draw.stroke(canvas, tx, f.y(), tw, TAB_H, V2.R, 1.0F,
                    i == active ? ShopTheme.borderDim() : ShopTheme.border());
        }
        pages[active].render(canvas, body(f));
    }

    @Override
    public boolean mouseClicked(AddonFrame f, double mouseX, double mouseY, int button) {
        for (int i = 0; i < tabRects.size(); i++) {
            float[] r = tabRects.get(i);
            if (mouseX >= r[0] && mouseX < r[0] + r[2] && mouseY >= r[1] && mouseY < r[1] + r[3]) {
                switchTo(i);
                return true;
            }
        }
        return pages[active].mouseClicked(body(f), mouseX, mouseY, button);
    }

    @Override
    public void clickedOutside() {
        pages[active].clickedOutside();
    }

    @Override
    public boolean mouseReleased(AddonFrame f, double mouseX, double mouseY, int button) {
        return pages[active].mouseReleased(body(f), mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(AddonFrame f, double mouseX, double mouseY, int button, double dragX, double dragY) {
        return pages[active].mouseDragged(body(f), mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseScrolled(AddonFrame f, double mouseX, double mouseY, double scrollY) {
        return pages[active].mouseScrolled(body(f), mouseX, mouseY, scrollY);
    }

    @Override
    public void cancelInput() {
        for (AddonPage page : pages) {
            page.cancelInput();
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        return pages[active].keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        return pages[active].keyReleased(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        return pages[active].charTyped(codePoint, modifiers);
    }

    @Override
    public boolean isInputFocused() {
        return pages[active].isInputFocused();
    }
}
