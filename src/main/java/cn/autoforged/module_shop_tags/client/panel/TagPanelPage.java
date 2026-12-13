package cn.autoforged.module_shop_tags.client.panel;

import cn.autoforged.module_shop_tags.client.ClientTagPanelState;
import cn.autoforged.module_shop_tags.client.ClientTagResultState;
import cn.autoforged.module_shop_tags.client.TagPanelClient;
import cn.autoforged.module_shop_tags.core.model.TagSourceType;
import cn.autoforged.module_shop.api.client.AddonFrame;
import cn.autoforged.module_shop.api.client.AddonPage;
import cn.autoforged.module_shop.api.client.AddonPageHost;
import cn.autoforged.module_shop.api.client.ShopTheme;
import cn.autoforged.module_shop.client.ui.render.Draw;
import cn.autoforged.module_shop.client.ui.render.Text;
import cn.autoforged.module_shop.client.ui.v2.ListTable;
import cn.autoforged.module_shop.client.ui.v2.V2;
import cn.autoforged.module_shop.client.ui.widget.SkiaTextField;
import io.github.humbleui.skija.Canvas;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;
import java.util.Set;
import net.minecraft.network.chat.Component;

/**
 * 标签管理页（UI v2 版）：列表 + 右侧编辑器，支持标签定义的新增/修改/删除与启用切换。
 *
 * <p>所有写操作都只发请求，界面等服务器回推快照后刷新；本地不预改列表，避免服务端拒绝时
 * 出现「界面已改、磁盘没改」的假象。编辑面板同时提供分组 id 与排序号，删除前显示引用数。</p>
 */
public final class TagPanelPage implements AddonPage {

    private static final ListTable TABLE = new ListTable();
    private static final String[] HEADS = {"来源", "标签 ID", "显示名", "分组", "关联", "状态"};
    private static final Text.Align[] ALIGNS = {
            Text.Align.LEFT, Text.Align.LEFT, Text.Align.LEFT, Text.Align.LEFT, Text.Align.RIGHT, Text.Align.RIGHT
    };

    private static final float EDITOR_W = 328.0F;
    /** 编辑器里可选的来源顺序：阶段放第一位，便于 FTB/KubeJS 场景直接建标签。 */
    private static final TagSourceType[] SOURCE_ORDER = {
            TagSourceType.STAGE, TagSourceType.PLAYER_NBT, TagSourceType.PERMISSION, TagSourceType.QUEST,
            TagSourceType.ENTITY_TAG, TagSourceType.PROFESSION, TagSourceType.ITEM_COMPONENT,
            TagSourceType.CUSTOM
    };

    private AddonPageHost host;
    private String query = "";
    private String groupFilter = "";
    private boolean groupMode;
    private boolean treeMode = true;
    private final Set<String> collapsedGroups = new HashSet<>();
    private List<DisplayRow> displayRows = List.of();
    private String displayKey = "";

    /** 树形视图的一行：{@code tag == null} 表示可折叠的分组头。 */
    private record DisplayRow(String groupId, ClientTagPanelState.TagRow tag) {
        boolean header() {
            return tag == null;
        }
    }

    private float btnRefreshX, btnRefreshY, btnRefreshW;
    private float btnReloadX, btnReloadY, btnReloadW;
    private float btnNewX, btnNewY, btnNewW;
    private float btnGroupX, btnGroupY, btnGroupW;
    private float btnManageX, btnManageY, btnManageW;
    private float btnTreeX, btnTreeY, btnTreeW;
    private float btnH;

    private SkiaTextField searchField;
    private SkiaTextField keyField;
    private SkiaTextField nameField;
    private SkiaTextField groupField;
    private SkiaTextField sortField;
    private SkiaTextField validityField;
    private boolean editorOpen;
    private boolean editEnabled = true;
    private TagSourceType editSource = TagSourceType.STAGE;
    private boolean stageAdd = true;
    private String editingKey = "";
    private int editingValidityDays;
    private long editingExpiresAt;
    private String pendingSelectKey = "";
    private long syncedResultRevision;

    private float saveX, saveY, saveW;
    private float deleteX, deleteY, deleteW;
    private float toggleX, toggleY, toggleW;
    private float closeX, closeY, closeW;
    private float keyY, nameY, groupY, sortY, validityY, stageY, stageX, stageW;
    private final List<float[]> sourceRects = new ArrayList<>();

    @Override
    public void init(AddonPageHost host) {
        this.host = host;
        this.searchField = field(host, 64, "gui.module_shop_tags.search").onChange(value -> {
            this.query = value == null ? "" : value;
        });
        this.keyField = field(host, 160, "gui.module_shop_tags.editor.key_hint");
        this.nameField = field(host, 64, "gui.module_shop_tags.editor.name");
        this.groupField = field(host, 48, "gui.module_shop_tags.editor.group");
        this.sortField = field(host, 6, "gui.module_shop_tags.editor.sort");
        this.validityField = field(host, 4, "gui.module_shop_tags.editor.validity_hint");
        setEditorVisible(false);
        if (!ClientTagPanelState.loaded()) {
            TagPanelClient.requestSnapshot();
        }
        TagPanelClient.requestUsage();
    }

    private static SkiaTextField field(AddonPageHost host, int maxLength, String hintKey) {
        SkiaTextField field = new SkiaTextField(host.screen(), host.font(), maxLength)
                .placeholder(Component.translatable(hintKey).getString())
                .clearable(true)
                .fontSize(V2.FS_S);
        host.registerInput(field.editBox());
        return field;
    }

    private void setEditorVisible(boolean visible) {
        this.editorOpen = visible;
        for (SkiaTextField field : new SkiaTextField[]{this.keyField, this.nameField, this.groupField, this.sortField, this.validityField}) {
            if (field != null) {
                field.visible(visible);
                field.editBox().setVisible(visible);
            }
        }
    }

    /** 页面被切走时只隐藏控件，不改变“编辑器是否打开”的状态，回来时仍恢复到原来的编辑内容。 */
    public void hideInputs() {
        for (SkiaTextField field : new SkiaTextField[]{this.searchField, this.keyField, this.nameField, this.groupField, this.sortField, this.validityField}) {
            if (field != null) {
                field.visible(false);
                field.editBox().setVisible(false);
            }
        }
    }

    @Override
    public void render(Canvas c, AddonFrame f) {
        float x = f.x();
        float y = f.y();
        float w = f.w();
        float h = Math.max(40.0F, f.barTop() - y);
        float cy = y + V2.CTRL / 2 + 4;
        // 从别的页签切回来时恢复搜索框与编辑器输入框；分组编辑模式下不显示“分组”字段。
        this.searchField.visible(true);
        this.searchField.editBox().setVisible(true);
        syncResult();
        if (this.editorOpen) {
            setEditorVisible(true);
            this.groupField.visible(!this.groupMode);
            this.groupField.editBox().setVisible(!this.groupMode);
        }
        float listW = this.editorOpen ? Math.max(220.0F, w - EDITOR_W - 12.0F) : w;

        String title = Component.translatable("gui.module_shop_tags.tag_manager").getString();
        float titleW = V2.bold(c, title, V2.FS_T, ShopTheme.text(), x, cy, listW * 0.5F, Text.Align.LEFT);
        String count = Component.translatable("gui.module_shop_tags.count",
                visibleRows().size(), ClientTagPanelState.tags().size()).getString();
        V2.text(c, count, V2.FS_S, ShopTheme.text3(), x + titleW + 8.0F, cy,
                Math.max(24.0F, listW * 0.5F - titleW - 8.0F), Text.Align.LEFT);

        this.btnH = V2.CTRL;
        this.btnNewW = Math.max(56.0F, V2.buttonWidth(Component.translatable("gui.module_shop_tags.editor.new").getString()) + 12.0F);
        this.btnRefreshW = Math.max(48.0F, V2.buttonWidth(Component.translatable("gui.module_shop_tags.refresh").getString()) + 12.0F);
        this.btnReloadW = Math.max(48.0F, V2.buttonWidth(Component.translatable("gui.module_shop_tags.reload").getString()) + 12.0F);
        this.btnReloadX = x + listW - this.btnReloadW;
        this.btnReloadY = y + 2;
        this.btnRefreshX = this.btnReloadX - this.btnRefreshW - 6;
        this.btnRefreshY = this.btnReloadY;
        this.btnNewX = this.btnRefreshX - this.btnNewW - 6;
        this.btnNewY = this.btnReloadY;
        button(c, Component.translatable("gui.module_shop_tags.editor.new").getString(), V2.Btn.PRIMARY,
                this.btnNewX, this.btnNewY, this.btnNewW, this.btnH, hover(f, this.btnNewX, this.btnNewY, this.btnNewW) ? 1.0F : 0.0F);
        button(c, Component.translatable("gui.module_shop_tags.refresh").getString(), V2.Btn.NORMAL,
                this.btnRefreshX, this.btnRefreshY, this.btnRefreshW, this.btnH, hover(f, this.btnRefreshX, this.btnRefreshY, this.btnRefreshW) ? 1.0F : 0.0F);
        button(c, Component.translatable("gui.module_shop_tags.reload").getString(), V2.Btn.NORMAL,
                this.btnReloadX, this.btnReloadY, this.btnReloadW, this.btnH, hover(f, this.btnReloadX, this.btnReloadY, this.btnReloadW) ? 1.0F : 0.0F);

        float filterY = y + this.btnH + 6;
        this.searchField.bounds(x, filterY, 170, V2.CTRL).render(c, f.mouseX(), f.mouseY(), f.dtMs());
        this.btnGroupX = x + 176;
        this.btnGroupW = Math.max(92.0F, V2.buttonWidth(groupFilterLabel()) + 12.0F);
        this.btnGroupY = filterY;
        button(c, groupFilterLabel(), V2.Btn.NORMAL, this.btnGroupX, filterY, this.btnGroupW, V2.CTRL,
                hover(f, this.btnGroupX, filterY, this.btnGroupW) ? 1.0F : 0.0F);
        this.btnManageX = this.btnGroupX + this.btnGroupW + 6;
        this.btnManageW = Math.max(56.0F, V2.buttonWidth(Component.translatable("gui.module_shop_tags.editor.manage_groups").getString()) + 12.0F);
        this.btnManageY = filterY;
        button(c, Component.translatable("gui.module_shop_tags.editor.manage_groups").getString(), V2.Btn.NORMAL,
                this.btnManageX, filterY, this.btnManageW, V2.CTRL,
                hover(f, this.btnManageX, filterY, this.btnManageW) ? 1.0F : 0.0F);
        this.btnTreeX = this.btnManageX + this.btnManageW + 6;
        String treeLabel = Component.translatable(this.treeMode
                ? "gui.module_shop_tags.editor.flat" : "gui.module_shop_tags.editor.tree").getString();
        this.btnTreeW = Math.max(48.0F, V2.buttonWidth(treeLabel) + 12.0F);
        this.btnTreeY = filterY;
        button(c, treeLabel, V2.Btn.NORMAL, this.btnTreeX, filterY, this.btnTreeW, V2.CTRL,
                hover(f, this.btnTreeX, filterY, this.btnTreeW) ? 1.0F : 0.0F);

        float tableY = filterY + V2.CTRL + 8;
        float tableH = h - (tableY - y) - V2.FOOT;
        float[][] cols = V2.columns(x, listW, 10, 8, 118, 0, 132, 92, 44, 56);
        TABLE.layout(x, tableY, listW, Math.max(V2.ROW * 3, tableH), cols, HEADS, ALIGNS, null);
        V2.tableHead(c, x, tableY, listW, cols, HEADS, ALIGNS, -1, false);

        List<DisplayRow> rows = displayRows();
        if (rows.isEmpty()) {
            V2.empty(c, Component.translatable("gui.module_shop_tags.empty").getString(),
                    x, tableY + V2.HEAD, listW, Math.max(V2.ROW * 2, tableH - V2.HEAD));
        } else {
            TABLE.render(c, this.host == null ? null : this.host.items(), f.mouseX(), f.mouseY(), f.dtMs(), rows.size(),
                    (cv, row, ry, hover) -> {
                        DisplayRow display = rows.get(row);
                        float rowCy = ry + V2.ROW / 2;
                        if (display.header()) {
                            Draw.fill(cv, cols[0][0] - 6, ry + 2, listW - 4, V2.ROW - 4, 3.0F, ShopTheme.rowHover());
                            boolean closed = collapsedGroups.contains(display.groupId());
                            V2.text(cv, (closed ? "▸ " : "▾ ") + groupName(display.groupId()), V2.FS_S, ShopTheme.text2(),
                                    cols[0][0], rowCy, Math.max(120.0F, listW - 120.0F), Text.Align.LEFT);
                            V2.text(cv, String.valueOf(countInGroup(display.groupId())), V2.FS_S, ShopTheme.text3(),
                                    cols[5][0], rowCy, cols[5][1], Text.Align.RIGHT);
                            return;
                        }
                        ClientTagPanelState.TagRow entry = display.tag();
                        Draw.fill(cv, cols[0][0] - 6, ry + 4, 2.0F, V2.ROW - 8, 1.0F, entry.enabled() ? ShopTheme.green() : ShopTheme.text3());
                        V2.text(cv, entry.namespace() + " · " + categoryLabel(entry.category()), V2.FS_S, ShopTheme.text2(),
                                cols[0][0], rowCy, cols[0][1], Text.Align.LEFT);
                        V2.text(cv, entry.rawId(), V2.FS, entry.enabled() ? ShopTheme.text() : ShopTheme.text3(), cols[1][0], rowCy, cols[1][1], Text.Align.LEFT);
                        V2.text(cv, entry.displayName(), V2.FS_S, ShopTheme.text2(), cols[2][0], rowCy, cols[2][1], Text.Align.LEFT);
                        V2.text(cv, groupName(entry.groupId()), V2.FS_S, ShopTheme.text3(), cols[3][0], rowCy, cols[3][1], Text.Align.LEFT);
                        int used = ClientTagPanelState.usageOf(entry.key());
                        V2.text(cv, used <= 0 ? "—" : String.valueOf(used), V2.FS_S, used > 0 ? ShopTheme.text2() : ShopTheme.text3(),
                                cols[4][0], rowCy, cols[4][1], Text.Align.RIGHT);
                        V2.text(cv, Component.translatable(entry.enabled()
                                        ? "gui.module_shop_tags.enabled" : "gui.module_shop_tags.disabled").getString(),
                                V2.FS_S, entry.enabled() ? ShopTheme.green() : ShopTheme.text3(), cols[5][0], rowCy, cols[5][1], Text.Align.RIGHT);
                    });
            if (TABLE.hoverRow() >= 0 && TABLE.hoverRow() < rows.size() && this.host != null
                    && !rows.get(TABLE.hoverRow()).header()) {
                ClientTagPanelState.TagRow entry = rows.get(TABLE.hoverRow()).tag();
                int used = ClientTagPanelState.usageOf(entry.key());
                Component tip = Component.literal(entry.key() + "  ·  " + entry.source()
                        + "  ·  " + categoryLabel(entry.category()) + "  ·  " + groupName(entry.groupId()));
                this.host.textTooltip(used > 0
                        ? tip.copy().append(Component.literal("  ·  "))
                                .append(Component.translatable("gui.module_shop_tags.usage", used))
                        : tip);
            }
        }
        V2.foot(c, x, tableY + tableH, listW, Component.translatable("gui.module_shop_tags.providers",
                ClientTagPanelState.providers().size()).getString(), resultText());

        if (this.editorOpen) {
            drawEditor(c, f, x + w - EDITOR_W, y, EDITOR_W, h);
        }
    }

    private void drawEditor(Canvas c, AddonFrame f, float x, float y, float w, float h) {
        Draw.fill(c, x, y, w, h, 6.0F, ShopTheme.card());
        Draw.stroke(c, x, y, w, h, 6.0F, 1.0F, ShopTheme.border());
        V2.bold(c, Component.translatable(this.groupMode
                        ? "gui.module_shop_tags.editor.group_title" : "gui.module_shop_tags.editor.title").getString(),
                V2.FS_S, ShopTheme.text(), x + 12, y + 8, w - 96, Text.Align.LEFT);
        this.sourceRects.clear();

        this.toggleW = Math.max(56.0F, V2.buttonWidth(Component.translatable("gui.module_shop_tags.enabled").getString()) + 20.0F);
        this.toggleX = x + w - 12 - this.toggleW;
        this.toggleY = y + 6;
        if (!this.groupMode) {
            button(c, (this.editEnabled ? "✓ " : "✗ ") + Component.translatable("gui.module_shop_tags.enabled").getString(),
                    this.editEnabled ? V2.Btn.PRIMARY : V2.Btn.NORMAL, this.toggleX, this.toggleY, this.toggleW, V2.CTRL,
                    hover(f, this.toggleX, this.toggleY, this.toggleW) ? 1.0F : 0.0F);
        }

        float cy = y + 36;
        if (!this.groupMode) {
            V2.text(c, Component.translatable("gui.module_shop_tags.editor.source_label").getString(),
                    V2.FS_S, ShopTheme.text3(), x + 12, cy - 10, w - 24, Text.Align.LEFT);
            float gap = 4.0F;
            float chipW = (w - 24.0F - gap * 3.0F) / 4.0F;
            for (int i = 0; i < SOURCE_ORDER.length; i++) {
                TagSourceType type = SOURCE_ORDER[i];
                float sx = x + 12 + (i % 4) * (chipW + gap);
                float sy = cy + 2 + (i / 4) * (V2.CTRL + 4);
                button(c, sourceLabel(type), type == this.editSource ? V2.Btn.PRIMARY : V2.Btn.NORMAL,
                        sx, sy, chipW, V2.CTRL, hover(f, sx, sy, chipW) ? 1.0F : 0.0F);
                this.sourceRects.add(new float[]{sx, sy, chipW, i});
            }
            cy += 2 * (V2.CTRL + 4) + 14;
        }

        this.keyY = cy;
        String keyLabel = this.groupMode
                ? Component.translatable("gui.module_shop_tags.editor.group_id").getString()
                : Component.translatable("gui.module_shop_tags.editor.tag_id", this.editSource.id()).getString();
        V2.text(c, keyLabel, V2.FS_S, ShopTheme.text3(), x + 12, cy - 10, w - 24, Text.Align.LEFT);
        this.keyField.bounds(x + 12, cy + 2, w - 24, V2.CTRL).render(c, f.mouseX(), f.mouseY(), f.dtMs());
        cy += V2.CTRL + 18;
        this.nameY = cy;
        V2.text(c, Component.translatable("gui.module_shop_tags.editor.name").getString(), V2.FS_S, ShopTheme.text3(),
                x + 12, cy - 10, w - 24, Text.Align.LEFT);
        this.nameField.bounds(x + 12, cy + 2, w - 24, V2.CTRL).render(c, f.mouseX(), f.mouseY(), f.dtMs());
        cy += V2.CTRL + 18;
        this.groupY = cy;
        V2.text(c, Component.translatable("gui.module_shop_tags.editor.group").getString(), V2.FS_S, ShopTheme.text3(),
                x + 12, cy - 10, (w - 30) * 0.6F, Text.Align.LEFT);
        V2.text(c, Component.translatable("gui.module_shop_tags.editor.sort").getString(), V2.FS_S, ShopTheme.text3(),
                x + 12 + (w - 30) * 0.62F, cy - 10, (w - 30) * 0.38F, Text.Align.LEFT);
        if (this.groupMode) {
            this.sortY = cy;
            this.sortField.bounds(x + 12, cy + 2, (w - 30) * 0.38F, V2.CTRL).render(c, f.mouseX(), f.mouseY(), f.dtMs());
        } else {
            this.groupField.bounds(x + 12, cy + 2, (w - 30) * 0.58F, V2.CTRL).render(c, f.mouseX(), f.mouseY(), f.dtMs());
            this.sortY = cy;
            this.sortField.bounds(x + 12 + (w - 30) * 0.62F, cy + 2, (w - 30) * 0.38F, V2.CTRL).render(c, f.mouseX(), f.mouseY(), f.dtMs());
        }

        if (!this.groupMode) {
            cy += V2.CTRL + 18;
            this.validityY = cy;
            V2.text(c, Component.translatable("gui.module_shop_tags.editor.validity").getString(),
                    V2.FS_S, ShopTheme.text3(), x + 12, cy - 10, w - 24, Text.Align.LEFT);
            this.validityField.bounds(x + 12, cy + 2, 88.0F, V2.CTRL).render(c, f.mouseX(), f.mouseY(), f.dtMs());
            V2.text(c, expiryHint(), V2.FS_S, ShopTheme.text3(), x + 108, cy + 2 + V2.CTRL / 2 - 3,
                    w - 120, Text.Align.LEFT);
        } else {
            this.validityY = 0.0F;
        }

        float buttonY = y + h - V2.CTRL - 12;
        boolean stage = !this.groupMode && this.editSource == TagSourceType.STAGE;
        if (stage) {
            this.stageY = Math.max(this.groupY + V2.CTRL + 8, buttonY - 44);
            this.stageX = x + 12;
            this.stageW = w - 24;
            button(c, (this.stageAdd ? "✓ " : "") + Component.translatable("gui.module_shop_tags.editor.stage_add").getString(),
                    this.stageAdd ? V2.Btn.PRIMARY : V2.Btn.NORMAL, this.stageX, this.stageY, this.stageW, V2.CTRL,
                    hover(f, this.stageX, this.stageY, this.stageW) ? 1.0F : 0.0F);
            V2.text(c, stageOrderText(), V2.FS_S, ShopTheme.text3(), x + 12, this.stageY + V2.CTRL + 2, w - 24, Text.Align.LEFT);
        } else if (!this.groupMode && this.editSource == TagSourceType.CUSTOM) {
            this.stageY = this.validityY + V2.CTRL + 10;
            V2.text(c, Component.translatable("gui.module_shop_tags.editor.custom_grant_hint").getString(),
                    V2.FS_S, ShopTheme.text3(), x + 12, this.stageY, w - 24, Text.Align.LEFT);
        } else {
            this.stageY = 0.0F;
        }

        this.saveW = Math.max(64.0F, w * 0.42F);
        this.deleteW = Math.max(56.0F, w * 0.3F);
        this.saveX = x + 12;
        this.saveY = buttonY;
        this.deleteX = this.saveX + this.saveW + 8;
        this.deleteY = buttonY;
        this.closeX = this.deleteX + this.deleteW + 8;
        this.closeY = buttonY;
        button(c, Component.translatable("gui.module_shop_tags.editor.save").getString(), V2.Btn.PRIMARY,
                this.saveX, this.saveY, this.saveW, V2.CTRL, hover(f, this.saveX, this.saveY, this.saveW) ? 1.0F : 0.0F);
        button(c, Component.translatable("gui.module_shop_tags.editor.delete").getString(), V2.Btn.DANGER,
                this.deleteX, this.deleteY, this.deleteW, V2.CTRL, hover(f, this.deleteX, this.deleteY, this.deleteW) ? 1.0F : 0.0F);
        button(c, Component.translatable("gui.module_shop_tags.editor.close").getString(), V2.Btn.NORMAL,
                this.closeX, this.closeY, Math.max(40.0F, x + w - 12 - this.closeX), V2.CTRL,
                hover(f, this.closeX, this.closeY, Math.max(40.0F, x + w - 12 - this.closeX)) ? 1.0F : 0.0F);

        String status = resultText();
        float statusY = buttonY - 14;
        boolean room = statusY > (stage ? this.stageY + V2.CTRL + 10 : this.groupY + V2.CTRL + 6);
        if (!status.isBlank() && room) {
            int color = ClientTagResultState.pending() || !ClientTagResultState.error().isBlank() ? ShopTheme.red() : ShopTheme.green();
            V2.text(c, status, V2.FS_S, color, x + 12, statusY, w - 24, Text.Align.LEFT);
        }
    }

    /** 统一给按钮补一圈描边，浅色皮肤下也能看出可点击区域。 */
    private static void button(Canvas c, String label, V2.Btn kind,
                               float x, float y, float w, float h, float hover) {
        V2.button(c, label, kind, x, y, w, h, hover);
        Draw.stroke(c, x, y, w, h, V2.R, 1.0F,
                kind == V2.Btn.PRIMARY ? ShopTheme.borderDim() : ShopTheme.border());
    }

    /** 有效期输入框右侧的提示：空白=永久，数字=按今天推算的到期日（服务器保存后以服务器时间为准）。 */
    private String expiryHint() {
        String raw = this.validityField == null || this.validityField.value() == null
                ? "" : this.validityField.value().trim();
        if (raw.isEmpty()) {
            return Component.translatable("gui.module_shop_tags.editor.validity_permanent").getString();
        }
        try {
            int days = Integer.parseInt(raw);
            if (days <= 0) {
                return Component.translatable("gui.module_shop_tags.editor.validity_permanent").getString();
            }
            if (days > 3650) {
                return Component.translatable("gui.module_shop_tags.editor.validity_invalid").getString();
            }
            String date = days == this.editingValidityDays && this.editingExpiresAt > 0L
                    ? Instant.ofEpochMilli(this.editingExpiresAt).atZone(ZoneId.systemDefault()).toLocalDate().toString()
                    : LocalDate.now().plusDays(days).toString();
            return Component.translatable("gui.module_shop_tags.editor.validity_until", date).getString();
        } catch (NumberFormatException exception) {
            return Component.translatable("gui.module_shop_tags.editor.validity_invalid").getString();
        }
    }

    private static String sourceLabel(TagSourceType type) {
        return Component.translatable("gui.module_shop_tags.editor.source." + type.id()).getString();
    }

    private static String stageOrderText() {
        if (ClientTagPanelState.stageOrder().isEmpty()) {
            return Component.translatable("gui.module_shop_tags.editor.stage_empty").getString();
        }
        return Component.translatable("gui.module_shop_tags.editor.stage_hint",
                String.join(" → ", ClientTagPanelState.stageOrder())).getString();
    }

    private static String resultText() {
        if (ClientTagResultState.pending()) {
            if (ClientTagResultState.timedOut()) {
                return Component.translatable("gui.module_shop_tags.editor.no_response").getString();
            }
            return Component.translatable("gui.module_shop_tags.editor.saving").getString();
        }
        if (ClientTagResultState.revision() == 0) {
            return "";
        }
        if (ClientTagResultState.error().isBlank()) {
            return Component.translatable(ClientTagResultState.stageAdded()
                            ? "gui.module_shop_tags.editor.stage_added" : "gui.module_shop_tags.editor.saved",
                    ClientTagResultState.key()).getString();
        }
        return Component.translatable("gui.module_shop_tags.editor.error."
                + ClientTagResultState.error()).getString();
    }

    private static boolean hover(AddonFrame f, float x, float y, float w) {
        return f.mouseX() >= x && f.mouseX() < x + w && f.mouseY() >= y && f.mouseY() < y + V2.CTRL;
    }

    /** 当前视图的行序列：平铺为标签行，树形为「分组头 + 未折叠的成员」。 */
    private List<DisplayRow> displayRows() {
        String cacheKey = this.query + "|" + this.groupFilter + "|" + this.treeMode + "|"
                + this.collapsedGroups.hashCode() + "|" + ClientTagPanelState.revision();
        if (cacheKey.equals(this.displayKey)) {
            return this.displayRows;
        }
        List<ClientTagPanelState.TagRow> filtered = visibleRows();
        List<DisplayRow> out = new ArrayList<>();
        if (!this.treeMode) {
            for (ClientTagPanelState.TagRow row : filtered) {
                out.add(new DisplayRow(row.groupId(), row));
            }
        } else {
            List<String> order = new ArrayList<>();
            for (ClientTagPanelState.GroupRow group : ClientTagPanelState.groups()) {
                order.add(group.id());
            }
            for (ClientTagPanelState.TagRow row : filtered) {
                if (!order.contains(row.groupId())) {
                    order.add(row.groupId());
                }
            }
            for (String groupId : order) {
                List<ClientTagPanelState.TagRow> members = new ArrayList<>();
                for (ClientTagPanelState.TagRow row : filtered) {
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
        }
        this.displayRows = List.copyOf(out);
        this.displayKey = cacheKey;
        return this.displayRows;
    }

    /** 某个分组在当前筛选结果里的标签数（分组头右侧显示）。 */
    private int countInGroup(String groupId) {
        int count = 0;
        for (ClientTagPanelState.TagRow row : visibleRows()) {
            if (groupId.equals(row.groupId())) {
                count++;
            }
        }
        return count;
    }

    private List<ClientTagPanelState.TagRow> visibleRows() {
        String key = this.query == null ? "" : this.query.trim().toLowerCase(Locale.ROOT);
        List<ClientTagPanelState.TagRow> out = new ArrayList<>();
        for (ClientTagPanelState.TagRow row : ClientTagPanelState.tags()) {
            if (!this.groupFilter.isBlank() && !this.groupFilter.equals(row.groupId())) {
                continue;
            }
            if (!key.isEmpty() && !row.key().toLowerCase(Locale.ROOT).contains(key)
                    && !row.displayName().toLowerCase(Locale.ROOT).contains(key)) {
                continue;
            }
            out.add(row);
        }
        return List.copyOf(out);
    }

    /** 分组筛选按钮文案：全部 / 具体分组名。 */
    private String groupFilterLabel() {
        if (this.groupFilter.isBlank()) {
            return Component.translatable("gui.module_shop_tags.editor.filter_all").getString();
        }
        return Component.translatable("gui.module_shop_tags.editor.filter_group", groupName(this.groupFilter)).getString();
    }

    /** 在「全部 → 各分组」之间循环筛选（分组列表来自服务端快照）。 */
    private void cycleGroupFilter() {
        List<String> ids = new ArrayList<>();
        ids.add("");
        for (ClientTagPanelState.GroupRow group : ClientTagPanelState.groups()) {
            ids.add(group.id());
        }
        int index = ids.indexOf(this.groupFilter);
        this.groupFilter = ids.get((index + 1) % ids.size());
    }

    /** 来源类别标签（原版/阶段/NBT/第三方/自定义），只用于展示。 */
    private static String categoryLabel(String category) {
        String key = (category == null || category.isBlank()) ? "custom" : category;
        return Component.translatable("gui.module_shop_tags.category." + key).getString();
    }

    private static String groupName(String groupId) {
        for (ClientTagPanelState.GroupRow group : ClientTagPanelState.groups()) {
            if (group.id().equals(groupId)) {
                return group.displayName();
            }
        }
        return groupId;
    }

    private void openEditor(ClientTagPanelState.TagRow row) {
        openEditor(row, false);
    }

    /** keepResult=true 用于保存成功后的自动选中：保留“已保存”提示，不清掉刚到的结果。 */
    private void openEditor(ClientTagPanelState.TagRow row, boolean keepResult) {
        setEditorVisible(true);
        this.groupMode = false;
        this.groupField.visible(true);
        this.groupField.editBox().setVisible(true);
        this.validityField.visible(true);
        this.validityField.editBox().setVisible(true);
        this.editSource = row == null ? TagSourceType.STAGE : TagSourceType.byId(row.source());
        this.stageAdd = true;
        this.editingKey = row == null ? "" : row.key();
        this.keyField.setValue(row == null ? "" : row.rawId());
        this.nameField.setValue(row == null ? "" : row.displayName());
        this.groupField.setValue(row == null ? "" : row.groupId());
        this.sortField.setValue(row == null ? "0" : String.valueOf(row.sortOrder()));
        this.validityField.setValue(row == null || row.validityDays() <= 0 ? "" : String.valueOf(row.validityDays()));
        this.editingValidityDays = row == null ? 0 : row.validityDays();
        this.editingExpiresAt = row == null ? 0L : row.expiresAt();
        this.editEnabled = row == null || row.enabled();
        if (!keepResult) {
            ClientTagResultState.clear();
            this.syncedResultRevision = ClientTagResultState.revision();
        }
    }

    /** 打开分组编辑：id/显示名/排序复用左侧字段，隐藏标签专用的分组列。 */
    private void openGroupEditor(ClientTagPanelState.GroupRow row) {
        setEditorVisible(true);
        this.groupMode = true;
        this.groupField.visible(false);
        this.groupField.editBox().setVisible(false);
        this.validityField.visible(false);
        this.validityField.editBox().setVisible(false);
        this.editSource = TagSourceType.CUSTOM;
        this.stageAdd = false;
        this.editingKey = row == null ? "" : row.id();
        this.keyField.setValue(row == null ? "" : row.id());
        this.nameField.setValue(row == null ? "" : row.displayName());
        this.groupField.setValue("");
        this.sortField.setValue(row == null ? "0" : String.valueOf(row.sortOrder()));
        this.validityField.setValue("");
        this.editingValidityDays = 0;
        this.editingExpiresAt = 0L;
        this.editEnabled = true;
        ClientTagResultState.clear();
        this.syncedResultRevision = ClientTagResultState.revision();
    }

    private void submit() {
        if (this.groupMode) {
            String id = this.keyField.value() == null ? "" : this.keyField.value().trim();
            if (id.isBlank()) {
                ClientTagResultState.fail("invalid_group");
                return;
            }
            TagPanelClient.saveGroup(id, this.nameField.value(), parseInt(this.sortField.value()));
            return;
        }
        String typed = this.keyField.value() == null ? "" : this.keyField.value().trim();
        String source = this.editSource.id();
        String rawId = typed;
        int split = typed.indexOf(':');
        if (split > 0) {
            source = typed.substring(0, split).trim().toLowerCase(Locale.ROOT);
            rawId = typed.substring(split + 1).trim();
        }
        if (rawId.isBlank() || rawId.chars().anyMatch(Character::isWhitespace)) {
            ClientTagResultState.fail("invalid_key");
            return;
        }
        TagSourceType type = TagSourceType.byId(source);
        int sort = parseInt(this.sortField.value());
        int validity = 0;
        String validityRaw = this.validityField.value() == null ? "" : this.validityField.value().trim();
        if (!validityRaw.isEmpty()) {
            try {
                validity = Integer.parseInt(validityRaw);
            } catch (NumberFormatException exception) {
                ClientTagResultState.fail("invalid_validity");
                return;
            }
            if (validity < 0 || validity > 3650) {
                ClientTagResultState.fail("invalid_validity");
                return;
            }
        }
        TagPanelClient.saveTag(type.id(), rawId, this.nameField.value(), this.groupField.value(), sort,
                this.editEnabled, type == TagSourceType.STAGE && this.stageAdd, validity);
    }

    /** 服务端结果回来后：清掉筛选、选中刚保存的标签；删除成功则关闭编辑器。 */
    private void syncResult() {
        long revision = ClientTagResultState.revision();
        if (revision == this.syncedResultRevision) {
            applyPendingSelection();
            return;
        }
        this.syncedResultRevision = revision;
        if (ClientTagResultState.pending()) {
            return;
        }
        String target = ClientTagResultState.target();
        String key = ClientTagResultState.key();
        if (ClientTagResultState.ok() && "tag".equals(target) && !key.isBlank()) {
            boolean exists = ClientTagPanelState.tags().stream().anyMatch(row -> row.key().equals(key));
            if (exists) {
                this.query = "";
                this.groupFilter = "";
                this.displayKey = "";
                this.pendingSelectKey = key;
            } else if (key.equals(this.editingKey)) {
                setEditorVisible(false);
                this.editingKey = "";
            }
        }
        applyPendingSelection();
    }

    private void applyPendingSelection() {
        if (this.pendingSelectKey.isBlank()) {
            return;
        }
        for (ClientTagPanelState.TagRow row : ClientTagPanelState.tags()) {
            if (row.key().equals(this.pendingSelectKey)) {
                this.pendingSelectKey = "";
                openEditor(row, true);
                return;
            }
        }
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value == null ? "" : value.trim());
        } catch (NumberFormatException error) {
            return 0;
        }
    }

    @Override
    public boolean mouseClicked(AddonFrame f, double mouseX, double mouseY, int button) {
        if (button != 0) {
            return false;
        }
        if (this.searchField.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (this.editorOpen) {
            if (!this.groupMode && hover(f, this.toggleX, this.toggleY, this.toggleW)) {
                this.editEnabled = !this.editEnabled;
                return true;
            }
            if (hover(f, this.saveX, this.saveY, this.saveW)) {
                submit();
                return true;
            }
            if (hover(f, this.deleteX, this.deleteY, this.deleteW)) {
                if (!this.editingKey.isBlank()) {
                    if (this.groupMode) {
                        TagPanelClient.deleteGroup(this.editingKey);
                    } else {
                        TagPanelClient.deleteTag(this.editingKey);
                    }
                }
                return true;
            }
            if (hover(f, this.closeX, this.closeY, Math.max(40.0F, f.x() + f.w() - 12 - this.closeX))) {
                setEditorVisible(false);
                return true;
            }
            if (!this.groupMode) {
                for (float[] rect : this.sourceRects) {
                    if (hover(f, rect[0], rect[1], rect[2])) {
                        this.editSource = SOURCE_ORDER[(int) rect[3]];
                        this.stageAdd = true;
                        return true;
                    }
                }
                if (this.editSource == TagSourceType.STAGE && this.stageY > 0.0F
                        && hover(f, this.stageX, this.stageY, this.stageW)) {
                    this.stageAdd = !this.stageAdd;
                    return true;
                }
            }
            boolean fieldHit = this.keyField.mouseClicked(mouseX, mouseY, button)
                    || this.nameField.mouseClicked(mouseX, mouseY, button)
                    || this.sortField.mouseClicked(mouseX, mouseY, button)
                    || this.validityField.mouseClicked(mouseX, mouseY, button);
            if (!this.groupMode) {
                fieldHit = fieldHit || this.groupField.mouseClicked(mouseX, mouseY, button);
            }
            if (fieldHit) {
                return true;
            }
        }
        if (hover(f, this.btnNewX, this.btnNewY, this.btnNewW)) {
            openEditor(null);
            return true;
        }
        if (hover(f, this.btnGroupX, this.btnGroupY, this.btnGroupW)) {
            cycleGroupFilter();
            return true;
        }
        if (hover(f, this.btnManageX, this.btnManageY, this.btnManageW)) {
            openGroupEditor(null);
            return true;
        }
        if (hover(f, this.btnTreeX, this.btnTreeY, this.btnTreeW)) {
            this.treeMode = !this.treeMode;
            this.displayKey = "";
            return true;
        }
        if (hover(f, this.btnRefreshX, this.btnRefreshY, this.btnRefreshW)) {
            TagPanelClient.requestSnapshot();
            return true;
        }
        if (hover(f, this.btnReloadX, this.btnReloadY, this.btnReloadW)) {
            TagPanelClient.requestReload();
            return true;
        }
        if (TABLE.pressBar(mouseX, mouseY)) {
            return true;
        }
        ListTable.Hit hit = TABLE.click(mouseX, mouseY);
        List<DisplayRow> rows = displayRows();
        if (hit != null && hit.row() >= 0 && hit.row() < rows.size()) {
            DisplayRow clicked = rows.get(hit.row());
            if (clicked.header()) {
                if (!this.collapsedGroups.remove(clicked.groupId())) {
                    this.collapsedGroups.add(clicked.groupId());
                }
                this.displayKey = "";
            } else {
                openEditor(clicked.tag());
            }
            return true;
        }
        return false;
    }

    @Override
    public void clickedOutside() {
        if (this.editorOpen) {
            this.keyField.blur();
            this.nameField.blur();
            this.groupField.blur();
            this.sortField.blur();
            this.validityField.blur();
        }
    }

    @Override
    public boolean mouseDragged(AddonFrame f, double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (this.editorOpen && (this.keyField.mouseDragged(mouseX, mouseY, button, dragX, dragY)
                || this.nameField.mouseDragged(mouseX, mouseY, button, dragX, dragY)
                || this.groupField.mouseDragged(mouseX, mouseY, button, dragX, dragY)
                || this.sortField.mouseDragged(mouseX, mouseY, button, dragX, dragY)
                || this.validityField.mouseDragged(mouseX, mouseY, button, dragX, dragY))) {
            return true;
        }
        return TABLE.dragBar(mouseX);
    }

    @Override
    public boolean mouseReleased(AddonFrame f, double mouseX, double mouseY, int button) {
        this.keyField.mouseReleased(mouseX, mouseY, button);
        this.nameField.mouseReleased(mouseX, mouseY, button);
        this.groupField.mouseReleased(mouseX, mouseY, button);
        this.sortField.mouseReleased(mouseX, mouseY, button);
        this.validityField.mouseReleased(mouseX, mouseY, button);
        TABLE.releaseBar();
        return false;
    }

    @Override
    public boolean mouseScrolled(AddonFrame f, double mouseX, double mouseY, double scrollY) {
        return TABLE.wheel(mouseX, mouseY, scrollY, false);
    }
}
