package cn.autoforged.module_shop_tags.client.batch;

import cn.autoforged.module_shop_tags.client.BatchClient;
import cn.autoforged.module_shop_tags.client.BindingClient;
import cn.autoforged.module_shop_tags.client.ClientBatchState;
import cn.autoforged.module_shop_tags.client.ClientBindingState;
import cn.autoforged.module_shop_tags.client.ClientTagPanelState;
import cn.autoforged.module_shop_tags.client.TagPanelClient;
import cn.autoforged.module_shop_tags.core.access.DisplayStrategy;
import cn.autoforged.module_shop_tags.core.batch.BatchItemView;
import cn.autoforged.module_shop_tags.core.batch.BatchOp;
import cn.autoforged.module_shop_tags.core.batch.BatchProcessor;
import cn.autoforged.module_shop_tags.core.batch.ItemFailure;
import cn.autoforged.module_shop_tags.core.batch.ItemFilter;
import cn.autoforged.module_shop_tags.core.batch.SelectionModel;
import cn.autoforged.module_shop_tags.core.batch.ShopScopeRef;
import cn.autoforged.module_shop_tags.core.expr.ConditionLimits;
import cn.autoforged.module_shop_tags.core.expr.ConditionNode;
import cn.autoforged.module_shop_tags.core.expr.ConditionValidator;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import cn.autoforged.module_shop_tags.storage.codec.ConditionCodec;
import cn.autoforged.module_shop.api.client.AddonFrame;
import cn.autoforged.module_shop.api.client.AddonPage;
import cn.autoforged.module_shop.api.client.AddonPageHost;
import cn.autoforged.module_shop.client.ui.render.Draw;
import cn.autoforged.module_shop.client.ui.render.Text;
import cn.autoforged.module_shop.client.ui.v2.V2;
import cn.autoforged.module_shop.client.ui.widget.SkiaTextField;
import io.github.humbleui.skija.Canvas;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.network.chat.Component;

/**
 * 批量打标签页（UI v2 版）：分页列表 + 跨页选区 + 操作面板 + 预览 + 二次确认 + 结果。
 *
 * <p>选区与筛选都走 {@code core.batch} 的模型（{@link SelectionModel} / {@link ItemFilter}），
 * 本类只负责绘制与命中测试；标签可用性预览与服务端同源（{@link BatchProcessor#preview}）。</p>
 */
public final class BatchPage implements AddonPage {

    private static final int ROWS_PER_PAGE = 10;
    private static final int TAG_ROW = 16;
    private static final String[] HEADS = {"", "商品", "物品", "分类", "标签"};
    private static final Text.Align[] ALIGNS = {
            Text.Align.LEFT, Text.Align.LEFT, Text.Align.LEFT, Text.Align.LEFT, Text.Align.LEFT
    };

    private static final int TEXT = 0xFFE6E6E6;
    private static final int TEXT_2 = 0xFF9AA0A6;
    private static final int TEXT_3 = 0xFF6B7280;
    private static final int OK = 0xFF3DD68C;
    private static final int WARN = 0xFFF0A02A;
    private static final int DANGER = 0xFFE5484D;

    private static final EnumMap<ShopScopeRef, SelectionModel> SELECTIONS = new EnumMap<>(ShopScopeRef.class);
    private static final LinkedHashSet<TagKey> CHOSEN = new LinkedHashSet<>();
    private static ShopScopeRef scope = ShopScopeRef.DAILY_SHOP;
    private static BatchOp op = BatchOp.ADD;
    private static boolean onlySelected;

    private AddonPageHost host;
    private SkiaTextField search;
    private String query = "";
    private int page;
    private int tagScroll;
    private boolean armed;
    private List<BatchItemView> cachedRows = List.of();
    private int cachedRevision = -1;
    private ShopScopeRef cachedScope;
    private SkiaTextField condField;
    private SkiaTextField lockField;
    private int panelTab;
    private DisplayStrategy bindStrategy = DisplayStrategy.DEFAULT;
    private long syncedBindingRevision = -1;

    // 本帧命中区
    private final List<float[]> scopeBtns = new ArrayList<>();
    private final List<float[]> rowRects = new ArrayList<>();
    private final List<float[]> tagRects = new ArrayList<>();
    private final List<float[]> opBtns = new ArrayList<>();
    private float[] btnSelectAll = new float[4];
    private float[] btnClear = new float[4];
    private float[] btnOnlySelected = new float[4];
    private float[] btnRefresh = new float[4];
    private float[] btnPrev = new float[4];
    private float[] btnNext = new float[4];
    private float[] btnApply = new float[4];
    private float[] btnUndo = new float[4];
    private float[] btnLoad = new float[4];
    private float[] btnBind = new float[4];
    private final List<float[]> panelTabs = new ArrayList<>();
    private final List<float[]> strategyBtns = new ArrayList<>();
    private float panelX, panelY, panelW, panelH;

    /** 打开页面前由管理入口设置默认作用域（按 {@code AdminContext.currentMode()} 映射）。 */
    public static void preferredScope(ShopScopeRef value) {
        if (value != null) {
            scope = value;
        }
    }

    public static ShopScopeRef currentScope() {
        return scope;
    }

    private static SelectionModel selection() {
        return selectionFor(scope);
    }

    /** 指定作用域的选区（跨页面/回退界面共享同一份选择）。 */
    public static SelectionModel selectionFor(ShopScopeRef value) {
        return SELECTIONS.computeIfAbsent(value == null ? ShopScopeRef.DAILY_SHOP : value, ignored -> new SelectionModel());
    }

    @Override
    public void init(AddonPageHost host) {
        this.host = host;
        if (ClientBatchState.scope() != scope || ClientBatchState.rows().isEmpty()) {
            BatchClient.requestList(scope);
        }
        if (!ClientTagPanelState.loaded()) {
            TagPanelClient.requestSnapshot();
        }
        this.search = new SkiaTextField(host.screen(), host.font(), 64)
                .placeholder(tr("gui.module_shop_tags.search"))
                .clearable(true)
                .fontSize(V2.FS_S)
                .onChange(value -> {
                    this.query = value == null ? "" : value;
                    this.page = 0;
                });
        host.registerInput(this.search.editBox());
        this.condField = new SkiaTextField(host.screen(), host.font(), 512)
                .placeholder(tr("gui.module_shop_tags.binding.condition_hint"))
                .clearable(true)
                .fontSize(V2.FS_S);
        this.lockField = new SkiaTextField(host.screen(), host.font(), 120)
                .placeholder(tr("gui.module_shop_tags.binding.reason_hint"))
                .clearable(true)
                .fontSize(V2.FS_S);
        host.registerInput(this.condField.editBox());
        host.registerInput(this.lockField.editBox());
    }

    private List<BatchItemView> rows() {
        if (this.cachedRevision != ClientBatchState.revision() || this.cachedScope != ClientBatchState.scope()) {
            List<BatchItemView> out = new ArrayList<>();
            for (ClientBatchState.Row row : ClientBatchState.rows()) {
                out.add(new BatchItemView(row.entryId(), row.displayName(), row.itemId(), row.category(), row.tags()));
            }
            this.cachedRows = List.copyOf(out);
            this.cachedRevision = ClientBatchState.revision();
            this.cachedScope = ClientBatchState.scope();
        }
        return this.cachedRows;
    }

    private List<BatchItemView> visibleRows() {
        String needle = this.query == null ? "" : this.query.trim().toLowerCase(java.util.Locale.ROOT);
        SelectionModel model = selection();
        List<BatchItemView> out = new ArrayList<>();
        for (BatchItemView item : rows()) {
            if (!needle.isEmpty()
                    && !item.displayName().toLowerCase(java.util.Locale.ROOT).contains(needle)
                    && !item.itemId().toLowerCase(java.util.Locale.ROOT).contains(needle)
                    && !item.entryId().toLowerCase(java.util.Locale.ROOT).contains(needle)) {
                continue;
            }
            if (onlySelected && !model.isSelected(item.entryId())) {
                continue;
            }
            out.add(item);
        }
        return out;
    }

    private static boolean usable(TagKey key) {
        for (ClientTagPanelState.TagRow row : ClientTagPanelState.tags()) {
            if (row.key().equals(key.id())) {
                return row.enabled();
            }
        }
        return false;
    }

    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }

    @Override
    public void render(Canvas c, AddonFrame f) {
        float x = f.x();
        float y = f.y();
        float w = f.w();
        float h = Math.max(60.0F, f.barTop() - y);
        this.rowRects.clear();
        this.tagRects.clear();
        this.scopeBtns.clear();
        this.opBtns.clear();
        this.panelTabs.clear();
        this.strategyBtns.clear();

        SelectionModel model = selection();
        float headerCy = y + V2.CTRL / 2 + 2;
        V2.bold(c, tr("gui.module_shop_tags.batch.title"), V2.FS_T, TEXT, x, headerCy, 120.0F, Text.Align.LEFT);

        float bx = x + Math.max(96.0F, V2.width(tr("gui.module_shop_tags.batch.title"), V2.FS_T, true) + 10.0F);
        for (ShopScopeRef value : ShopScopeRef.values()) {
            String label = tr(scopeKey(value));
            float bw = Math.max(56.0F, V2.buttonWidth(label) + 14.0F);
            this.scopeBtns.add(new float[]{bx, y + 2, bw, V2.CTRL});
            V2.button(c, label, value == scope ? V2.Btn.PRIMARY : V2.Btn.GHOST, bx, y + 2, bw, V2.CTRL,
                    hit(f, bx, y + 2, bw, V2.CTRL) ? 1.0F : 0.0F);
            bx += bw + 4;
        }

        // 右侧：刷新 / 撤销
        float undoW = Math.max(64.0F, V2.buttonWidth(tr("gui.module_shop_tags.batch.undo")) + 14.0F);
        float refreshW = Math.max(56.0F, V2.buttonWidth(tr("gui.module_shop_tags.refresh")) + 14.0F);
        this.btnUndo = new float[]{x + w - undoW, y + 2, undoW, V2.CTRL};
        this.btnRefresh = new float[]{x + w - undoW - refreshW - 6, y + 2, refreshW, V2.CTRL};
        V2.button(c, tr("gui.module_shop_tags.refresh"), V2.Btn.GHOST, this.btnRefresh[0], this.btnRefresh[1],
                this.btnRefresh[2], this.btnRefresh[3], hit(f, this.btnRefresh) ? 1.0F : 0.0F);
        boolean canUndo = ClientBatchState.undoDepth() > 0;
        V2.button(c, tr("gui.module_shop_tags.batch.undo"), canUndo ? V2.Btn.NORMAL : V2.Btn.DISABLED,
                this.btnUndo[0], this.btnUndo[1], this.btnUndo[2], this.btnUndo[3], hit(f, this.btnUndo) ? 1.0F : 0.0F);

        float tableY = y + V2.CTRL + 8;
        this.panelW = Math.max(180.0F, Math.min(260.0F, w * 0.34F));
        this.panelX = x + w - this.panelW;
        this.panelY = tableY;
        this.panelH = h - (tableY - y);
        float tableW = w - this.panelW - 10;

        // 工具条
        float chipY = tableY;
        String selectAllLabel = tr("gui.module_shop_tags.batch.select_all");
        String clearLabel = tr("gui.module_shop_tags.batch.clear");
        String onlyLabel = tr("gui.module_shop_tags.batch.only_selected");
        float chipH = 16.0F;
        float cw1 = Math.max(72.0F, V2.width(selectAllLabel, V2.FS_XS, false) + 16.0F);
        float cw2 = Math.max(52.0F, V2.width(clearLabel, V2.FS_XS, false) + 16.0F);
        float cw3 = Math.max(72.0F, V2.width(onlyLabel, V2.FS_XS, false) + 16.0F);
        this.btnSelectAll = new float[]{x, chipY, cw1, chipH};
        this.btnClear = new float[]{x + cw1 + 4, chipY, cw2, chipH};
        this.btnOnlySelected = new float[]{x + cw1 + cw2 + 8, chipY, cw3, chipH};
        V2.button(c, selectAllLabel, V2.Btn.GHOST, this.btnSelectAll[0], this.btnSelectAll[1], cw1, chipH,
                hit(f, this.btnSelectAll) ? 1.0F : 0.0F);
        V2.button(c, clearLabel, V2.Btn.GHOST, this.btnClear[0], this.btnClear[1], cw2, chipH,
                hit(f, this.btnClear) ? 1.0F : 0.0F);
        V2.button(c, onlyLabel, onlySelected ? V2.Btn.PRIMARY : V2.Btn.GHOST, this.btnOnlySelected[0],
                this.btnOnlySelected[1], cw3, chipH, hit(f, this.btnOnlySelected) ? 1.0F : 0.0F);
        float searchW = Math.max(96.0F, Math.min(168.0F, tableW * 0.28F));
        if (this.search != null) {
            this.search.render(c, x + tableW - searchW, chipY, searchW);
        }

        List<BatchItemView> visible = visibleRows();
        int pages = Math.max(1, (visible.size() + ROWS_PER_PAGE - 1) / ROWS_PER_PAGE);
        if (this.page >= pages) {
            this.page = pages - 1;
        }
        if (this.page < 0) {
            this.page = 0;
        }
        int from = this.page * ROWS_PER_PAGE;
        int to = Math.min(visible.size(), from + ROWS_PER_PAGE);
        List<BatchItemView> pageRows = visible.subList(from, to);

        float listY = chipY + chipH + 6;
        float listH = Math.max(V2.ROW * 2, this.panelH - (listY - this.panelY) - V2.FOOT - 22);
        float[][] cols = V2.columns(x, tableW, 8, 6, 22, 0, 150, 88, 120);
        V2.tableHead(c, x, listY, tableW, cols, HEADS, ALIGNS, -1, false);
        float ry = listY + V2.HEAD;
        if (pageRows.isEmpty()) {
            V2.empty(c, tr("gui.module_shop_tags.batch.empty"), x, ry, tableW, Math.max(V2.ROW, listH - V2.HEAD));
        }
        for (BatchItemView item : pageRows) {
            boolean hovered = f.mouseX() >= x && f.mouseX() < x + tableW
                    && f.mouseY() >= ry && f.mouseY() < ry + V2.ROW;
            boolean selected = model.isSelected(item.entryId());
            if (hovered) {
                Draw.fill(c, x - 2, ry, tableW + 4, V2.ROW, 3.0F, 0x18FFFFFF);
            }
            if (selected) {
                Draw.fill(c, x - 2, ry, 2.0F, V2.ROW, 1.0F, OK);
            }
            float cy = ry + V2.ROW / 2;
            Draw.stroke(c, cols[0][0] + 2, cy - 5, 10, 10, 2.0F, 1.0F, selected ? OK : TEXT_3);
            if (selected) {
                Draw.fill(c, cols[0][0] + 4, cy - 3, 6, 6, 1.0F, OK);
            }
            V2.text(c, item.displayName(), V2.FS_S, selected ? TEXT : TEXT_2, cols[1][0], cy, cols[1][1], Text.Align.LEFT);
            V2.text(c, item.itemId(), V2.FS_XS, TEXT_3, cols[2][0], cy, cols[2][1], Text.Align.LEFT);
            V2.text(c, item.category(), V2.FS_XS, TEXT_3, cols[3][0], cy, cols[3][1], Text.Align.LEFT);
            V2.text(c, tagSummary(item.tags()), V2.FS_XS, TEXT_2, cols[4][0], cy, cols[4][1], Text.Align.LEFT);
            this.rowRects.add(new float[]{x, ry, tableW, V2.ROW, from + this.rowRects.size()});
            ry += V2.ROW;
        }

        // 分页
        float pageY = listY + listH + 4;
        String pageText = tr("gui.module_shop_tags.batch.page", this.page + 1, pages, visible.size());
        V2.text(c, pageText, V2.FS_XS, TEXT_3, x, pageY + 8, tableW, Text.Align.LEFT);
        float pw = 26.0F;
        this.btnNext = new float[]{x + tableW - pw, pageY, pw, 16};
        this.btnPrev = new float[]{x + tableW - pw * 2 - 4, pageY, pw, 16};
        V2.button(c, ">", this.page + 1 < pages ? V2.Btn.NORMAL : V2.Btn.DISABLED,
                this.btnNext[0], this.btnNext[1], pw, 16, hit(f, this.btnNext) ? 1.0F : 0.0F);
        V2.button(c, "<", this.page > 0 ? V2.Btn.NORMAL : V2.Btn.DISABLED,
                this.btnPrev[0], this.btnPrev[1], pw, 16, hit(f, this.btnPrev) ? 1.0F : 0.0F);

        drawPanel(c, f);
    }

    private void drawPanel(Canvas c, AddonFrame f) {
        float x = this.panelX;
        float y = this.panelY;
        float w = this.panelW;
        float h = this.panelH;
        Draw.fill(c, x, y, w, h, 4.0F, 0x22000000);
        float cy = y + 8;
        String tabBatch = tr("gui.module_shop_tags.batch.tab_batch");
        String tabBind = tr("gui.module_shop_tags.batch.tab_binding");
        float halfW = (w - 20) / 2.0F;
        this.panelTabs.add(new float[]{x + 8, cy, halfW, 18});
        this.panelTabs.add(new float[]{x + 12 + halfW, cy, halfW, 18});
        V2.button(c, tabBatch, this.panelTab == 0 ? V2.Btn.PRIMARY : V2.Btn.GHOST, x + 8, cy, halfW, 18,
                hit(f, this.panelTabs.get(0)) ? 1.0F : 0.0F);
        V2.button(c, tabBind, this.panelTab == 1 ? V2.Btn.PRIMARY : V2.Btn.GHOST, x + 12 + halfW, cy, halfW, 18,
                hit(f, this.panelTabs.get(1)) ? 1.0F : 0.0F);
        cy += 26;
        if (this.panelTab == 1) {
            drawBindingPanel(c, f, x, y, w, h, cy);
            return;
        }
        V2.bold(c, tr("gui.module_shop_tags.batch.operation"), V2.FS_XS, TEXT_2, x + 8, cy + 6, w - 16, Text.Align.LEFT);
        cy += 18;

        float ow = (w - 24) / 3.0F;
        int index = 0;
        for (BatchOp value : BatchOp.values()) {
            float ox = x + 8 + index * (ow + 4);
            String label = tr(opKey(value));
            this.opBtns.add(new float[]{ox, cy, ow, 18});
            V2.button(c, label, value == op ? V2.Btn.PRIMARY : V2.Btn.GHOST, ox, cy, ow, 18,
                    hit(f, ox, cy, ow, 18) ? 1.0F : 0.0F);
            index++;
        }
        cy += 26;

        V2.text(c, tr("gui.module_shop_tags.batch.tags", CHOSEN.size()), V2.FS_XS, TEXT_2, x + 8, cy, w - 16, Text.Align.LEFT);
        cy += 14;

        List<ClientTagPanelState.TagRow> tags = ClientTagPanelState.tags();
        float listH = Math.max(TAG_ROW * 3, h - (cy - y) - 96);
        int visibleTags = Math.max(1, (int) (listH / TAG_ROW));
        int maxScroll = Math.max(0, tags.size() - visibleTags);
        if (this.tagScroll > maxScroll) {
            this.tagScroll = maxScroll;
        }
        for (int i = 0; i < visibleTags && this.tagScroll + i < tags.size(); i++) {
            ClientTagPanelState.TagRow tag = tags.get(this.tagScroll + i);
            float ty = cy + i * TAG_ROW;
            boolean chosen = CHOSEN.contains(TagKey.parse(tag.key()));
            boolean hovered = f.mouseX() >= x + 4 && f.mouseX() < x + w - 4
                    && f.mouseY() >= ty && f.mouseY() < ty + TAG_ROW;
            if (hovered) {
                Draw.fill(c, x + 4, ty, w - 8, TAG_ROW, 2.0F, 0x18FFFFFF);
            }
            Draw.stroke(c, x + 8, ty + 4, 8, 8, 1.0F, 1.0F, chosen ? OK : TEXT_3);
            if (chosen) {
                Draw.fill(c, x + 10, ty + 6, 4, 4, 0.5F, OK);
            }
            String label = tag.displayName() == null || tag.displayName().isBlank() ? tag.key() : tag.displayName();
            V2.text(c, label, V2.FS_XS, tag.enabled() ? (chosen ? TEXT : TEXT_2) : TEXT_3,
                    x + 22, ty + TAG_ROW / 2, w - 30, Text.Align.LEFT);
            this.tagRects.add(new float[]{x + 4, ty, w - 8, TAG_ROW, this.tagScroll + i});
        }
        cy += listH + 6;

        SelectionModel model = selection();
        int changed = 0;
        int unchanged = 0;
        Set<TagKey> cleared = new LinkedHashSet<>();
        for (String id : model.selectedList()) {
            BatchItemView item = find(id);
            if (item == null) {
                continue;
            }
            Set<TagKey> after = BatchProcessor.preview(item.tags(), op, CHOSEN, BatchPage::usable);
            if (after.equals(item.tags())) {
                unchanged++;
            } else {
                changed++;
                if (op == BatchOp.OVERWRITE) {
                    Set<TagKey> removed = new LinkedHashSet<>(item.tags());
                    removed.removeAll(after);
                    cleared.addAll(removed);
                }
            }
        }
        V2.text(c, tr("gui.module_shop_tags.batch.preview", changed, unchanged), V2.FS_XS, changed > 0 ? WARN : TEXT_3,
                x + 8, cy, w - 16, Text.Align.LEFT);
        cy += 12;
        if (op == BatchOp.OVERWRITE && !cleared.isEmpty()) {
            V2.text(c, tr("gui.module_shop_tags.batch.clears", cleared.size()), V2.FS_XS, DANGER,
                    x + 8, cy, w - 16, Text.Align.LEFT);
            cy += 12;
        }

        boolean canApply = changed > 0 && !CHOSEN.isEmpty();
        String applyLabel = this.armed ? tr("gui.module_shop_tags.batch.confirm") : tr("gui.module_shop_tags.batch.apply");
        this.btnApply = new float[]{x + 8, y + h - 46, w - 16, 20};
        V2.button(c, applyLabel, canApply ? (this.armed ? V2.Btn.DANGER : V2.Btn.PRIMARY) : V2.Btn.DISABLED,
                this.btnApply[0], this.btnApply[1], this.btnApply[2], this.btnApply[3],
                hit(f, this.btnApply) ? 1.0F : 0.0F);

        ClientBatchState.Result result = ClientBatchState.lastResult();
        if (result != null) {
            String text = result.hasError()
                    ? tr("gui.module_shop_tags.batch.error." + result.error(), result.error())
                    : tr("gui.module_shop_tags.batch.result", result.success(), result.unchanged(), result.failed());
            V2.text(c, text, V2.FS_XS, result.hasError() ? DANGER : (result.failed() > 0 ? WARN : OK),
                    x + 8, y + h - 18, w - 16, Text.Align.LEFT);
        }
    }

    private void drawBindingPanel(Canvas c, AddonFrame f, float x, float y, float w, float h, float cy) {
        SelectionModel model = selection();
        int count = model.size();
        V2.text(c, tr("gui.module_shop_tags.binding.targets", count), V2.FS_XS, count > 0 ? TEXT_2 : TEXT_3,
                x + 8, cy, w - 16, Text.Align.LEFT);
        cy += 14;
        float ow = (w - 24) / 3.0F;
        int index = 0;
        for (DisplayStrategy value : DisplayStrategy.values()) {
            float ox = x + 8 + index * (ow + 4);
            String label = tr("gui.module_shop_tags.binding.strategy." + value.key());
            this.strategyBtns.add(new float[]{ox, cy, ow, 18});
            V2.button(c, label, value == this.bindStrategy ? V2.Btn.PRIMARY : V2.Btn.GHOST, ox, cy, ow, 18,
                    hit(f, ox, cy, ow, 18) ? 1.0F : 0.0F);
            index++;
        }
        cy += 26;
        V2.text(c, tr("gui.module_shop_tags.binding.condition"), V2.FS_XS, TEXT_2, x + 8, cy, w - 16, Text.Align.LEFT);
        cy += 14;
        if (this.condField != null) {
            this.condField.render(c, x + 8, cy, w - 16);
        }
        cy += 20;
        String condition = this.condField == null ? "" : this.condField.value();
        String stat;
        int color = TEXT_3;
        if (condition == null || condition.isBlank()) {
            stat = tr("gui.module_shop_tags.binding.no_condition");
        } else {
            ConditionNode node = ConditionCodec.parse(condition);
            ConditionValidator.Result check = ConditionValidator.validate(node);
            if (!check.valid()) {
                stat = tr("gui.module_shop_tags.binding.invalid." + check.code());
                color = DANGER;
            } else {
                stat = tr("gui.module_shop_tags.binding.stats", ConditionLimits.nodes(node),
                        ConditionLimits.depth(node), ConditionLimits.MAX_NODES, ConditionLimits.MAX_DEPTH);
            }
        }
        V2.text(c, stat, V2.FS_XS, color, x + 8, cy, w - 16, Text.Align.LEFT);
        cy += 12;
        V2.text(c, tr("gui.module_shop_tags.binding.reason"), V2.FS_XS, TEXT_2, x + 8, cy, w - 16, Text.Align.LEFT);
        cy += 14;
        if (this.lockField != null) {
            this.lockField.render(c, x + 8, cy, w - 16);
        }
        cy += 24;
        String load = tr("gui.module_shop_tags.binding.load");
        float lw = Math.max(64.0F, V2.buttonWidth(load) + 14.0F);
        this.btnLoad = new float[]{x + 8, cy, lw, 18};
        V2.button(c, load, count == 1 ? V2.Btn.GHOST : V2.Btn.DISABLED, this.btnLoad[0], this.btnLoad[1],
                lw, 18, hit(f, this.btnLoad) ? 1.0F : 0.0F);

        String applyLabel = tr("gui.module_shop_tags.binding.apply", count);
        this.btnBind = new float[]{x + 8, y + h - 46, w - 16, 20};
        V2.button(c, applyLabel, count > 0 ? V2.Btn.PRIMARY : V2.Btn.DISABLED, this.btnBind[0], this.btnBind[1],
                this.btnBind[2], this.btnBind[3], hit(f, this.btnBind) ? 1.0F : 0.0F);
        String error = ClientBindingState.error();
        String text = "";
        int rc = TEXT_3;
        if (error != null && !error.isEmpty()) {
            text = tr("gui.module_shop_tags.binding.error." + error, error);
            rc = DANGER;
        } else if (ClientBindingState.updated() > 0 || ClientBindingState.failed() > 0) {
            text = tr("gui.module_shop_tags.binding.result", ClientBindingState.updated(), ClientBindingState.failed());
            rc = ClientBindingState.failed() > 0 ? WARN : OK;
            if (!ClientBindingState.failures().isEmpty()) {
                text = text + " " + ClientBindingState.failures().get(0);
            }
        }
        if (!text.isEmpty()) {
            V2.text(c, text, V2.FS_XS, rc, x + 8, y + h - 18, w - 16, Text.Align.LEFT);
        }
        syncBindingDraft(model);
    }

    private void syncBindingDraft(SelectionModel model) {
        if (this.condField == null || this.lockField == null) {
            return;
        }
        long revision = ClientBindingState.revision();
        if (revision == this.syncedBindingRevision) {
            return;
        }
        this.syncedBindingRevision = revision;
        List<String> selected = model.selectedList();
        if (selected.size() != 1 || !selected.get(0).equals(ClientBindingState.entryId())) {
            return;
        }
        this.condField.setValue(ClientBindingState.condition());
        this.lockField.setValue(ClientBindingState.lockReason());
        this.bindStrategy = DisplayStrategy.byKeyOr(ClientBindingState.strategy(), DisplayStrategy.DEFAULT);
    }

    private boolean bindClick(AddonFrame f) {
        for (int i = 0; i < this.strategyBtns.size(); i++) {
            if (hit(f, this.strategyBtns.get(i))) {
                this.bindStrategy = DisplayStrategy.values()[i];
                return true;
            }
        }
        if (this.condField != null && this.condField.mouseClicked(f.mouseX(), f.mouseY(), 0)) {
            return true;
        }
        if (this.lockField != null && this.lockField.mouseClicked(f.mouseX(), f.mouseY(), 0)) {
            return true;
        }
        if (hit(f, this.btnLoad)) {
            List<String> selected = selection().selectedList();
            if (selected.size() == 1) {
                BindingClient.request(selected.get(0));
            }
            return true;
        }
        if (hit(f, this.btnBind)) {
            List<String> selected = selection().selectedList();
            if (!selected.isEmpty()) {
                BindingClient.set(scope, selected,
                        this.condField == null ? "" : this.condField.value(),
                        this.bindStrategy.key(),
                        this.lockField == null ? "" : this.lockField.value());
            }
            return true;
        }
        return true;
    }

    private BatchItemView find(String entryId) {
        for (BatchItemView item : rows()) {
            if (item.entryId().equals(entryId)) {
                return item;
            }
        }
        return null;
    }

    private static String tagSummary(Set<TagKey> tags) {
        if (tags.isEmpty()) {
            return "—";
        }
        StringBuilder out = new StringBuilder();
        int count = 0;
        for (TagKey key : tags) {
            if (count >= 2) {
                out.append(" +").append(tags.size() - 2);
                break;
            }
            if (count > 0) {
                out.append(", ");
            }
            out.append(key.rawId());
            count++;
        }
        return out.toString();
    }

    private static String scopeKey(ShopScopeRef value) {
        return "gui.module_shop_tags.scope." + value.key();
    }

    private static String opKey(BatchOp value) {
        return "gui.module_shop_tags.batch.op." + value.key();
    }

    private static boolean hit(AddonFrame f, float[] rect) {
        return hit(f, rect[0], rect[1], rect[2], rect[3]);
    }

    private static boolean hit(AddonFrame f, float x, float y, float w, float h) {
        return f.mouseX() >= x && f.mouseX() < x + w && f.mouseY() >= y && f.mouseY() < y + h;
    }

    @Override
    public boolean mouseClicked(AddonFrame f, double mouseX, double mouseY, int button) {
        if (button != 0) {
            return false;
        }
        for (int i = 0; i < this.scopeBtns.size(); i++) {
            if (hit(f, this.scopeBtns.get(i))) {
                ShopScopeRef next = ShopScopeRef.values()[i];
                if (next != scope) {
                    scope = next;
                    this.page = 0;
                    this.armed = false;
                    BatchClient.requestList(scope);
                }
                return true;
            }
        }
        if (hit(f, this.btnRefresh)) {
            BatchClient.requestList(scope);
            return true;
        }
        if (hit(f, this.btnUndo) && ClientBatchState.undoDepth() > 0) {
            BatchClient.undo(scope);
            return true;
        }
        if (hit(f, this.btnSelectAll)) {
            List<String> ids = new ArrayList<>();
            for (BatchItemView item : visibleRows()) {
                ids.add(item.entryId());
            }
            selection().selectAll(ids);
            return true;
        }
        if (hit(f, this.btnClear)) {
            selection().clear();
            return true;
        }
        if (hit(f, this.btnOnlySelected)) {
            onlySelected = !onlySelected;
            this.page = 0;
            return true;
        }
        if (hit(f, this.btnPrev)) {
            this.page = Math.max(0, this.page - 1);
            return true;
        }
        if (hit(f, this.btnNext)) {
            this.page++;
            return true;
        }
        for (int i = 0; i < this.panelTabs.size(); i++) {
            if (hit(f, this.panelTabs.get(i))) {
                if (this.panelTab != i) {
                    this.panelTab = i;
                    this.armed = false;
                }
                return true;
            }
        }
        if (this.panelTab == 1) {
            return bindClick(f);
        }
        for (int i = 0; i < this.opBtns.size(); i++) {
            if (hit(f, this.opBtns.get(i))) {
                op = BatchOp.values()[i];
                this.armed = false;
                return true;
            }
        }
        for (float[] rect : this.tagRects) {
            if (hit(f, rect)) {
                int index = (int) rect[4];
                List<ClientTagPanelState.TagRow> tags = ClientTagPanelState.tags();
                if (index >= 0 && index < tags.size()) {
                    TagKey key = TagKey.parse(tags.get(index).key());
                    if (key != null && !CHOSEN.remove(key)) {
                        CHOSEN.add(key);
                    }
                    this.armed = false;
                }
                return true;
            }
        }
        for (float[] rect : this.rowRects) {
            if (hit(f, rect)) {
                int index = (int) rect[4];
                List<BatchItemView> visible = visibleRows();
                if (index >= 0 && index < visible.size()) {
                    selection().toggle(visible.get(index).entryId());
                    this.armed = false;
                    if (this.panelTab == 1 && selection().size() == 1) {
                        BindingClient.request(selection().selectedList().get(0));
                    }
                }
                return true;
            }
        }
        if (hit(f, this.btnApply) && !CHOSEN.isEmpty()) {
            if (!this.armed) {
                this.armed = true;
                return true;
            }
            this.armed = false;
            BatchClient.apply(scope, op, Set.copyOf(CHOSEN), selection().selected());
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(AddonFrame f, double mouseX, double mouseY, double scrollY) {
        if (scrollY == 0) {
            return false;
        }
        if (mouseX >= this.panelX && mouseX < this.panelX + this.panelW) {
            this.tagScroll = Math.max(0, this.tagScroll - (int) Math.signum(scrollY) * 2);
            return true;
        }
        return false;
    }

    /** 失败原因码 → 可读文本（界面展示用）。 */
    public static String reasonText(String code) {
        if (code == null) {
            return "";
        }
        return switch (code) {
            case ItemFailure.MISSING_IN_SCOPE -> tr("gui.module_shop_tags.batch.reason.missing");
            case ItemFailure.INVALID_ENTRY -> tr("gui.module_shop_tags.batch.reason.invalid");
            case ItemFailure.TAG_UNAVAILABLE -> tr("gui.module_shop_tags.batch.reason.tag_unavailable");
            case ItemFailure.STORAGE_ERROR -> tr("gui.module_shop_tags.batch.reason.storage");
            default -> code;
        };
    }
}
