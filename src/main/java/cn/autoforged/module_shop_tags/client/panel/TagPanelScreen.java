package cn.autoforged.module_shop_tags.client.panel;

import cn.autoforged.module_shop_tags.client.ClientTagPanelState;
import cn.autoforged.module_shop_tags.client.ClientTagResultState;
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
 * 这是 {@code ShopModules} 注册的兜底 Screen，也是管理页「标签管理」按钮的落点。
 * 功能与 v2 页面保持对等：搜索、选择、编辑 key/显示名/分组/排序、启用切换、删除。</p>
 */
public final class TagPanelScreen extends Screen {

    private static final int ROW_H = 18;
    private static final int LIST_TOP = 114;

    private final Screen parent;
    private EditBox search;
    private EditBox keyBox;
    private EditBox nameBox;
    private EditBox groupBox;
    private EditBox sortBox;
    private Button saveButton;
    private Button deleteButton;
    private Button toggleButton;
    private int scroll;
    private boolean editEnabled = true;
    private boolean groupMode;
    private String groupFilter = "";
    private String selectedKey = "";
    private List<ClientTagPanelState.TagRow> filtered = List.of();
    private List<DisplayRow> rows = List.of();
    private String filterKey = "";
    private boolean treeMode = true;
    private final java.util.Set<String> collapsedGroups = new java.util.HashSet<>();

    /** 树形视图的一行：{@code tag == null} 表示可折叠的分组头。 */
    private record DisplayRow(String groupId, ClientTagPanelState.TagRow tag) {
        boolean header() {
            return tag == null;
        }
    }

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
            this.filterKey = "";
            this.refreshList();
        });
        this.addRenderableWidget(this.search);
        this.addRenderableWidget(Button.builder(Component.translatable("gui.module_shop_tags.refresh"),
                button -> TagPanelClient.requestSnapshot()).bounds(this.width / 2 + 36, top, 56, 18).build());
        this.addRenderableWidget(Button.builder(Component.translatable("gui.module_shop_tags.reload"),
                button -> TagPanelClient.requestReload()).bounds(this.width / 2 + 96, top, 56, 18).build());

        int formTop = 60;
        this.keyBox = new EditBox(this.font, 16, formTop, 200, 18, Component.translatable("gui.module_shop_tags.editor.key"));
        this.keyBox.setHint(Component.translatable("gui.module_shop_tags.editor.key_hint"));
        this.addRenderableWidget(this.keyBox);
        this.nameBox = new EditBox(this.font, 224, formTop, 150, 18, Component.translatable("gui.module_shop_tags.editor.name"));
        this.nameBox.setHint(Component.translatable("gui.module_shop_tags.editor.name"));
        this.addRenderableWidget(this.nameBox);
        this.groupBox = new EditBox(this.font, 382, formTop, 110, 18, Component.translatable("gui.module_shop_tags.editor.group"));
        this.groupBox.setHint(Component.translatable("gui.module_shop_tags.editor.group"));
        this.addRenderableWidget(this.groupBox);
        this.sortBox = new EditBox(this.font, 500, formTop, 44, 18, Component.translatable("gui.module_shop_tags.editor.sort"));
        this.sortBox.setValue("0");
        this.addRenderableWidget(this.sortBox);
        this.toggleButton = Button.builder(toggleLabel(), button -> {
            this.editEnabled = !this.editEnabled;
            button.setMessage(toggleLabel());
        }).bounds(552, formTop, 92, 18).build();
        this.addRenderableWidget(this.toggleButton);
        this.saveButton = Button.builder(Component.translatable("gui.module_shop_tags.editor.save"),
                button -> this.submit()).bounds(16, formTop + 24, 88, 18).build();
        this.addRenderableWidget(this.saveButton);
        this.deleteButton = Button.builder(Component.translatable("gui.module_shop_tags.editor.delete"),
                button -> this.deleteSelected()).bounds(110, formTop + 24, 88, 18).build();
        this.addRenderableWidget(this.deleteButton);
        this.addRenderableWidget(Button.builder(Component.translatable("gui.module_shop_tags.editor.new"),
                button -> {
                    this.groupMode = false;
                    this.clearForm();
                }).bounds(204, formTop + 24, 88, 18).build());
        this.addRenderableWidget(Button.builder(Component.translatable("gui.module_shop_tags.editor.group_title"),
                button -> {
                    this.groupMode = true;
                    this.clearForm();
                }).bounds(298, formTop + 24, 88, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(groupFilterLabel()), button -> {
            this.cycleGroupFilter();
            button.setMessage(Component.literal(groupFilterLabel()));
        }).bounds(392, formTop + 24, 130, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal(treeModeLabel()), button -> {
            this.treeMode = !this.treeMode;
            this.filterKey = "";
            this.refreshList();
            button.setMessage(Component.literal(treeModeLabel()));
        }).bounds(526, formTop + 24, 62, 18).build());

        this.addRenderableWidget(Button.builder(Component.translatable("gui.module_shop_tags.back"),
                button -> this.onClose()).bounds(this.width / 2 - 40, this.height - 28, 80, 20).build());
        this.refreshList();
        if (!ClientTagPanelState.loaded()) {
            TagPanelClient.requestSnapshot();
        }
        TagPanelClient.requestUsage();
    }

    private Component toggleLabel() {
        return Component.translatable("gui.module_shop_tags.editor.toggle").copy()
                .append(Component.literal(": "))
                .append(Component.translatable(this.editEnabled
                        ? "gui.module_shop_tags.enabled" : "gui.module_shop_tags.disabled"));
    }

    private void clearForm() {
        this.selectedKey = "";
        this.keyBox.setValue("");
        this.nameBox.setValue("");
        this.groupBox.setValue("");
        this.groupBox.setVisible(!this.groupMode);
        this.sortBox.setValue("0");
        this.editEnabled = true;
        if (this.toggleButton != null) {
            this.toggleButton.setMessage(toggleLabel());
        }
    }

    private void fillForm(ClientTagPanelState.TagRow row) {
        this.groupMode = false;
        this.groupBox.setVisible(true);
        this.selectedKey = row.key();
        this.keyBox.setValue(row.key());
        this.nameBox.setValue(row.displayName());
        this.groupBox.setValue(row.groupId());
        this.sortBox.setValue(String.valueOf(row.sortOrder()));
        this.editEnabled = row.enabled();
        if (this.toggleButton != null) {
            this.toggleButton.setMessage(toggleLabel());
        }
    }

    private void submit() {
        if (this.groupMode) {
            String id = this.keyBox.getValue().trim();
            if (id.isBlank()) {
                return;
            }
            int sort;
            try {
                sort = Integer.parseInt(this.sortBox.getValue().trim());
            } catch (NumberFormatException error) {
                sort = 0;
            }
            TagPanelClient.saveGroup(id, this.nameBox.getValue().trim(), sort);
            return;
        }
        String key = this.keyBox.getValue().trim();
        int split = key.indexOf(':');
        String source = split < 0 ? "custom" : key.substring(0, split);
        String rawId = split < 0 ? key : key.substring(split + 1);
        if (rawId.isBlank()) {
            return;
        }
        int sort;
        try {
            sort = Integer.parseInt(this.sortBox.getValue().trim());
        } catch (NumberFormatException error) {
            sort = 0;
        }
        TagPanelClient.saveTag(source, rawId, this.nameBox.getValue().trim(), this.groupBox.getValue().trim(),
                sort, this.editEnabled);
    }

    private void deleteSelected() {
        if (!this.selectedKey.isBlank()) {
            if (this.groupMode) {
                TagPanelClient.deleteGroup(this.selectedKey);
            } else {
                TagPanelClient.deleteTag(this.selectedKey);
            }
            this.clearForm();
        }
    }

    private String treeModeLabel() {
        return Component.translatable(this.treeMode
                ? "gui.module_shop_tags.editor.flat" : "gui.module_shop_tags.editor.tree").getString();
    }

    private String groupFilterLabel() {
        if (this.groupFilter.isBlank()) {
            return Component.translatable("gui.module_shop_tags.editor.filter_all").getString();
        }
        return Component.translatable("gui.module_shop_tags.editor.filter_group", groupName(this.groupFilter)).getString();
    }

    private void cycleGroupFilter() {
        List<String> ids = new ArrayList<>();
        ids.add("");
        for (ClientTagPanelState.GroupRow group : ClientTagPanelState.groups()) {
            ids.add(group.id());
        }
        this.groupFilter = ids.get((ids.indexOf(this.groupFilter) + 1) % ids.size());
        this.scroll = 0;
        this.filterKey = "";
        this.refreshList();
    }

    private void refreshList() {
        String key = this.search == null ? "" : this.search.getValue().trim().toLowerCase(java.util.Locale.ROOT);
        String cacheKey = this.groupFilter + "|" + key + "|" + this.treeMode + "|" + this.collapsedGroups.hashCode();
        if (cacheKey.equals(this.filterKey) && !this.filtered.isEmpty()) {
            return;
        }
        this.filterKey = cacheKey;
        List<ClientTagPanelState.TagRow> out = new ArrayList<>();
        for (ClientTagPanelState.TagRow row : ClientTagPanelState.tags()) {
            if (!this.groupFilter.isBlank() && !this.groupFilter.equals(row.groupId())) {
                continue;
            }
            if (key.isEmpty() || row.key().toLowerCase(java.util.Locale.ROOT).contains(key)
                    || row.displayName().toLowerCase(java.util.Locale.ROOT).contains(key)) {
                out.add(row);
            }
        }
        this.filtered = List.copyOf(out);
        this.rows = buildRows(this.filtered);
    }

    /** 平铺：每个标签一行；树形：分组头 + 未折叠成员（分组顺序取服务端快照）。 */
    private List<DisplayRow> buildRows(List<ClientTagPanelState.TagRow> tags) {
        List<DisplayRow> out = new ArrayList<>();
        if (!this.treeMode) {
            for (ClientTagPanelState.TagRow row : tags) {
                out.add(new DisplayRow(row.groupId(), row));
            }
            return List.copyOf(out);
        }
        List<String> order = new ArrayList<>();
        for (ClientTagPanelState.GroupRow group : ClientTagPanelState.groups()) {
            order.add(group.id());
        }
        for (ClientTagPanelState.TagRow row : tags) {
            if (!order.contains(row.groupId())) {
                order.add(row.groupId());
            }
        }
        for (String groupId : order) {
            List<ClientTagPanelState.TagRow> members = new ArrayList<>();
            for (ClientTagPanelState.TagRow row : tags) {
                if (groupId.equals(row.groupId())) {
                    members.add(row);
                }
            }
            if (members.isEmpty()) {
                continue;
            }
            out.add(new DisplayRow(groupId, null));
            if (!this.collapsedGroups.contains(groupId)) {
                for (ClientTagPanelState.TagRow row : members) {
                    out.add(new DisplayRow(groupId, row));
                }
            }
        }
        return List.copyOf(out);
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

        String result = resultText();
        if (!result.isBlank()) {
            graphics.drawString(this.font, result, 300, 84, ClientTagResultState.error().isBlank() ? 0x3DD68C : 0xE5484D, false);
        }

        int visible = Math.max(1, (this.height - LIST_TOP - 44) / ROW_H);
        int maxScroll = Math.max(0, this.rows.size() - visible);
        if (this.scroll > maxScroll) {
            this.scroll = maxScroll;
        }
        if (this.rows.isEmpty()) {
            graphics.drawCenteredString(this.font, Component.translatable("gui.module_shop_tags.empty"),
                    this.width / 2, LIST_TOP + 8, 0x808080);
            return;
        }
        int y = LIST_TOP;
        for (int i = this.scroll; i < this.rows.size() && i < this.scroll + visible; i++) {
            DisplayRow display = this.rows.get(i);
            if (display.header()) {
                boolean closed = this.collapsedGroups.contains(display.groupId());
                graphics.fill(12, y - 3, this.width - 12, y + ROW_H - 5, 0x402E323B);
                graphics.drawString(this.font, (closed ? "\u25B8 " : "\u25BE ") + this.groupName(display.groupId()),
                        16, y, 0xC0C0C0, false);
                graphics.drawString(this.font, "(" + this.countInGroup(display.groupId()) + ")",
                        this.width - 60, y, 0x6B7280, false);
                y += ROW_H;
                continue;
            }
            ClientTagPanelState.TagRow row = display.tag();
            boolean hovered = mouseY >= y && mouseY < y + ROW_H;
            boolean selected = row.key().equals(this.selectedKey);
            if (hovered || selected) {
                graphics.fill(12, y - 3, this.width - 12, y + ROW_H - 5, selected ? 0x504A90FF : 0x30FFFFFF);
            }
            int color = row.enabled() ? 0xFFFFFF : 0x808080;
            graphics.drawString(this.font, row.key(), 30, y, color, false);
            graphics.drawString(this.font, row.displayName(), 30 + Math.min(240, this.width / 3), y, 0xC0C0C0, false);
            String group = this.groupName(row.groupId());
            graphics.drawString(this.font, group, this.width - 150, y, 0x9AA0A6, false);
            int used = ClientTagPanelState.usageOf(row.key());
            graphics.drawString(this.font, used <= 0 ? "-" : String.valueOf(used), this.width - 184, y,
                    used > 0 ? 0xF0A02A : 0x6B7280, false);
            String category = Component.translatable("gui.module_shop_tags.category." + row.category()).getString();
            graphics.drawString(this.font, category, this.width - 236, y, 0x6B7280, false);
            graphics.drawString(this.font, Component.translatable(row.enabled()
                    ? "gui.module_shop_tags.enabled" : "gui.module_shop_tags.disabled"), this.width - 60, y,
                    row.enabled() ? 0x3DD68C : 0x6B7280, false);
            y += ROW_H;
        }
    }

    private static String resultText() {
        if (ClientTagResultState.revision() == 0) {
            return "";
        }
        if (ClientTagResultState.error().isBlank()) {
            return Component.translatable("gui.module_shop_tags.editor.saved", ClientTagResultState.key()).getString();
        }
        return Component.translatable("gui.module_shop_tags.editor.error."
                + ClientTagResultState.error()).getString();
    }

    private int countInGroup(String groupId) {
        int count = 0;
        for (ClientTagPanelState.TagRow row : this.filtered) {
            if (groupId.equals(row.groupId())) {
                count++;
            }
        }
        return count;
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
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && mouseY >= LIST_TOP - 3 && mouseY < this.height - 32) {
            int index = this.scroll + (int) ((mouseY - (LIST_TOP - 3)) / ROW_H);
            if (index >= 0 && index < this.rows.size()) {
                DisplayRow clicked = this.rows.get(index);
                if (clicked.header()) {
                    if (!this.collapsedGroups.remove(clicked.groupId())) {
                        this.collapsedGroups.add(clicked.groupId());
                    }
                    this.filterKey = "";
                    this.refreshList();
                } else {
                    this.fillForm(clicked.tag());
                }
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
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
