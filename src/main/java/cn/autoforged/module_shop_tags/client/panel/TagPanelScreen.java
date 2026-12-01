package cn.autoforged.module_shop_tags.client.panel;

import cn.autoforged.module_shop_tags.client.ClientTagPanelState;
import cn.autoforged.module_shop_tags.client.TagPanelClient;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * 标签管理界面（原版控件版）。
 *
 * <p>走原版控件而不是自绘：即使在主模组 Skija 渲染不可用的环境里也能打开，
 * 这是 {@code ShopModules} 注册的兜底 Screen，也是管理页「标签管理」按钮的落点。</p>
 */
public final class TagPanelScreen extends Screen {

    private static final int ROW_H = 18;
    private static final int LIST_TOP = 66;

    private final Screen parent;
    private EditBox search;
    private int scroll;
    private List<ClientTagPanelState.TagRow> filtered = List.of();
    private String filterKey = "";

    public TagPanelScreen(Screen parent) {
        super(Component.translatable("gui.module_shop_tags.tag_manager"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int top = 34;
        this.search = new EditBox(this.font, this.width / 2 - 150, top, 180, 18, Component.translatable("gui.module_shop_tags.search"));
        this.search.setResponder(value -> {
            this.scroll = 0;
            this.refreshList();
        });
        this.addRenderableWidget(this.search);
        this.addRenderableWidget(Button.builder(Component.translatable("gui.module_shop_tags.refresh"),
                button -> TagPanelClient.requestSnapshot()).bounds(this.width / 2 + 36, top, 56, 18).build());
        this.addRenderableWidget(Button.builder(Component.translatable("gui.module_shop_tags.reload"),
                button -> TagPanelClient.requestReload()).bounds(this.width / 2 + 96, top, 56, 18).build());
        this.addRenderableWidget(Button.builder(Component.translatable("gui.module_shop_tags.back"),
                button -> this.onClose()).bounds(this.width / 2 - 40, this.height - 30, 80, 20).build());
        this.refreshList();
        if (!ClientTagPanelState.loaded()) {
            TagPanelClient.requestSnapshot();
        }
    }

    private void refreshList() {
        String key = this.search == null ? "" : this.search.getValue().trim().toLowerCase(java.util.Locale.ROOT);
        if (key.equals(this.filterKey) && !this.filtered.isEmpty()) {
            return;
        }
        this.filterKey = key;
        List<ClientTagPanelState.TagRow> out = new ArrayList<>();
        for (ClientTagPanelState.TagRow row : ClientTagPanelState.tags()) {
            if (key.isEmpty() || row.key().toLowerCase(java.util.Locale.ROOT).contains(key)
                    || row.displayName().toLowerCase(java.util.Locale.ROOT).contains(key)) {
                out.add(row);
            }
        }
        this.filtered = List.copyOf(out);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics, mouseX, mouseY, partialTick);
        this.refreshList();
        graphics.drawCenteredString(this.font, this.title, this.width / 2, 14, 0xFFFFFF);
        String count = Component.translatable("gui.module_shop_tags.count", this.filtered.size(),
                ClientTagPanelState.tags().size()).getString();
        graphics.drawString(this.font, count, 16, 46, 0xA0A0A0, false);
        String providers = Component.translatable("gui.module_shop_tags.providers",
                ClientTagPanelState.providers().size()).getString();
        graphics.drawString(this.font, providers, this.width - 16 - this.font.width(providers), 46, 0xA0A0A0, false);
        super.render(graphics, mouseX, mouseY, partialTick);

        int visible = Math.max(1, (this.height - LIST_TOP - 44) / ROW_H);
        int maxScroll = Math.max(0, this.filtered.size() - visible);
        if (this.scroll > maxScroll) {
            this.scroll = maxScroll;
        }
        if (this.filtered.isEmpty()) {
            graphics.drawCenteredString(this.font, Component.translatable("gui.module_shop_tags.empty"),
                    this.width / 2, LIST_TOP + 8, 0x808080);
            return;
        }
        int y = LIST_TOP;
        for (int i = this.scroll; i < this.filtered.size() && i < this.scroll + visible; i++) {
            ClientTagPanelState.TagRow row = this.filtered.get(i);
            boolean hovered = mouseY >= y && mouseY < y + ROW_H;
            if (hovered) {
                graphics.fill(12, y - 3, this.width - 12, y + ROW_H - 5, 0x30FFFFFF);
            }
            int color = row.enabled() ? 0xFFFFFF : 0x808080;
            graphics.drawString(this.font, row.key(), 16, y, color, false);
            graphics.drawString(this.font, row.displayName(), 16 + Math.min(240, this.width / 3), y, 0xC0C0C0, false);
            String group = this.groupName(row.groupId());
            graphics.drawString(this.font, group, this.width - 150, y, 0x9AA0A6, false);
            String category = Component.translatable("gui.module_shop_tags.category." + row.category()).getString();
            graphics.drawString(this.font, category, this.width - 236, y, 0x6B7280, false);
            graphics.drawString(this.font, Component.translatable(row.enabled()
                    ? "gui.module_shop_tags.enabled" : "gui.module_shop_tags.disabled"), this.width - 60, y,
                    row.enabled() ? 0x3DD68C : 0x6B7280, false);
            y += ROW_H;
        }
    }

    private String groupName(String groupId) {
        for (ClientTagPanelState.GroupRow group : ClientTagPanelState.groups()) {
            if (group.id().equals(groupId)) {
                return group.displayName();
            }
        }
        return groupId;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY != 0) {
            this.scroll = Math.max(0, this.scroll - (int) Math.signum(scrollY) * 3);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }
}
