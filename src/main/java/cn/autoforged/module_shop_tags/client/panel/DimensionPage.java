package cn.autoforged.module_shop_tags.client.panel;

import cn.autoforged.module_shop_tags.client.ClientDimensionState;
import cn.autoforged.module_shop_tags.client.ClientTagPanelState;
import cn.autoforged.module_shop_tags.client.DimensionClient;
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
import java.util.Set;
import net.minecraft.network.chat.Component;

/**
 * 标签阶段页（阶段图 / 玩家标签查询）。
 *
 * <p>阶段图由 {@link StageMindMapEditor} 编辑，点“保存”才提交；服务端校验失败会回
 * {@code dimension_result}，页面只显示错误码。查询玩家走权威 {@code forceFresh}，
 * 展示的是服务端计算结果。</p>
 */
public final class DimensionPage implements AddonPage {

    private static final int TEXT = ShopTheme.text();
    private static final int TEXT_2 = ShopTheme.text2();
    private static final int TEXT_3 = ShopTheme.text3();
    private static final int OK = ShopTheme.green();
    private static final int DANGER = ShopTheme.red();

    private static final ListTable TABLE = new ListTable();
    private static final String[] HEADS = {"来源", "标签 ID", "显示名", "分组", "有效期", "状态", "操作"};
    private static final Text.Align[] ALIGNS = {
            Text.Align.LEFT, Text.Align.LEFT, Text.Align.LEFT, Text.Align.LEFT,
            Text.Align.LEFT, Text.Align.RIGHT, Text.Align.RIGHT
    };

    private AddonPageHost host;
    private StageMindMapEditor stageEditor;
    private int tab;

    private SkiaTextField queryField;
    private final Set<String> collapsedGroups = new HashSet<>();
    private String confirmKey = "";
    private long confirmUntil;
    private long syncedPlayerRevision = -1;

    // 每次 render 计算出的命中区域
    private final float[][] tabRects = new float[2][];
    private float[] saveRect = new float[4];
    private float[] queryRect = new float[4];

    /** 玩家查询表的一行：{@code tag == null} 表示可折叠的分组头。 */
    private record DisplayRow(String groupId, ClientTagPanelState.TagRow tag, int count) {
        boolean header() {
            return this.tag == null;
        }
    }

    @Override
    public void init(AddonPageHost host) {
        this.host = host;
        this.stageEditor = new StageMindMapEditor();
        this.stageEditor.init(host);
        this.queryField = new SkiaTextField(host.screen(), host.font(), 32)
                .placeholder("玩家名或 UUID")
                .clearable(true)
                .fontSize(V2.FS_S);
        host.registerInput(this.queryField.editBox());
        this.queryField.visible(false);
        this.queryField.editBox().setVisible(false);
        DimensionClient.requestConfig();
    }

    @Override
    public void render(Canvas c, AddonFrame f) {
        float x = f.x();
        float y = f.y();
        float w = f.w();
        float h = Math.max(60.0F, f.barTop() - y);

        V2.bold(c, Component.translatable("gui.module_shop_tags.dimension.title").getString(), V2.FS_T, TEXT,
                x, y + V2.CTRL / 2, w * 0.6F, Text.Align.LEFT);

        String[] tabs = {
                Component.translatable("gui.module_shop_tags.dimension.tab_stage").getString(),
                Component.translatable("gui.module_shop_tags.dimension.tab_query").getString()
        };
        float tabX = x;
        for (int i = 0; i < tabs.length; i++) {
            float tw = Math.max(64.0F, V2.buttonWidth(tabs[i]) + 16.0F);
            float tabY = y + V2.CTRL + 2.0F;
            this.tabRects[i] = new float[]{tabX, tabY, tw, V2.CTRL};
            V2.button(c, tabs[i], i == this.tab ? V2.Btn.PRIMARY : V2.Btn.NORMAL, tabX, tabY, tw, V2.CTRL,
                    hover(f, tabX, tabY, tw) ? 1.0F : 0.0F);
            tabX += tw + 6;
        }
        if (this.tab == 0) {
            String save = Component.translatable("gui.module_shop_tags.dimension.save").getString();
            float sw = Math.max(56.0F, V2.buttonWidth(save) + 16.0F);
            this.saveRect = new float[]{x + w - sw, y + 2, sw, V2.CTRL};
            V2.button(c, save, V2.Btn.PRIMARY, this.saveRect[0], this.saveRect[1], sw, V2.CTRL,
                    hover(f, this.saveRect[0], this.saveRect[1], sw) ? 1.0F : 0.0F);
        }

        float contentY = y + V2.CTRL * 2.0F + 8.0F;
        float contentH = h - V2.CTRL * 2.0F - 8.0F - V2.FOOT;
        String error = ClientDimensionState.error();
        if (this.tab != 0 && !error.isEmpty()) {
            V2.text(c, Component.translatable("gui.module_shop_tags.dimension.error." + error).getString(),
                    V2.FS_S, DANGER, x, contentY, w, Text.Align.LEFT);
            contentY += V2.ROW;
            contentH -= V2.ROW;
        }
        if (this.tab == 0) {
            float stageH = contentH + V2.FOOT;
            this.stageEditor.render(c, new AddonFrame(f.host(), x, contentY, w, stageH,
                    f.mouseX(), f.mouseY(), f.dtMs()));
        } else {
            renderQuery(c, f, x, contentY, w, contentH);
        }
    }

    private void showField(SkiaTextField field) {
        if (field == null) {
            return;
        }
        field.visible(true);
        field.editBox().setVisible(true);
    }

    private void hideField(SkiaTextField field) {
        if (field == null) {
            return;
        }
        field.visible(false);
        field.editBox().setVisible(false);
    }

    /** 只隐藏查询页的输入框；不能每帧调用，否则会把刚聚焦的 EditBox 立刻 blur 掉。 */
    private void hideFields() {
        hideField(this.queryField);
        resetConfirm();
    }

    /** 页面被切走时由外层调用。 */
    public void hideInputs() {
        hideFields();
        if (this.stageEditor != null) {
            this.stageEditor.hideInputs();
        }
    }

    private void switchTab(int next) {
        if (next == this.tab) {
            return;
        }
        if (this.tab == 0) {
            this.stageEditor.hideInputs();
        } else {
            hideFields();
        }
        this.tab = next;
        if (next == 0) {
            DimensionClient.requestConfig();
        }
    }

    private void renderQuery(Canvas c, AddonFrame f, float x, float y, float w, float h) {
        showField(this.queryField);
        this.queryField.bounds(x, y, w - 96, V2.CTRL).render(c, f.mouseX(), f.mouseY(), f.dtMs());
        this.queryRect = new float[]{x + w - 92, y, 92, V2.CTRL};
        V2.button(c, Component.translatable("gui.module_shop_tags.dimension.query").getString(), V2.Btn.PRIMARY,
                this.queryRect[0], this.queryRect[1], this.queryRect[2], V2.CTRL,
                hover(f, this.queryRect[0], this.queryRect[1], this.queryRect[2]) ? 1.0F : 0.0F);

        long now = ClientTagPanelState.serverNow() > 0L
                ? ClientTagPanelState.serverNow() : System.currentTimeMillis();
        if (!this.confirmKey.isEmpty() && now > this.confirmUntil) {
            resetConfirm();
        }
        long revision = ClientDimensionState.revision();
        if (revision != this.syncedPlayerRevision) {
            this.syncedPlayerRevision = revision;
            resetConfirm();
        }

        float tableY = y + V2.CTRL + 8;
        float tableH = Math.max(V2.ROW * 3, h - (tableY - y) - V2.FOOT);
        String name = ClientDimensionState.playerName();
        List<ClientTagPanelState.TagRow> tags = ClientTagPanelState.tags();
        if (name.isEmpty()) {
            V2.empty(c, Component.translatable("gui.module_shop_tags.dimension.empty_tags").getString(),
                    x, tableY, w, tableH);
            return;
        }
        if (tags.isEmpty()) {
            V2.empty(c, Component.translatable("gui.module_shop_tags.dimension.no_tags").getString(),
                    x, tableY, w, tableH);
            return;
        }
        float[][] cols = V2.columns(x, w, 10, 8, 110, 0, 120, 100, 90, 64, 52);
        TABLE.layout(x, tableY, w, tableH, cols, HEADS, ALIGNS, null);
        V2.tableHead(c, x, tableY, w, cols, HEADS, ALIGNS, -1, false);
        List<DisplayRow> rows = queryRows();
        Set<String> owned = new HashSet<>(ClientDimensionState.playerTags());
        TABLE.render(c, this.host == null ? null : this.host.items(), f.mouseX(), f.mouseY(), f.dtMs(), rows.size(),
                (cv, row, ry, hover) -> {
                    DisplayRow display = rows.get(row);
                    float rowCy = ry + V2.ROW / 2;
                    if (display.header()) {
                        Draw.fill(cv, cols[0][0] - 6, ry + 2, w - 4, V2.ROW - 4, 3.0F, ShopTheme.rowHover());
                        boolean closed = this.collapsedGroups.contains(display.groupId());
                        V2.text(cv, (closed ? "▸ " : "▾ ") + groupName(display.groupId()), V2.FS_S, ShopTheme.text2(),
                                cols[0][0], rowCy, Math.max(120.0F, w - 120.0F), Text.Align.LEFT);
                        V2.text(cv, String.valueOf(display.count()), V2.FS_S, ShopTheme.text3(),
                                cols[6][0], rowCy, cols[6][1], Text.Align.RIGHT);
                        return;
                    }
                    ClientTagPanelState.TagRow entry = display.tag();
                    boolean expired = entry.expiresAt() > 0L && now >= entry.expiresAt();
                    boolean has = owned.contains(entry.key()) && !expired;
                    Draw.fill(cv, cols[0][0] - 6, ry + 4, 2.0F, V2.ROW - 8, 1.0F,
                            has ? ShopTheme.green() : ShopTheme.text3());
                    V2.text(cv, entry.namespace() + " · " + categoryLabel(entry.category()), V2.FS_S, ShopTheme.text2(),
                            cols[0][0], rowCy, cols[0][1], Text.Align.LEFT);
                    V2.text(cv, entry.rawId(), V2.FS, entry.enabled() ? ShopTheme.text() : ShopTheme.text3(),
                            cols[1][0], rowCy, cols[1][1], Text.Align.LEFT);
                    V2.text(cv, entry.displayName(), V2.FS_S, ShopTheme.text2(),
                            cols[2][0], rowCy, cols[2][1], Text.Align.LEFT);
                    V2.text(cv, groupName(entry.groupId()), V2.FS_S, ShopTheme.text3(),
                            cols[3][0], rowCy, cols[3][1], Text.Align.LEFT);
                    V2.text(cv, validityText(entry, now), V2.FS_S,
                            expired ? DANGER : entry.expiresAt() <= 0L ? ShopTheme.text3() : TEXT_2,
                            cols[4][0], rowCy, cols[4][1], Text.Align.LEFT);
                    V2.text(cv, Component.translatable(has
                                    ? "gui.module_shop_tags.dimension.owned" : "gui.module_shop_tags.dimension.not_owned").getString(),
                            V2.FS_S, has ? OK : DANGER, cols[5][0], rowCy, cols[5][1], Text.Align.RIGHT);
                    if (expired) {
                        V2.text(cv, "—", V2.FS_S, ShopTheme.text3(), cols[6][0], rowCy, cols[6][1], Text.Align.RIGHT);
                        return;
                    }
                    if (!supportsManual(entry.source())) {
                        V2.text(cv, "—", V2.FS_S, ShopTheme.text3(), cols[6][0], rowCy, cols[6][1], Text.Align.RIGHT);
                        return;
                    }
                    String key = entry.key();
                    float right = cols[6][0] + cols[6][1];
                    if (has) {
                        boolean armed = key.equals(this.confirmKey) && now <= this.confirmUntil;
                        TABLE.button(cv, row, "remove:" + key,
                                armed ? Component.translatable("gui.module_shop_tags.dimension.confirm").getString() : "×",
                                armed ? V2.Btn.DANGER : V2.Btn.NORMAL, right, ry, hover);
                    } else {
                        TABLE.button(cv, row, "add:" + key, "+", V2.Btn.NORMAL, right, ry, hover);
                    }
                });
        int ownedRows = 0;
        for (DisplayRow row : rows) {
            if (!row.header() && owned.contains(row.tag().key())) {
                ownedRows++;
            }
        }
        String right = this.confirmKey.isEmpty()
                ? TABLE.firstVisible() + "–" + TABLE.lastVisible()
                : Component.translatable("gui.module_shop_tags.dimension.confirm_hint").getString();
        V2.foot(c, x, tableY + tableH, w,
                Component.translatable("gui.module_shop_tags.dimension.player_summary", name, ownedRows, tags.size()).getString(),
                right);
    }

    private static String validityText(ClientTagPanelState.TagRow row, long now) {
        if (row.expiresAt() <= 0L) {
            return Component.translatable("gui.module_shop_tags.dimension.permanent").getString();
        }
        long remaining = row.expiresAt() - now;
        if (remaining <= 0L) {
            return Component.translatable("gui.module_shop_tags.dimension.expired").getString();
        }
        long days = (remaining + 86_399_999L) / 86_400_000L;
        return Component.translatable("gui.module_shop_tags.dimension.remaining_days", days).getString();
    }

    private List<DisplayRow> queryRows() {
        List<String> order = new ArrayList<>();
        for (ClientTagPanelState.GroupRow group : ClientTagPanelState.groups()) {
            order.add(group.id());
        }
        for (ClientTagPanelState.TagRow row : ClientTagPanelState.tags()) {
            if (!order.contains(row.groupId())) {
                order.add(row.groupId());
            }
        }
        List<DisplayRow> out = new ArrayList<>();
        for (String groupId : order) {
            List<ClientTagPanelState.TagRow> members = new ArrayList<>();
            for (ClientTagPanelState.TagRow row : ClientTagPanelState.tags()) {
                if (groupId.equals(row.groupId())) {
                    members.add(row);
                }
            }
            if (members.isEmpty()) {
                continue;
            }
            out.add(new DisplayRow(groupId, null, members.size()));
            if (!this.collapsedGroups.contains(groupId)) {
                for (ClientTagPanelState.TagRow row : members) {
                    out.add(new DisplayRow(groupId, row, 0));
                }
            }
        }
        return out;
    }

    private void toggleGroup(String groupId) {
        if (!this.collapsedGroups.remove(groupId)) {
            this.collapsedGroups.add(groupId);
        }
        resetConfirm();
    }

    private void resetConfirm() {
        this.confirmKey = "";
        this.confirmUntil = 0L;
    }

    private static boolean supportsManual(String source) {
        return "stage".equals(source) || "custom".equals(source) || "entity_tag".equals(source)
                || "profession".equals(source);
    }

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

    private static boolean hover(AddonFrame f, float x, float y, float w) {
        return f.mouseX() >= x && f.mouseX() < x + w && f.mouseY() >= y && f.mouseY() < y + V2.CTRL;
    }

    @Override
    public boolean mouseClicked(AddonFrame f, double mouseX, double mouseY, int button) {
        if (button != 0 && button != 1) {
            return false;
        }
        if (button == 0) {
            for (int i = 0; i < 2; i++) {
                if (this.tabRects[i] != null && hits(mouseX, mouseY, this.tabRects[i])) {
                    switchTab(i);
                    return true;
                }
            }
        }
        if (this.tab == 0) {
            if (button == 0 && this.saveRect != null && hits(mouseX, mouseY, this.saveRect)) {
                this.stageEditor.save();
                return true;
            }
            return this.stageEditor.mouseClicked(contentFrame(f), mouseX, mouseY, button);
        }
        if (button != 0) {
            return false;
        }
        if (this.queryField.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (this.queryRect != null && hits(mouseX, mouseY, this.queryRect)) {
            resetConfirm();
            DimensionClient.queryPlayer(this.queryField.value());
            return true;
        }
        if (TABLE.pressBar(mouseX, mouseY)) {
            return true;
        }
        ListTable.Hit hit = TABLE.click(mouseX, mouseY);
        if (hit == null) {
            return false;
        }
        if (hit.button() != null) {
            String id = hit.button();
            String name = this.queryField.value();
            if (id.startsWith("add:")) {
                resetConfirm();
                DimensionClient.grantTag(name, id.substring(4));
                return true;
            }
            if (id.startsWith("remove:")) {
                String key = id.substring(7);
                long now = System.currentTimeMillis();
                if (key.equals(this.confirmKey) && now <= this.confirmUntil) {
                    resetConfirm();
                    DimensionClient.revokeTag(name, key);
                } else {
                    this.confirmKey = key;
                    this.confirmUntil = now + 5000L;
                }
                return true;
            }
        }
        List<DisplayRow> rows = queryRows();
        if (hit.row() >= 0 && hit.row() < rows.size() && rows.get(hit.row()).header()) {
            toggleGroup(rows.get(hit.row()).groupId());
        }
        return true;
    }

    private AddonFrame contentFrame(AddonFrame f) {
        float h = Math.max(60.0F, f.barTop() - f.y());
        float contentY = f.y() + V2.CTRL * 2.0F + 8.0F;
        float contentH = h - V2.CTRL * 2.0F - 8.0F - V2.FOOT;
        return new AddonFrame(f.host(), f.x(), contentY, f.w(), contentH + V2.FOOT,
                f.mouseX(), f.mouseY(), f.dtMs());
    }

    @Override
    public boolean mouseDragged(AddonFrame f, double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (this.tab == 0) {
            return this.stageEditor.mouseDragged(contentFrame(f), mouseX, mouseY, button, dragX, dragY);
        }
        return TABLE.dragBar(mouseY);
    }

    @Override
    public boolean mouseReleased(AddonFrame f, double mouseX, double mouseY, int button) {
        if (this.tab == 0) {
            return this.stageEditor.mouseReleased(contentFrame(f), mouseX, mouseY, button);
        }
        TABLE.releaseBar();
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        return this.tab == 0 && this.stageEditor.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isInputFocused() {
        if (this.tab == 0) {
            return this.stageEditor.isInputFocused();
        }
        return this.queryField != null && this.queryField.isFocused();
    }

    @Override
    public void clickedOutside() {
        if (this.tab == 0) {
            this.stageEditor.clickedOutside();
        } else {
            hideFields();
        }
    }

    @Override
    public void cancelInput() {
        if (this.tab == 0) {
            this.stageEditor.cancelInput();
        } else {
            hideFields();
        }
    }

    @Override
    public boolean mouseScrolled(AddonFrame f, double mouseX, double mouseY, double scrollY) {
        if (this.tab == 0) {
            return this.stageEditor.mouseScrolled(contentFrame(f), mouseX, mouseY, scrollY);
        }
        return TABLE.wheel(mouseX, mouseY, scrollY, false);
    }

    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }

    private static boolean hits(double mx, double my, float[] rect) {
        return mx >= rect[0] && mx < rect[0] + rect[2] && my >= rect[1] && my < rect[1] + rect[3];
    }
}
