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
import cn.autoforged.module_shop_tags.core.expr.AndNode;
import cn.autoforged.module_shop_tags.core.expr.ConditionNode;
import cn.autoforged.module_shop_tags.core.expr.TagNode;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import cn.autoforged.module_shop_tags.storage.codec.ConditionCodec;
import cn.autoforged.module_shop.api.client.AddonFrame;
import cn.autoforged.module_shop.api.client.AddonPage;
import cn.autoforged.module_shop.api.client.AddonPageHost;
import cn.autoforged.module_shop.api.client.ShopTheme;
import cn.autoforged.module_shop.client.ui.render.Draw;
import cn.autoforged.module_shop.client.ui.render.Text;
import cn.autoforged.module_shop.client.ui.v2.V2;
import cn.autoforged.module_shop.client.ui.widget.SkiaTextField;
import io.github.humbleui.skija.Canvas;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 批量打标签页（UI v2 版）：分页列表 + 跨页选区 + 操作面板 + 预览 + 二次确认 + 结果。
 *
 * <p>选区与筛选都走 {@code core.batch} 的模型（{@link SelectionModel} / {@link ItemFilter}），
 * 本类只负责绘制与命中测试；标签可用性预览与服务端同源（{@link BatchProcessor#preview}）。</p>
 */
public final class BatchPage implements AddonPage {

    private static final int SCROLL_ROWS = 3;
    private static final float ROW_H = 12.0F;
    private static final float ICON = 11.0F;
    private static final int TAG_ROW = 16;
    private static final String[] HEADS = {"", "商品", "物品", "分类", "标签", "显示状态"};
    private static final Text.Align[] ALIGNS = {
            Text.Align.LEFT, Text.Align.LEFT, Text.Align.LEFT, Text.Align.LEFT, Text.Align.LEFT, Text.Align.LEFT
    };

    /**
     * 该行在「不满足条件时」的处理方式（未绑定标签 → 无限制）。
     *
     * <p>这里展示的是**配置值**，不是当前玩家的实时判定结果：
     * 批改页是管理端界面、没有玩家上下文，展示实时结果会给出误导性信息。
     */
    private static String strategyLabel(BatchItemView item) {
        if (item.tags().isEmpty()) {
            return Component.translatableWithFallback(
                    "gui.module_shop_tags.batch.state.none", "无限制").getString();
        }
        return switch (item.strategy()) {
            case "show_if_match" -> Component.translatableWithFallback(
                    "gui.module_shop_tags.batch.state.show", "满足显现").getString();
            case "hide_if_unmet" -> Component.translatableWithFallback(
                    "gui.module_shop_tags.batch.state.hide", "不满足隐藏").getString();
            default -> Component.translatableWithFallback(
                    "gui.module_shop_tags.batch.state.lock", "不满足锁定").getString();
        };
    }

    private static int strategyColor(BatchItemView item) {
        if (item.tags().isEmpty()) {
            return ShopTheme.text3();
        }
        return switch (item.strategy()) {
            case "show_if_match" -> ShopTheme.green();
            case "hide_if_unmet" -> ShopTheme.text3();
            default -> ShopTheme.text();
        };
    }


    private static final EnumMap<ShopScopeRef, SelectionModel> SELECTIONS = new EnumMap<>(ShopScopeRef.class);
    private static final LinkedHashSet<TagKey> CHOSEN = new LinkedHashSet<>();
    private static ShopScopeRef scope = ShopScopeRef.DAILY_SHOP;
    private static BatchOp op = BatchOp.ADD;
    private static boolean onlySelected;

    private AddonPageHost host;
    private SkiaTextField search;
    private String query = "";
    private int listScroll;
    private int listRows = 10;
    private float listX, listY, listW, listH;
    private final Map<String, ItemStack> iconCache = new HashMap<>();
    private int tagScroll;
    private boolean armed;
    private List<BatchItemView> cachedRows = List.of();
    private int cachedRevision = -1;
    private ShopScopeRef cachedScope;
    private SkiaTextField lockField;
    private final LinkedHashSet<TagKey> bindTags = new LinkedHashSet<>();
    private boolean bindAdvanced;
    private int bindTagScroll;
    private float bindListX, bindListY, bindListW, bindListH;
    private final List<float[]> bindTagRects = new ArrayList<>();
    private int panelTab;
    private DisplayStrategy bindStrategy = DisplayStrategy.DEFAULT;
    private long syncedBindingRevision = -1;
    private String syncedBindingEntry;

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
                    this.listScroll = 0;
                });
        host.registerInput(this.search.editBox());
        this.lockField = new SkiaTextField(host.screen(), host.font(), 120)
                .placeholder(tr("gui.module_shop_tags.binding.reason_hint"))
                .clearable(true)
                .fontSize(V2.FS_S);
        host.registerInput(this.lockField.editBox());
    }

    private List<BatchItemView> rows() {
        if (this.cachedRevision != ClientBatchState.revision() || this.cachedScope != ClientBatchState.scope()) {
            List<BatchItemView> out = new ArrayList<>();
            for (ClientBatchState.Row row : ClientBatchState.rows()) {
                out.add(new BatchItemView(row.entryId(), row.displayName(), row.itemId(), row.category(), row.tags(),
                        row.strategy()));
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
        V2.bold(c, tr("gui.module_shop_tags.batch.title"), V2.FS_T, ShopTheme.text(), x, headerCy, 120.0F, Text.Align.LEFT);

        float bx = x + Math.max(96.0F, V2.width(tr("gui.module_shop_tags.batch.title"), V2.FS_T, true) + 10.0F);
        for (ShopScopeRef value : ShopScopeRef.values()) {
            String label = tr(scopeKey(value));
            float bw = Math.max(56.0F, V2.buttonWidth(label) + 14.0F);
            this.scopeBtns.add(new float[]{bx, y + 2, bw, V2.CTRL});
            choiceButton(c, f, label, value == scope, bx, y + 2, bw, V2.CTRL);
            bx += bw + 4;
        }

        // 右侧：刷新 / 撤销
        float undoW = Math.max(64.0F, V2.buttonWidth(tr("gui.module_shop_tags.batch.undo")) + 14.0F);
        float refreshW = Math.max(56.0F, V2.buttonWidth(tr("gui.module_shop_tags.refresh")) + 14.0F);
        this.btnUndo = new float[]{x + w - undoW, y + 2, undoW, V2.CTRL};
        this.btnRefresh = new float[]{x + w - undoW - refreshW - 6, y + 2, refreshW, V2.CTRL};
        ghostButton(c, f, tr("gui.module_shop_tags.refresh"), this.btnRefresh[0], this.btnRefresh[1],
                this.btnRefresh[2], this.btnRefresh[3]);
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
        ghostButton(c, f, selectAllLabel, this.btnSelectAll[0], this.btnSelectAll[1], cw1, chipH);
        ghostButton(c, f, clearLabel, this.btnClear[0], this.btnClear[1], cw2, chipH);
        choiceButton(c, f, onlyLabel, onlySelected, this.btnOnlySelected[0],
                this.btnOnlySelected[1], cw3, chipH);
        float searchW = Math.max(96.0F, Math.min(168.0F, tableW * 0.28F));
        if (this.search != null) {
            this.search.bounds(x + tableW - searchW, chipY, searchW, V2.CTRL).render(c, f.mouseX(), f.mouseY(), f.dtMs());
        }

        List<BatchItemView> visible = visibleRows();

        float listY = chipY + chipH + 6;
        float listH = Math.max(ROW_H * 2, this.panelH - (listY - this.panelY) - V2.FOOT - 4);
        this.listX = x;
        this.listY = listY;
        this.listW = tableW;
        this.listH = listH;
        int rowsFit = Math.max(1, (int) ((listH - V2.HEAD) / ROW_H));
        this.listRows = rowsFit;
        int maxScroll = Math.max(0, visible.size() - rowsFit);
        this.listScroll = Math.max(0, Math.min(this.listScroll, maxScroll));
        int from = this.listScroll;
        int to = Math.min(visible.size(), from + rowsFit);
        List<BatchItemView> pageRows = visible.subList(from, to);

        float[][] cols = V2.columns(x, tableW, 8, 6, 22, 0, 150, 88, 120, 100);
        V2.tableHead(c, x, listY, tableW, cols, HEADS, ALIGNS, -1, false);
        float ry = listY + V2.HEAD;
        if (pageRows.isEmpty()) {
            V2.empty(c, tr("gui.module_shop_tags.batch.empty"), x, ry, tableW, Math.max(ROW_H, listH - V2.HEAD));
        }
        for (BatchItemView item : pageRows) {
            boolean hovered = f.mouseX() >= x && f.mouseX() < x + tableW
                    && f.mouseY() >= ry && f.mouseY() < ry + ROW_H;
            boolean selected = model.isSelected(item.entryId());
            if (hovered) {
                Draw.fill(c, x - 2, ry, tableW + 4, ROW_H, 3.0F, 0x18FFFFFF);
            }
            if (selected) {
                Draw.fill(c, x - 2, ry, 2.0F, ROW_H, 1.0F, ShopTheme.green());
            }
            float cy = ry + ROW_H / 2;
            Draw.stroke(c, cols[0][0] + 2, cy - 5, 10, 10, 2.0F, 1.0F, selected ? ShopTheme.green() : ShopTheme.text3());
            if (selected) {
                Draw.fill(c, cols[0][0] + 4, cy - 3, 6, 6, 1.0F, ShopTheme.green());
            }
            float iconSize = ICON;
            ItemStack iconStack = iconFor(item.itemId());
            if (this.host != null && !iconStack.isEmpty()) {
                var overlay = this.host.items();
                if (overlay != null) {
                    overlay.add(iconStack, cols[1][0], cy - iconSize / 2, iconSize, false);
                }
            }
            V2.text(c, item.displayName(), V2.FS_S, selected ? ShopTheme.text() : ShopTheme.text2(), cols[1][0] + 18.0F, cy,
                    Math.max(0.0F, cols[1][1] - 18.0F), Text.Align.LEFT);
            V2.text(c, item.itemId(), V2.FS_S, ShopTheme.text3(), cols[2][0], cy, cols[2][1], Text.Align.LEFT);
            V2.text(c, item.category(), V2.FS_S, ShopTheme.text3(), cols[3][0], cy, cols[3][1], Text.Align.LEFT);
            V2.text(c, tagSummary(item.tags()), V2.FS_S, ShopTheme.text2(), cols[4][0], cy, cols[4][1], Text.Align.LEFT);
            // 显示状态：该商品在「不满足条件时」会怎样（满足显现 / 不满足锁定 / 不满足隐藏 / 无限制）
            V2.text(c, strategyLabel(item), V2.FS_S, strategyColor(item), cols[5][0], cy, cols[5][1], Text.Align.LEFT);
            this.rowRects.add(new float[]{x, ry, tableW, ROW_H, from + this.rowRects.size()});
            ry += ROW_H;
        }

        // 底部：当前窗口与上下翻页（滚轮可连续滚动）
        float pageY = listY + listH + 4;
        int pages = Math.max(1, (visible.size() + rowsFit - 1) / rowsFit);
        int currentPage = Math.min(pages - 1, this.listScroll / rowsFit);
        String pageText = tr("gui.module_shop_tags.batch.page", currentPage + 1, pages, visible.size());
        V2.text(c, pageText, V2.FS_S, ShopTheme.text3(), x, pageY + 8, tableW, Text.Align.LEFT);
        float pw = 26.0F;
        this.btnNext = new float[]{x + tableW - pw, pageY, pw, 16};
        this.btnPrev = new float[]{x + tableW - pw * 2 - 4, pageY, pw, 16};
        boolean canNext = this.listScroll + rowsFit < visible.size();
        V2.button(c, ">", canNext ? V2.Btn.NORMAL : V2.Btn.DISABLED,
                this.btnNext[0], this.btnNext[1], pw, 16, hit(f, this.btnNext) ? 1.0F : 0.0F);
        V2.button(c, "<", this.listScroll > 0 ? V2.Btn.NORMAL : V2.Btn.DISABLED,
                this.btnPrev[0], this.btnPrev[1], pw, 16, hit(f, this.btnPrev) ? 1.0F : 0.0F);

        drawPanel(c, f);
    }

    /** 只有「绑定」页签才显示条件/提示输入框；切走后隐藏，避免不可见的原版 EditBox 继续抢焦点。 */
    private void bindingFieldsVisible(boolean visible) {
        for (SkiaTextField field : new SkiaTextField[]{this.lockField}) {
            if (field != null) {
                field.visible(visible);
                field.editBox().setVisible(visible);
            }
        }
    }

    /** 页面被切走时由外层调用：隐藏本页所有输入框。 */
    public void hideInputs() {
        bindingFieldsVisible(false);
    }

    private void drawPanel(Canvas c, AddonFrame f) {
        float x = this.panelX;
        float y = this.panelY;
        float w = this.panelW;
        float h = this.panelH;
        bindingFieldsVisible(this.panelTab == 1);
        Draw.fill(c, x, y, w, h, 4.0F, 0x22000000);
        float cy = y + 8;
        String tabBatch = tr("gui.module_shop_tags.batch.tab_batch");
        String tabBind = tr("gui.module_shop_tags.batch.tab_binding");
        float halfW = (w - 20) / 2.0F;
        this.panelTabs.add(new float[]{x + 8, cy, halfW, 18});
        this.panelTabs.add(new float[]{x + 12 + halfW, cy, halfW, 18});
        choiceButton(c, f, tabBatch, this.panelTab == 0, x + 8, cy, halfW, 18);
        choiceButton(c, f, tabBind, this.panelTab == 1, x + 12 + halfW, cy, halfW, 18);
        cy += 26;
        if (this.panelTab == 1) {
            drawBindingPanel(c, f, x, y, w, h, cy);
            return;
        }
        V2.bold(c, tr("gui.module_shop_tags.batch.operation"), V2.FS_XS, ShopTheme.text2(), x + 8, cy + 6, w - 16, Text.Align.LEFT);
        cy += 18;

        float ow = (w - 24) / 3.0F;
        int index = 0;
        for (BatchOp value : BatchOp.values()) {
            float ox = x + 8 + index * (ow + 4);
            String label = tr(opKey(value));
            this.opBtns.add(new float[]{ox, cy, ow, 18});
            choiceButton(c, f, label, value == op, ox, cy, ow, 18);
            index++;
        }
        cy += 26;
        V2.text(c, tr("gui.module_shop_tags.batch.hint." + op.key()), V2.FS_XS, ShopTheme.text3(), x + 8, cy, w - 16, Text.Align.LEFT);
        cy += 14;

        V2.text(c, tr("gui.module_shop_tags.batch.tags", CHOSEN.size()), V2.FS_XS, ShopTheme.text2(), x + 8, cy, w - 16, Text.Align.LEFT);
        cy += 14;

        List<ClientTagPanelState.TagRow> tags = ClientTagPanelState.tags();
        // 底部实际只占：应用按钮 [h-46, h-26] + 汇总文案 [h-18, h-4]，共约 50px。
        // 以前这里写死预留 96px，白扔了约 3 行（TAG_ROW=16）的空间，标签一多就看不全。
        float listH = Math.max(TAG_ROW * 3, h - (cy - y) - 54);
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
            Draw.stroke(c, x + 8, ty + 4, 8, 8, 1.0F, 1.0F, chosen ? ShopTheme.green() : ShopTheme.text3());
            if (chosen) {
                Draw.fill(c, x + 10, ty + 6, 4, 4, 0.5F, ShopTheme.green());
            }
            String label = tag.displayName() == null || tag.displayName().isBlank() ? tag.key() : tag.displayName();
            V2.text(c, label, V2.FS_S, tag.enabled() ? (chosen ? ShopTheme.text() : ShopTheme.text2()) : ShopTheme.text3(),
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
        V2.text(c, tr("gui.module_shop_tags.batch.preview", changed, unchanged), V2.FS_XS, changed > 0 ? ShopTheme.gold() : ShopTheme.text3(),
                x + 8, cy, w - 16, Text.Align.LEFT);
        cy += 12;
        if (op == BatchOp.OVERWRITE && !cleared.isEmpty()) {
            V2.text(c, tr("gui.module_shop_tags.batch.clears", cleared.size()), V2.FS_XS, ShopTheme.red(),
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
            V2.text(c, text, V2.FS_XS, result.hasError() ? ShopTheme.red() : (result.failed() > 0 ? ShopTheme.gold() : ShopTheme.green()),
                    x + 8, y + h - 18, w - 16, Text.Align.LEFT);
        }
    }

    private void drawBindingPanel(Canvas c, AddonFrame f, float x, float y, float w, float h, float cy) {
        SelectionModel model = selection();
        int count = model.size();
        V2.text(c, tr("gui.module_shop_tags.binding.targets", count), V2.FS_XS, count > 0 ? ShopTheme.text2() : ShopTheme.text3(),
                x + 8, cy, w - 16, Text.Align.LEFT);
        cy += 14;
        float ow = (w - 24) / 3.0F;
        int index = 0;
        for (DisplayStrategy value : DisplayStrategy.values()) {
            float ox = x + 8 + index * (ow + 4);
            String label = tr("gui.module_shop_tags.binding.strategy." + value.key());
            this.strategyBtns.add(new float[]{ox, cy, ow, 18});
            choiceButton(c, f, label, value == this.bindStrategy, ox, cy, ow, 18);
            index++;
        }
        cy += 26;
        V2.text(c, tr("gui.module_shop_tags.binding.condition"), V2.FS_XS, ShopTheme.text2(), x + 8, cy, w - 16, Text.Align.LEFT);
        cy += 12;
        V2.text(c, tr("gui.module_shop_tags.binding.tags_hint"), V2.FS_XS, ShopTheme.text3(), x + 8, cy, w - 16, Text.Align.LEFT);
        cy += 12;
        this.bindTagRects.clear();
        float applyTop = y + h - 46;
        this.bindListX = x + 8;
        this.bindListY = cy;
        this.bindListW = w - 16;
        this.bindListH = Math.max(TAG_ROW, applyTop - cy - 80.0F);
        Draw.fill(c, this.bindListX, this.bindListY, this.bindListW, this.bindListH, 3.0F, ShopTheme.content());
        Draw.stroke(c, this.bindListX, this.bindListY, this.bindListW, this.bindListH, 3.0F, 1.0F, ShopTheme.borderDim());
        List<ClientTagPanelState.TagRow> bindable = ClientTagPanelState.tags();
        int visibleBind = Math.max(1, (int) (this.bindListH / TAG_ROW));
        int maxBind = Math.max(0, bindable.size() - visibleBind);
        if (this.bindTagScroll > maxBind) {
            this.bindTagScroll = maxBind;
        }
        if (bindable.isEmpty()) {
            V2.text(c, tr("gui.module_shop_tags.binding.empty_tags"), V2.FS_XS, ShopTheme.text3(),
                    this.bindListX + 6, this.bindListY + this.bindListH / 2, this.bindListW - 12, Text.Align.LEFT);
        } else {
            for (int i = 0; i < visibleBind && this.bindTagScroll + i < bindable.size(); i++) {
                ClientTagPanelState.TagRow tag = bindable.get(this.bindTagScroll + i);
                float ty = this.bindListY + i * TAG_ROW;
                TagKey key = TagKey.parse(tag.key());
                boolean chosen = key != null && this.bindTags.contains(key);
                boolean hovered = f.mouseX() >= this.bindListX + 2 && f.mouseX() < this.bindListX + this.bindListW - 2
                        && f.mouseY() >= ty && f.mouseY() < ty + TAG_ROW;
                if (hovered) {
                    Draw.fill(c, this.bindListX + 2, ty, this.bindListW - 4, TAG_ROW, 2.0F, ShopTheme.rowHover());
                }
                Draw.stroke(c, this.bindListX + 6, ty + 4, 8, 8, 1.0F, 1.0F,
                        chosen ? ShopTheme.green() : ShopTheme.text3());
                if (chosen) {
                    Draw.fill(c, this.bindListX + 8, ty + 6, 4, 4, 0.5F, ShopTheme.green());
                }
                String label = tag.displayName() == null || tag.displayName().isBlank() ? tag.key() : tag.displayName();
                V2.text(c, label, V2.FS_S,
                        tag.enabled() ? (chosen ? ShopTheme.text() : ShopTheme.text2()) : ShopTheme.text3(),
                        this.bindListX + 20, ty + TAG_ROW / 2, this.bindListW - 28, Text.Align.LEFT);
                this.bindTagRects.add(new float[]{this.bindListX + 4, ty, this.bindListW - 8, TAG_ROW, this.bindTagScroll + i});
            }
        }
        cy = this.bindListY + this.bindListH + 6;
        String stat;
        int color = ShopTheme.text3();
        if (this.bindAdvanced) {
            stat = tr("gui.module_shop_tags.binding.advanced");
            color = ShopTheme.gold();
        } else if (this.bindTags.isEmpty()) {
            stat = tr("gui.module_shop_tags.binding.no_condition");
        } else {
            stat = tr("gui.module_shop_tags.binding.selected", this.bindTags.size());
            color = ShopTheme.green();
        }
        V2.text(c, stat, V2.FS_XS, color, x + 8, cy, w - 16, Text.Align.LEFT);
        cy += 14;
        V2.text(c, tr("gui.module_shop_tags.binding.reason"), V2.FS_XS, ShopTheme.text2(), x + 8, cy, w - 16, Text.Align.LEFT);
        cy += 14;
        if (this.lockField != null) {
            this.lockField.bounds(x + 8, cy, w - 16, V2.CTRL).render(c, f.mouseX(), f.mouseY(), f.dtMs());
        }
        cy += 24;
        String load = tr("gui.module_shop_tags.binding.load");
        float lw = Math.max(64.0F, V2.buttonWidth(load) + 14.0F);
        this.btnLoad = new float[]{x + 8, cy, lw, 18};
        if (count == 1) {
            ghostButton(c, f, load, this.btnLoad[0], this.btnLoad[1], lw, 18);
        } else {
            V2.button(c, load, V2.Btn.DISABLED, this.btnLoad[0], this.btnLoad[1], lw, 18, 0.0F);
        }

        String applyLabel = tr("gui.module_shop_tags.binding.apply", count);
        this.btnBind = new float[]{x + 8, y + h - 46, w - 16, 20};
        V2.button(c, applyLabel, count > 0 ? V2.Btn.PRIMARY : V2.Btn.DISABLED, this.btnBind[0], this.btnBind[1],
                this.btnBind[2], this.btnBind[3], hit(f, this.btnBind) ? 1.0F : 0.0F);
        String error = ClientBindingState.error();
        String text = "";
        int rc = ShopTheme.text3();
        if (error != null && !error.isEmpty()) {
            text = tr("gui.module_shop_tags.binding.error." + error, error);
            rc = ShopTheme.red();
        } else if (ClientBindingState.updated() > 0 || ClientBindingState.failed() > 0) {
            text = tr("gui.module_shop_tags.binding.result", ClientBindingState.updated(), ClientBindingState.failed());
            rc = ClientBindingState.failed() > 0 ? ShopTheme.gold() : ShopTheme.green();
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
        if (this.lockField == null) {
            return;
        }
        long revision = ClientBindingState.revision();
        List<String> selected = model.selectedList();
        String entry = selected.size() == 1 ? selected.get(0) : null;
        boolean sameEntry = entry == null ? this.syncedBindingEntry == null : entry.equals(this.syncedBindingEntry);
        if (revision == this.syncedBindingRevision && sameEntry) {
            return;
        }
        this.syncedBindingRevision = revision;
        this.syncedBindingEntry = entry;
        if (entry == null || !entry.equals(ClientBindingState.entryId())) {
            return;
        }
        ConditionNode node = ConditionCodec.parse(ClientBindingState.condition());
        Set<TagKey> simple = simpleTags(node);
        this.bindTags.clear();
        if (node == null) {
            this.bindAdvanced = false;
        } else if (simple != null) {
            this.bindTags.addAll(simple);
            this.bindAdvanced = false;
        } else {
            this.bindAdvanced = true;
        }
        this.bindTagScroll = 0;
        this.lockField.setValue(ClientBindingState.lockReason());
        this.bindStrategy = DisplayStrategy.byKeyOr(ClientBindingState.strategy(), DisplayStrategy.DEFAULT);
    }

    /** 勾选的标签 → 条件树 JSON；全部勾选表示 AND，空集合表示无绑定。 */
    private String bindCondition() {
        if (this.bindTags.isEmpty()) {
            return "";
        }
        List<ConditionNode> children = new ArrayList<>();
        for (TagKey key : this.bindTags) {
            children.add(new TagNode(key));
        }
        ConditionNode node = children.size() == 1 ? children.get(0) : new AndNode(children);
        return ConditionCodec.write(node);
    }

    /** 仅当条件是「单个标签」或「AND 标签」时返回勾选集合；含 OR/NOT 返回 null（高级条件）。 */
    private static Set<TagKey> simpleTags(ConditionNode node) {
        LinkedHashSet<TagKey> out = new LinkedHashSet<>();
        return collectSimple(node, out) ? out : null;
    }

    private static boolean collectSimple(ConditionNode node, Set<TagKey> out) {
        if (node instanceof TagNode tag) {
            out.add(tag.key());
            return true;
        }
        if (node instanceof AndNode and) {
            if (and.children().isEmpty()) {
                return false;
            }
            for (ConditionNode child : and.children()) {
                if (!collectSimple(child, out)) {
                    return false;
                }
            }
            return true;
        }
        return false;
    }

    private boolean bindClick(AddonFrame f) {
        for (int i = 0; i < this.strategyBtns.size(); i++) {
            if (hit(f, this.strategyBtns.get(i))) {
                this.bindStrategy = DisplayStrategy.values()[i];
                return true;
            }
        }
        for (float[] rect : this.bindTagRects) {
            if (hit(f, rect)) {
                int index = (int) rect[4];
                List<ClientTagPanelState.TagRow> tags = ClientTagPanelState.tags();
                if (index >= 0 && index < tags.size()) {
                    ClientTagPanelState.TagRow tag = tags.get(index);
                    TagKey key = TagKey.parse(tag.key());
                    if (key != null && tag.enabled()) {
                        if (!this.bindTags.remove(key)) {
                            this.bindTags.add(key);
                        }
                        this.bindAdvanced = false;
                    }
                }
                return true;
            }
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
                        bindCondition(),
                        this.bindStrategy.key(),
                        this.lockField == null ? "" : this.lockField.value());
            }
            return true;
        }
        return false;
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

    /** 商品 ID → 图标；解析失败返回空栈，只显示文字。 */
    private ItemStack iconFor(String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return ItemStack.EMPTY;
        }
        return this.iconCache.computeIfAbsent(itemId, id -> {
            ResourceLocation location = ResourceLocation.tryParse(id);
            if (location == null) {
                return ItemStack.EMPTY;
            }
            var item = BuiltInRegistries.ITEM.get(location);
            return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
        });
    }

    private static boolean hit(AddonFrame f, float[] rect) {
        return hit(f, rect[0], rect[1], rect[2], rect[3]);
    }

    private static boolean hit(AddonFrame f, float x, float y, float w, float h) {
        return f.mouseX() >= x && f.mouseX() < x + w && f.mouseY() >= y && f.mouseY() < y + h;
    }

    /** 顶部分段/操作按钮：选中用主色，未选中用带描边的幽灵样式，避免浅色皮肤上“看不见按钮”。 */
    private static void choiceButton(Canvas c, AddonFrame f, String label, boolean selected,
                                     float x, float y, float w, float h) {
        if (selected) {
            V2.button(c, label, V2.Btn.PRIMARY, x, y, w, h, hit(f, x, y, w, h) ? 1.0F : 0.0F);
            Draw.stroke(c, x, y, w, h, V2.R, 1.0F, ShopTheme.borderDim());
        } else {
            ghostButton(c, f, label, x, y, w, h);
        }
    }

    private static void ghostButton(Canvas c, AddonFrame f, String label,
                                    float x, float y, float w, float h) {
        boolean hover = hit(f, x, y, w, h);
        V2.button(c, label, V2.Btn.GHOST, x, y, w, h, hover ? 1.0F : 0.0F);
        Draw.stroke(c, x, y, w, h, V2.R, 1.0F, hover ? ShopTheme.accent() : ShopTheme.border());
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
                    this.listScroll = 0;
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
            this.listScroll = 0;
            return true;
        }
        if (hit(f, this.btnPrev)) {
            this.listScroll = Math.max(0, this.listScroll - this.listRows);
            return true;
        }
        if (hit(f, this.btnNext)) {
            int max = Math.max(0, visibleRows().size() - this.listRows);
            this.listScroll = Math.min(max, this.listScroll + this.listRows);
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
        if (this.panelTab == 1 && bindClick(f)) {
            return true;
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
        if (mouseX >= this.listX && mouseX < this.listX + this.listW
                && mouseY >= this.listY && mouseY < this.listY + this.listH) {
            int max = Math.max(0, visibleRows().size() - this.listRows);
            this.listScroll = Math.max(0, Math.min(max,
                    this.listScroll - (int) Math.signum(scrollY) * SCROLL_ROWS));
            return true;
        }
        if (this.panelTab == 1 && mouseX >= this.bindListX && mouseX < this.bindListX + this.bindListW
                && mouseY >= this.bindListY && mouseY < this.bindListY + this.bindListH) {
            int visibleBind = Math.max(1, (int) (this.bindListH / TAG_ROW));
            int maxBind = Math.max(0, ClientTagPanelState.tags().size() - visibleBind);
            this.bindTagScroll = Math.max(0, Math.min(maxBind,
                    this.bindTagScroll - (int) Math.signum(scrollY) * 2));
            return true;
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