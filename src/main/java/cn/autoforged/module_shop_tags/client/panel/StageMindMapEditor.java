package cn.autoforged.module_shop_tags.client.panel;

import cn.autoforged.module_shop.api.client.AddonFrame;
import cn.autoforged.module_shop.api.client.AddonPageHost;
import cn.autoforged.module_shop.api.client.ShopTheme;
import cn.autoforged.module_shop.client.ui.render.Draw;
import cn.autoforged.module_shop.client.ui.render.Text;
import cn.autoforged.module_shop.client.ui.v2.V2;
import cn.autoforged.module_shop.client.ui.widget.SkiaTextField;
import cn.autoforged.module_shop_tags.client.ClientDimensionState;
import cn.autoforged.module_shop_tags.client.ClientTagPanelState;
import cn.autoforged.module_shop_tags.client.DimensionClient;
import cn.autoforged.module_shop_tags.client.TagPanelClient;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import io.github.humbleui.skija.Canvas;
import io.github.humbleui.types.Rect;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.network.chat.Component;

/**
 * 标签阶段思维导图编辑器。
 *
 * <p>左侧为根，子阶段向右展开；拖动节点到另一个节点可改父级，空白拖动平移，滚轮围绕鼠标缩放。
 * 右键节点可把已有标签按子级/同级/父级插入；右下角「添加标签」按选中节点添加子阶段。
 * 时间轴结构会把第一个子节点留在主线上，其余子节点作为侧枝叠在主线上方。
 * 服务端仍是唯一事实来源：保存只发请求，收到回推配置后才落草稿。</p>
 */
public final class StageMindMapEditor {

    private static final float NODE_W = 156.0F;
    private static final float NODE_H = 48.0F;
    private static final float GAP_X = 70.0F;
    private static final float GAP_Y = 14.0F;
    private static final float ROW_H = 22.0F;
    private static final float MIN_ZOOM = 0.35F;
    private static final float MAX_ZOOM = 2.5F;
    private static final float DROP_SNAP = 34.0F;
    private static final int HISTORY_LIMIT = 64;
    private static final Layout[] LAYOUTS = {
            Layout.MIND_MAP, Layout.ORG_CHART, Layout.TIMELINE, Layout.TREE, Layout.BRACKET
    };

    private enum Layout {
        MIND_MAP, ORG_CHART, TIMELINE, TREE, BRACKET
    }

    /** 右键新增标签时相对于被点击节点的位置。 */
    private enum Relation {
        CHILD, SIBLING, PARENT
    }

    private record Snapshot(List<TagKey> order, Map<TagKey, TagKey> parents, TagKey selected) {
    }

    private AddonPageHost host;
    private SkiaTextField searchField;
    private SkiaTextField findField;
    private final Deque<Snapshot> undoStack = new ArrayDeque<>();
    private final Deque<Snapshot> redoStack = new ArrayDeque<>();
    private final List<TagKey> findKeys = new ArrayList<>();
    private final List<float[]> findRects = new ArrayList<>();
    private boolean findOpen;
    private boolean replacePicking;
    private TagKey replaceSource;
    private int findScroll;
    private String lastFindQuery = "";
    private float findX;
    private float findY;
    private float findW;
    private float findH;
    private float findListTop;
    private float findListBottom;
    private float[] findReplaceRect = new float[4];
    private float[] findCloseRect = new float[4];
    private final List<TagKey> order = new ArrayList<>();
    private final Map<TagKey, TagKey> parents = new LinkedHashMap<>();
    private final Map<TagKey, float[]> positions = new LinkedHashMap<>();
    private final Map<TagKey, Float> heights = new HashMap<>();
    private final Map<TagKey, Float> widths = new HashMap<>();
    private final List<TagKey> pickerKeys = new ArrayList<>();
    private final List<float[]> pickerRects = new ArrayList<>();
    private final List<TagKey> timelineSpine = new ArrayList<>();
    private final Map<TagKey, TagKey> timelineAnchors = new LinkedHashMap<>();
    private final List<float[]> contextRects = new ArrayList<>();
    private TagKey selected;
    private TagKey dragKey;
    private TagKey dropTarget;
    private boolean dragging;
    private boolean panning;
    private boolean pickerOpen;
    private boolean structureOpen;
    private boolean contextOpen;
    private TagKey contextKey;
    private TagKey pendingAnchor;
    private Relation pendingRelation = Relation.CHILD;
    private String pickerTitleKey = "gui.module_shop_tags.stage.picker_title";
    private float contextX;
    private float contextY;
    private boolean pendingSave;
    private boolean dirty;
    private boolean fitPending = true;
    private float zoom = 1.0F;
    private float panX;
    private float panY;
    private float dragStartX;
    private float dragStartY;
    private float lastX;
    private float lastY;
    private int pickerScroll;
    private String lastPickerQuery = "";
    private float canvasX;
    private float canvasY;
    private float canvasW;
    private float canvasH;
    private float worldW;
    private float worldH;
    private float[] findRect = new float[4];
    private float[] undoRect = new float[4];
    private float[] redoRect = new float[4];
    private float[] fitRect = new float[4];
    private float[] rootRect = new float[4];
    private float[] deleteRect = new float[4];
    private float[] structureRect = new float[4];
    private float[] addRect = new float[4];
    private Layout layoutMode = Layout.TIMELINE;
    private final List<float[]> structureRects = new ArrayList<>();
    private float[] pickerCloseRect = new float[4];
    private float pickerX;
    private float pickerY;
    private float pickerW;
    private float pickerH;
    private float listTop;
    private float listBottom;
    private long loadedRevision = -1L;

    public void init(AddonPageHost host) {
        this.host = host;
        this.searchField = new SkiaTextField(host.screen(), host.font(), 64)
                .placeholder(tr("gui.module_shop_tags.stage.search"))
                .clearable(true)
                .fontSize(V2.FS_S);
        this.searchField.visible(false);
        this.searchField.editBox().setVisible(false);
        this.findField = new SkiaTextField(host.screen(), host.font(), 64)
                .placeholder(tr("gui.module_shop_tags.stage.find_hint"))
                .clearable(true)
                .fontSize(V2.FS_S);
        this.findField.visible(false);
        this.findField.editBox().setVisible(false);
        host.registerInput(this.searchField.editBox());
        host.registerInput(this.findField.editBox());
    }

    public void render(Canvas c, AddonFrame f) {
        sync();
        this.canvasX = f.x();
        this.canvasY = f.y() + V2.CTRL + 8.0F;
        this.canvasW = f.w();
        this.canvasH = Math.max(80.0F, f.h() - (V2.CTRL + 8.0F) - 24.0F);
        layout();
        if (this.fitPending && this.canvasW > 20.0F) {
            fit();
            this.fitPending = false;
        }
        Draw.fill(c, f.x(), f.y(), f.w(), f.h(), 8.0F, ShopTheme.card());
        Draw.stroke(c, f.x(), f.y(), f.w(), f.h(), 8.0F, 1.0F, ShopTheme.border());
        drawToolbar(c, f);
        int clip = c.save();
        c.clipRect(Rect.makeXYWH(this.canvasX, this.canvasY, this.canvasW, this.canvasH));
        drawGraph(c);
        c.restoreToCount(clip);
        drawAddButton(c, f);
        String status = statusText();
        String zoomText = tr("gui.module_shop_tags.stage.zoom", Math.round(this.zoom * 100.0F));
        V2.foot(c, f.x() + 6.0F, f.y() + f.h() - 2.0F, f.w() - 130.0F, status, zoomText);
        if (this.findOpen) {
            drawFindPanel(c, f);
        } else {
            this.findField.visible(false);
            this.findField.editBox().setVisible(false);
        }
        if (this.pickerOpen) {
            drawPicker(c, f);
        } else {
            this.searchField.visible(false);
            this.searchField.editBox().setVisible(false);
        }
        if (this.structureOpen) {
            drawStructureMenu(c, f);
        }
        if (this.contextOpen) {
            drawContextMenu(c, f);
        }
    }

    private void drawToolbar(Canvas c, AddonFrame f) {
        float x = this.canvasX + 6.0F;
        float y = f.y() + 6.0F;

        String find = tr("gui.module_shop_tags.stage.find_replace");
        float findW = Math.max(78.0F, V2.buttonWidth(find) + 14.0F);
        this.findRect = new float[]{x, y, findW, V2.CTRL};
        V2.button(c, find, this.findOpen ? V2.Btn.PRIMARY : V2.Btn.NORMAL, x, y, findW, V2.CTRL,
                hover(f, x, y, findW) ? 1.0F : 0.0F);
        x += findW + 6.0F;

        float undoW = 24.0F;
        this.undoRect = new float[]{x, y, undoW, V2.CTRL};
        V2.button(c, "", this.undoStack.isEmpty() ? V2.Btn.DISABLED : V2.Btn.NORMAL, x, y, undoW, V2.CTRL,
                !this.undoStack.isEmpty() && hover(f, x, y, undoW) ? 1.0F : 0.0F);
        drawHistoryIcon(c, x + undoW / 2.0F, y + V2.CTRL / 2.0F, undoW, true,
                this.undoStack.isEmpty() ? ShopTheme.text3() : ShopTheme.text());
        x += undoW + 4.0F;

        float redoW = 24.0F;
        this.redoRect = new float[]{x, y, redoW, V2.CTRL};
        V2.button(c, "", this.redoStack.isEmpty() ? V2.Btn.DISABLED : V2.Btn.NORMAL, x, y, redoW, V2.CTRL,
                !this.redoStack.isEmpty() && hover(f, x, y, redoW) ? 1.0F : 0.0F);
        drawHistoryIcon(c, x + redoW / 2.0F, y + V2.CTRL / 2.0F, redoW, false,
                this.redoStack.isEmpty() ? ShopTheme.text3() : ShopTheme.text());
        x += redoW + 10.0F;

        String fit = tr("gui.module_shop_tags.stage.fit");
        float fitW = Math.max(48.0F, V2.buttonWidth(fit) + 12.0F);
        this.fitRect = new float[]{x, y, fitW, V2.CTRL};
        V2.button(c, fit, V2.Btn.NORMAL, x, y, fitW, V2.CTRL, hover(f, x, y, fitW) ? 1.0F : 0.0F);
        x += fitW + 6.0F;

        String root = tr("gui.module_shop_tags.stage.root");
        float rootW = Math.max(54.0F, V2.buttonWidth(root) + 12.0F);
        this.rootRect = new float[]{x, y, rootW, V2.CTRL};
        V2.button(c, root, this.selected == null ? V2.Btn.NORMAL : V2.Btn.NORMAL, x, y, rootW, V2.CTRL,
                hover(f, x, y, rootW) ? 1.0F : 0.0F);
        x += rootW + 6.0F;

        String delete = tr("gui.module_shop_tags.stage.delete");
        float deleteW = Math.max(58.0F, V2.buttonWidth(delete) + 12.0F);
        this.deleteRect = new float[]{x, y, deleteW, V2.CTRL};
        V2.button(c, delete, V2.Btn.DANGER, x, y, deleteW, V2.CTRL, hover(f, x, y, deleteW) ? 1.0F : 0.0F);
        x += deleteW + 10.0F;

        String structure = tr("gui.module_shop_tags.stage.structure") + " ▾";
        float structureW = Math.max(62.0F, V2.buttonWidth(structure) + 16.0F);
        this.structureRect = new float[]{x, y, structureW, V2.CTRL};
        V2.button(c, structure, this.structureOpen ? V2.Btn.PRIMARY : V2.Btn.NORMAL, x, y, structureW, V2.CTRL,
                hover(f, x, y, structureW) ? 1.0F : 0.0F);

        if (this.selected != null) {
            float selectedW = this.canvasW * 0.36F;
            V2.text(c, tr("gui.module_shop_tags.stage.selected", displayName(this.selected)), V2.FS_XS,
                    ShopTheme.text2(), this.canvasX + this.canvasW - selectedW - 8.0F, y + V2.CTRL / 2,
                    selectedW, Text.Align.RIGHT);
        }
    }

    /** 画撤销/重做箭头：撤销向左回弯，重做镜像向右回弯。 */
    private void drawHistoryIcon(Canvas c, float cx, float cy, float box, boolean undo, int color) {
        float s = Math.min(box, V2.CTRL) * 0.52F;
        float left = cx - s;
        float right = cx + s;
        float top = cy - s * 0.72F;
        float bottom = cy + s * 0.72F;
        if (undo) {
            // 左向箭头头部
            Draw.line(c, left, cy, left + s * 0.46F, top, 1.6F, color);
            Draw.line(c, left, cy, left + s * 0.46F, bottom, 1.6F, color);
            // 上横线 + 右侧回弯
            Draw.line(c, left + s * 0.34F, cy, right - s * 0.30F, cy, 1.6F, color);
            Draw.line(c, right - s * 0.30F, cy, right, cy + s * 0.34F, 1.6F, color);
            Draw.line(c, right, cy + s * 0.34F, right - s * 0.24F, cy + s * 0.62F, 1.6F, color);
            Draw.line(c, right - s * 0.24F, cy + s * 0.62F, cx - s * 0.10F, cy + s * 0.62F, 1.6F, color);
        } else {
            Draw.line(c, right, cy, right - s * 0.46F, top, 1.6F, color);
            Draw.line(c, right, cy, right - s * 0.46F, bottom, 1.6F, color);
            Draw.line(c, right - s * 0.34F, cy, left + s * 0.30F, cy, 1.6F, color);
            Draw.line(c, left + s * 0.30F, cy, left, cy + s * 0.34F, 1.6F, color);
            Draw.line(c, left, cy + s * 0.34F, left + s * 0.24F, cy + s * 0.62F, 1.6F, color);
            Draw.line(c, left + s * 0.24F, cy + s * 0.62F, cx + s * 0.10F, cy + s * 0.62F, 1.6F, color);
        }
    }

    /** 查找替换浮层：搜索标签并定位节点；替换时选另一个标签替换当前节点。 */
    private void drawFindPanel(Canvas c, AddonFrame f) {
        if (!this.findOpen) {
            return;
        }
        this.findW = Math.min(320.0F, this.canvasW - 16.0F);
        this.findH = Math.min(236.0F, this.canvasH - 16.0F);
        this.findX = this.canvasX + 8.0F;
        this.findY = this.canvasY + 8.0F;
        Draw.fill(c, this.findX, this.findY, this.findW, this.findH, 7.0F, ShopTheme.card());
        Draw.stroke(c, this.findX, this.findY, this.findW, this.findH, 7.0F, 1.2F, ShopTheme.border());
        V2.text(c, tr("gui.module_shop_tags.stage.find_replace"), V2.FS_S, ShopTheme.text(),
                this.findX + 10.0F, this.findY + 12.0F, this.findW - 50.0F, Text.Align.LEFT);
        float closeW = 18.0F;
        this.findCloseRect = new float[]{this.findX + this.findW - closeW - 8.0F, this.findY + 5.0F,
                closeW, V2.CTRL};
        V2.button(c, "✕", V2.Btn.NORMAL, this.findCloseRect[0], this.findCloseRect[1], closeW, V2.CTRL,
                hover(f, this.findCloseRect[0], this.findCloseRect[1], closeW) ? 1.0F : 0.0F);
        this.findField.visible(true);
        this.findField.editBox().setVisible(true);
        this.findField.bounds(this.findX + 8.0F, this.findY + 24.0F, this.findW - 16.0F, V2.CTRL)
                .render(c, f.mouseX(), f.mouseY(), f.dtMs());
        String query = this.findField.value();
        if (!query.equals(this.lastFindQuery)) {
            this.lastFindQuery = query;
            this.findScroll = 0;
        }
        this.findListTop = this.findY + 24.0F + V2.CTRL + 6.0F;
        this.findListBottom = this.findY + this.findH - 30.0F;
        List<TagKey> all = candidateKeys(query);
        int rows = Math.max(1, (int) ((this.findListBottom - this.findListTop) / ROW_H));
        this.findScroll = Math.max(0, Math.min(this.findScroll, Math.max(0, all.size() - rows)));
        this.findRects.clear();
        this.findKeys.clear();
        for (int i = 0; i < rows; i++) {
            int index = this.findScroll + i;
            if (index >= all.size()) {
                break;
            }
            TagKey key = all.get(index);
            this.findKeys.add(key);
            float rowY = this.findListTop + i * ROW_H;
            float[] rect = {this.findX + 4.0F, rowY, this.findW - 8.0F, ROW_H};
            this.findRects.add(rect);
            if (hover(f, rect[0], rect[1], rect[2], ROW_H)) {
                Draw.fill(c, rect[0], rect[1], rect[2], ROW_H, 4.0F, ShopTheme.rowHover());
            }
            boolean active = key.equals(this.selected);
            V2.text(c, displayName(key), V2.FS_S, active ? ShopTheme.accent() : ShopTheme.text(),
                    rect[0] + 6.0F, rowY + 8.0F, rect[2] - 12.0F, Text.Align.LEFT);
            V2.text(c, key.id(), V2.FS_XS, ShopTheme.text3(), rect[0] + 6.0F, rowY + 17.0F,
                    rect[2] - 12.0F, Text.Align.LEFT);
        }
        if (all.isEmpty()) {
            V2.empty(c, tr("gui.module_shop_tags.stage.find_empty"), this.findX, this.findListTop,
                    this.findW, this.findListBottom - this.findListTop);
        }
        this.findReplaceRect = new float[]{this.findX + 8.0F, this.findY + this.findH - 26.0F,
                this.findW - 16.0F, V2.CTRL};
        V2.button(c, tr("gui.module_shop_tags.stage.replace"), this.selected == null ? V2.Btn.DISABLED : V2.Btn.NORMAL,
                this.findReplaceRect[0], this.findReplaceRect[1], this.findReplaceRect[2], V2.CTRL,
                this.selected != null && hover(f, this.findReplaceRect[0], this.findReplaceRect[1],
                        this.findReplaceRect[2]) ? 1.0F : 0.0F);
    }

    private void openFind() {
        closePicker();
        this.contextOpen = false;
        this.structureOpen = false;
        this.findOpen = true;
        DimensionClient.requestConfig();
        TagPanelClient.requestSnapshot();
        this.findField.setValue("");
        this.findField.visible(true);
        this.findField.editBox().setVisible(true);
        this.findField.focus();
        this.findScroll = 0;
        this.lastFindQuery = "";
    }

    private void closeFind() {
        this.findOpen = false;
        this.replacePicking = false;
        this.replaceSource = null;
        this.findField.blur();
        this.findField.visible(false);
        this.findField.editBox().setVisible(false);
    }

    private void openReplacePicker() {
        if (this.selected == null || !this.order.contains(this.selected)) {
            return;
        }
        this.contextOpen = false;
        this.structureOpen = false;
        this.findField.blur();
        this.replacePicking = true;
        this.replaceSource = this.selected;
        this.pendingAnchor = null;
        this.pickerTitleKey = "gui.module_shop_tags.stage.picker.replace";
        this.pickerOpen = true;
        DimensionClient.requestConfig();
        TagPanelClient.requestSnapshot();
        this.searchField.setValue("");
        this.searchField.visible(true);
        this.searchField.editBox().setVisible(true);
        this.searchField.focus();
        this.pickerScroll = 0;
        this.lastPickerQuery = "";
    }

    private void centerOn(TagKey key) {
        float[] position = this.positions.get(key);
        if (position == null) {
            return;
        }
        this.panX = this.canvasX + this.canvasW / 2.0F - (position[0] + NODE_W / 2.0F) * this.zoom;
        this.panY = this.canvasY + this.canvasH / 2.0F - (position[1] + NODE_H / 2.0F) * this.zoom;
        this.fitPending = false;
    }

    /** 展开式结构面板：选择后立即切换布局并重新适应视图。 */
    private void drawStructureMenu(Canvas c, AddonFrame f) {
        this.structureRects.clear();
        float width = 194.0F;
        float rowH = 24.0F;
        float pad = 6.0F;
        float x = this.structureRect[0];
        float y = this.structureRect[1] + V2.CTRL + 4.0F;
        float height = LAYOUTS.length * rowH + pad * 2.0F;
        if (x + width > f.x() + f.w() - 8.0F) {
            x = f.x() + f.w() - width - 8.0F;
        }
        if (y + height > this.canvasY + this.canvasH) {
            y = this.structureRect[1] - height - 4.0F;
        }
        Draw.fill(c, x, y, width, height, 7.0F, ShopTheme.card());
        Draw.stroke(c, x, y, width, height, 7.0F, 1.0F, ShopTheme.border());
        for (int i = 0; i < LAYOUTS.length; i++) {
            Layout mode = LAYOUTS[i];
            float rowY = y + pad + i * rowH;
            float[] rect = {x + 3.0F, rowY, width - 6.0F, rowH};
            this.structureRects.add(rect);
            boolean active = mode == this.layoutMode;
            if (active) {
                Draw.fill(c, rect[0], rect[1], rect[2], rowH, 4.0F, ShopTheme.accentTint());
            } else if (hover(f, rect[0], rect[1], rect[2], rowH)) {
                Draw.fill(c, rect[0], rect[1], rect[2], rowH, 4.0F, ShopTheme.rowHover());
            }
            drawLayoutIcon(c, rect[0] + 7.0F, rowY + 4.0F, mode, active ? ShopTheme.accent() : ShopTheme.text3());
            V2.text(c, layoutLabel(mode), V2.FS_S, active ? ShopTheme.accent() : ShopTheme.text(),
                    rect[0] + 38.0F, rowY + rowH / 2.0F, width - 50.0F, Text.Align.LEFT);
            if (active) {
                Draw.fill(c, x + width - 12.0F, rowY + rowH / 2.0F - 1.5F, 6.0F, 3.0F, 1.5F, ShopTheme.accent());
            }
        }
    }

    /** 右键节点后的“新增标签”小窗：按子级/同级/父级插入。 */
    private void drawContextMenu(Canvas c, AddonFrame f) {
        if (!this.contextOpen || this.contextKey == null) {
            return;
        }
        float width = 186.0F;
        float rowH = 24.0F;
        float headerH = 20.0F;
        float pad = 6.0F;
        float height = headerH + 3.0F * rowH + pad * 2.0F;
        float x = Math.max(this.canvasX + 4.0F,
                Math.min(this.contextX, this.canvasX + this.canvasW - width - 4.0F));
        float y = Math.max(this.canvasY + 4.0F,
                Math.min(this.contextY, this.canvasY + this.canvasH - height - 4.0F));
        this.contextX = x;
        this.contextY = y;
        Draw.fill(c, x, y, width, height, 7.0F, ShopTheme.card());
        Draw.stroke(c, x, y, width, height, 7.0F, 1.2F, ShopTheme.border());
        V2.text(c, tr("gui.module_shop_tags.stage.context_title"), V2.FS_S, ShopTheme.text2(),
                x + 10.0F, y + pad + 10.0F, width - 20.0F, Text.Align.LEFT);
        this.contextRects.clear();
        Relation[] relations = {Relation.CHILD, Relation.SIBLING, Relation.PARENT};
        for (int i = 0; i < relations.length; i++) {
            Relation relation = relations[i];
            float rowY = y + pad + headerH + i * rowH;
            float[] rect = {x + 3.0F, rowY, width - 6.0F, rowH};
            this.contextRects.add(rect);
            if (hover(f, rect[0], rect[1], rect[2], rowH)) {
                Draw.fill(c, rect[0], rect[1], rect[2], rowH, 4.0F, ShopTheme.rowHover());
            }
            V2.text(c, relationLabel(relation), V2.FS_S, ShopTheme.text(), rect[0] + 10.0F,
                    rowY + rowH / 2.0F, width - 86.0F, Text.Align.LEFT);
            V2.text(c, relationShortcut(relation), V2.FS_XS, ShopTheme.text3(),
                    rect[0] + width - 82.0F, rowY + rowH / 2.0F, 66.0F, Text.Align.RIGHT);
        }
    }

    private static String relationLabel(Relation relation) {
        return switch (relation) {
            case CHILD -> tr("gui.module_shop_tags.stage.context_child");
            case SIBLING -> tr("gui.module_shop_tags.stage.context_sibling");
            case PARENT -> tr("gui.module_shop_tags.stage.context_parent");
        };
    }

    private static String relationShortcut(Relation relation) {
        return switch (relation) {
            case CHILD -> "Tab";
            case SIBLING -> "Enter";
            case PARENT -> "Shift+Tab";
        };
    }

    private static String relationPickerTitle(Relation relation) {
        return switch (relation) {
            case CHILD -> "gui.module_shop_tags.stage.picker.child";
            case SIBLING -> "gui.module_shop_tags.stage.picker.sibling";
            case PARENT -> "gui.module_shop_tags.stage.picker.parent";
        };
    }

    private static void drawLayoutIcon(Canvas c, float x, float y, Layout mode, int color) {
        switch (mode) {
            case MIND_MAP -> {
                node(c, x, y + 6.0F, color);
                node(c, x + 18.0F, y + 1.0F, color);
                node(c, x + 18.0F, y + 11.0F, color);
                Draw.line(c, x + 6.0F, y + 8.0F, x + 12.0F, y + 8.0F, 1.0F, color);
                Draw.line(c, x + 12.0F, y + 3.0F, x + 12.0F, y + 13.0F, 1.0F, color);
                Draw.line(c, x + 12.0F, y + 3.0F, x + 18.0F, y + 3.0F, 1.0F, color);
                Draw.line(c, x + 12.0F, y + 13.0F, x + 18.0F, y + 13.0F, 1.0F, color);
            }
            case ORG_CHART -> {
                node(c, x + 9.0F, y + 1.0F, color);
                node(c, x + 2.0F, y + 11.0F, color);
                node(c, x + 18.0F, y + 11.0F, color);
                Draw.line(c, x + 12.0F, y + 5.0F, x + 12.0F, y + 8.0F, 1.0F, color);
                Draw.line(c, x + 5.0F, y + 8.0F, x + 21.0F, y + 8.0F, 1.0F, color);
                Draw.line(c, x + 5.0F, y + 8.0F, x + 5.0F, y + 11.0F, 1.0F, color);
                Draw.line(c, x + 21.0F, y + 8.0F, x + 21.0F, y + 11.0F, 1.0F, color);
            }
            case TIMELINE -> {
                node(c, x, y + 6.0F, color);
                node(c, x + 9.0F, y + 6.0F, color);
                node(c, x + 18.0F, y + 6.0F, color);
                Draw.line(c, x + 5.0F, y + 8.0F, x + 9.0F, y + 8.0F, 1.0F, color);
                Draw.line(c, x + 14.0F, y + 8.0F, x + 18.0F, y + 8.0F, 1.0F, color);
            }
            case TREE -> {
                node(c, x + 9.0F, y + 1.0F, color);
                node(c, x + 1.0F, y + 11.0F, color);
                node(c, x + 9.0F, y + 11.0F, color);
                node(c, x + 17.0F, y + 11.0F, color);
                Draw.line(c, x + 12.0F, y + 5.0F, x + 12.0F, y + 8.0F, 1.0F, color);
                Draw.line(c, x + 4.0F, y + 8.0F, x + 20.0F, y + 8.0F, 1.0F, color);
                Draw.line(c, x + 4.0F, y + 8.0F, x + 4.0F, y + 11.0F, 1.0F, color);
                Draw.line(c, x + 12.0F, y + 8.0F, x + 12.0F, y + 11.0F, 1.0F, color);
                Draw.line(c, x + 20.0F, y + 8.0F, x + 20.0F, y + 11.0F, 1.0F, color);
            }
            case BRACKET -> {
                node(c, x, y + 6.0F, color);
                node(c, x + 18.0F, y + 1.0F, color);
                node(c, x + 18.0F, y + 11.0F, color);
                Draw.line(c, x + 6.0F, y + 8.0F, x + 13.0F, y + 8.0F, 1.0F, color);
                Draw.line(c, x + 13.0F, y + 3.0F, x + 13.0F, y + 13.0F, 1.0F, color);
                Draw.line(c, x + 13.0F, y + 3.0F, x + 18.0F, y + 3.0F, 1.0F, color);
                Draw.line(c, x + 13.0F, y + 13.0F, x + 18.0F, y + 13.0F, 1.0F, color);
            }
            default -> {
            }
        }
    }

    private static void node(Canvas c, float x, float y, int color) {
        Draw.fill(c, x, y, 6.0F, 4.0F, 1.0F, color);
    }

    private static String layoutLabel(Layout mode) {
        return switch (mode) {
            case MIND_MAP -> tr("gui.module_shop_tags.stage.layout.mind");
            case ORG_CHART -> tr("gui.module_shop_tags.stage.layout.org");
            case TIMELINE -> tr("gui.module_shop_tags.stage.layout.timeline");
            case TREE -> tr("gui.module_shop_tags.stage.layout.tree");
            case BRACKET -> tr("gui.module_shop_tags.stage.layout.bracket");
        };
    }

    private void drawGraph(Canvas c) {
        if (this.order.isEmpty()) {
            V2.empty(c, tr("gui.module_shop_tags.stage.empty"), this.canvasX, this.canvasY + 24.0F,
                    this.canvasW, Math.max(40.0F, this.canvasH - 24.0F));
            return;
        }
        c.save();
        c.translate(this.panX, this.panY);
        c.scale(this.zoom, this.zoom);
        if (this.layoutMode == Layout.TIMELINE) {
            drawTimelineEdges(c);
        } else {
            for (TagKey key : this.order) {
                TagKey parent = this.parents.get(key);
                if (parent != null && this.positions.containsKey(parent)) {
                    drawEdge(c, parent, key);
                }
            }
        }
        for (TagKey key : this.order) {
            if (this.dragging && key.equals(this.dragKey)) {
                continue;
            }
            float[] position = this.positions.get(key);
            if (position != null) {
                drawNode(c, key, position[0], position[1]);
            }
        }
        c.restore();
        drawDropHint(c);
        if (this.dragging && this.dragKey != null) {
            drawNode(c, this.dragKey, this.lastX - NODE_W / 2.0F, this.lastY - NODE_H / 2.0F);
        }
    }

    /** 拖动靠近可落点时的虚线提示：从被拖节点指向目标节点，并虚框标出目标。 */
    private void drawDropHint(Canvas c) {
        if (!this.dragging || this.dragKey == null || this.dropTarget == null) {
            return;
        }
        float[] position = this.positions.get(this.dropTarget);
        if (position == null) {
            return;
        }
        float tx = this.panX + position[0] * this.zoom;
        float ty = this.panY + position[1] * this.zoom;
        float tw = NODE_W * this.zoom;
        float th = NODE_H * this.zoom;
        float cx = tx + tw / 2.0F;
        float cy = ty + th / 2.0F;
        int accent = ShopTheme.accent();
        drawDashedLine(c, this.lastX, this.lastY, cx, cy, 1.4F, accent, 6.0F, 4.0F);
        drawDashedRect(c, tx - 3.0F, ty - 3.0F, tw + 6.0F, th + 6.0F, 1.4F, accent, 6.0F, 4.0F);
    }

    private static void drawDashedRect(Canvas c, float x, float y, float w, float h, float width, int color,
            float dash, float gap) {
        drawDashedLine(c, x, y, x + w, y, width, color, dash, gap);
        drawDashedLine(c, x + w, y, x + w, y + h, width, color, dash, gap);
        drawDashedLine(c, x + w, y + h, x, y + h, width, color, dash, gap);
        drawDashedLine(c, x, y + h, x, y, width, color, dash, gap);
    }

    private static void drawDashedLine(Canvas c, float x1, float y1, float x2, float y2, float width, int color,
            float dash, float gap) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float length = (float) Math.sqrt(dx * dx + dy * dy);
        if (length <= 0.0F) {
            return;
        }
        float ux = dx / length;
        float uy = dy / length;
        for (float at = 0.0F; at < length; at += dash + gap) {
            float end = Math.min(length, at + dash);
            Draw.line(c, x1 + ux * at, y1 + uy * at, x1 + ux * end, y1 + uy * end, width, color);
        }
    }

    private void drawEdge(Canvas c, TagKey parent, TagKey child) {
        float[] from = this.positions.get(parent);
        float[] to = this.positions.get(child);
        if (from == null || to == null) {
            return;
        }
        boolean onPath = isOnPath(parent) && isOnPath(child);
        int color = onPath ? ShopTheme.accent() : ShopTheme.borderDim();
        float width = onPath ? 1.8F : 1.1F;
        if (this.layoutMode == Layout.ORG_CHART || this.layoutMode == Layout.TREE) {
            float x1 = from[0] + NODE_W / 2.0F;
            float y1 = from[1] + NODE_H;
            float x2 = to[0] + NODE_W / 2.0F;
            float y2 = to[1];
            float midY = (y1 + y2) / 2.0F;
            Draw.line(c, x1, y1, x1, midY, width, color);
            Draw.line(c, x1, midY, x2, midY, width, color);
            Draw.line(c, x2, midY, x2, y2, width, color);
            return;
        }
        float x1 = from[0] + NODE_W;
        float y1 = from[1] + NODE_H / 2.0F;
        float x2 = to[0];
        float y2 = to[1] + NODE_H / 2.0F;
        float mid = this.layoutMode == Layout.BRACKET ? x1 + 14.0F : (x1 + x2) / 2.0F;
        Draw.line(c, x1, y1, mid, y1, width, color);
        Draw.line(c, mid, y1, mid, y2, width, color);
        Draw.line(c, mid, y2, x2, y2, width, color);
    }

    private void drawTimelineEdges(Canvas c) {
        if (this.timelineSpine.isEmpty()) {
            for (int i = 1; i < this.order.size(); i++) {
                drawTimelineEdge(c, this.order.get(i - 1), this.order.get(i));
            }
            return;
        }
        for (int i = 1; i < this.timelineSpine.size(); i++) {
            drawTimelineEdge(c, this.timelineSpine.get(i - 1), this.timelineSpine.get(i));
        }
        for (Map.Entry<TagKey, TagKey> entry : this.timelineAnchors.entrySet()) {
            drawTimelineBranch(c, entry.getValue(), entry.getKey());
        }
    }

    /** 侧枝：从主线节点顶部引一条竖线，再横向接入分支卡片。 */
    private void drawTimelineBranch(Canvas c, TagKey anchor, TagKey branch) {
        float[] from = this.positions.get(anchor);
        float[] to = this.positions.get(branch);
        if (from == null || to == null) {
            return;
        }
        boolean active = isOnPath(anchor) || isOnPath(branch);
        int color = active ? ShopTheme.accent() : ShopTheme.borderDim();
        float width = active ? 1.8F : 1.1F;
        float startX = from[0] + NODE_W / 2.0F;
        float startY = from[1];
        float trunkX = to[0] - 10.0F;
        float endY = to[1] + NODE_H / 2.0F;
        Draw.line(c, startX, startY, trunkX, startY, width, color);
        Draw.line(c, trunkX, startY, trunkX, endY, width, color);
        Draw.line(c, trunkX, endY, to[0], endY, width, color);
        Draw.fill(c, to[0] - 3.0F, endY - 1.5F, 3.0F, 3.0F, 1.0F, color);
    }

    private void drawTimelineEdge(Canvas c, TagKey previous, TagKey next) {
        float[] from = this.positions.get(previous);
        float[] to = this.positions.get(next);
        if (from == null || to == null) {
            return;
        }
        boolean active = previous.equals(this.selected) || next.equals(this.selected);
        int color = active ? ShopTheme.accent() : ShopTheme.borderDim();
        float width = active ? 1.8F : 1.1F;
        float y = from[1] + NODE_H / 2.0F;
        Draw.line(c, from[0] + NODE_W, y, to[0], y, width, color);
        Draw.fill(c, to[0] - 3.0F, y - 1.5F, 3.0F, 3.0F, 1.0F, color);
    }

    private void drawNode(Canvas c, TagKey key, float x, float y) {
        boolean isSelected = key.equals(this.selected);
        boolean onPath = isOnPath(key);
        int fill = isSelected ? ShopTheme.accentTint() : ShopTheme.card();
        Draw.fill(c, x, y, NODE_W, NODE_H, 6.0F, fill);
        Draw.stroke(c, x, y, NODE_W, NODE_H, 6.0F, isSelected ? 1.6F : 1.0F,
                isSelected ? ShopTheme.accent() : onPath ? ShopTheme.accentTint() : ShopTheme.border());
        V2.text(c, sourceLabel(key.source()), V2.FS_XS, isSelected ? ShopTheme.accent() : ShopTheme.text3(),
                x + 8.0F, y + 12.0F, NODE_W - 16.0F, Text.Align.LEFT);
        String name = ellipsis(displayName(key), NODE_W - 16.0F, V2.FS_S);
        V2.text(c, name, V2.FS_S, ShopTheme.text(), x + 8.0F, y + 26.0F, NODE_W - 16.0F, Text.Align.LEFT);
        if (!name.equals(key.rawId())) {
            V2.text(c, ellipsis(key.id(), NODE_W - 16.0F, V2.FS_XS), V2.FS_XS, ShopTheme.text3(),
                    x + 8.0F, y + 39.0F, NODE_W - 16.0F, Text.Align.LEFT);
        }
    }

    private void drawAddButton(Canvas c, AddonFrame f) {
        String label = tr("gui.module_shop_tags.stage.add");
        float width = Math.max(92.0F, V2.buttonWidth(label) + 18.0F);
        float x = this.canvasX + this.canvasW - width - 8.0F;
        float y = this.canvasY + this.canvasH - V2.CTRL - 8.0F;
        this.addRect = new float[]{x, y, width, V2.CTRL};
        V2.button(c, label, V2.Btn.PRIMARY, x, y, width, V2.CTRL, hover(f, x, y, width) ? 1.0F : 0.0F);
    }

    private void drawPicker(Canvas c, AddonFrame f) {
        String query = this.searchField.value();
        if (!query.equals(this.lastPickerQuery)) {
            this.lastPickerQuery = query;
            this.pickerScroll = 0;
        }
        this.pickerW = Math.min(316.0F, this.canvasW - 20.0F);
        this.pickerH = Math.min(226.0F, this.canvasH - 16.0F);
        this.pickerX = this.canvasX + this.canvasW - this.pickerW - 8.0F;
        this.pickerY = this.canvasY + 8.0F;
        Draw.fill(c, this.pickerX, this.pickerY, this.pickerW, this.pickerH, 7.0F, ShopTheme.card());
        Draw.stroke(c, this.pickerX, this.pickerY, this.pickerW, this.pickerH, 7.0F, 1.2F, ShopTheme.border());
        V2.text(c, Component.translatable(this.pickerTitleKey).getString(), V2.FS_S, ShopTheme.text(),
                this.pickerX + 10.0F, this.pickerY + 12.0F, this.pickerW - 50.0F, Text.Align.LEFT);
        float closeW = 18.0F;
        this.pickerCloseRect = new float[]{this.pickerX + this.pickerW - closeW - 8.0F, this.pickerY + 5.0F,
                closeW, V2.CTRL};
        V2.button(c, "✕", V2.Btn.NORMAL, this.pickerCloseRect[0], this.pickerCloseRect[1], closeW, V2.CTRL,
                hover(f, this.pickerCloseRect[0], this.pickerCloseRect[1], closeW) ? 1.0F : 0.0F);
        this.searchField.visible(true);
        this.searchField.editBox().setVisible(true);
        this.searchField.bounds(this.pickerX + 8.0F, this.pickerY + 24.0F, this.pickerW - 16.0F, V2.CTRL)
                .render(c, f.mouseX(), f.mouseY(), f.dtMs());
        this.listTop = this.pickerY + 24.0F + V2.CTRL + 6.0F;
        this.listBottom = this.pickerY + this.pickerH - 8.0F;
        this.pickerRects.clear();
        this.pickerKeys.clear();
        List<TagKey> all = candidateKeys(query);
        int rows = Math.max(1, (int) ((this.listBottom - this.listTop) / ROW_H));
        this.pickerScroll = Math.max(0, Math.min(this.pickerScroll, Math.max(0, all.size() - rows)));
        for (int i = 0; i < rows; i++) {
            int index = this.pickerScroll + i;
            if (index >= all.size()) {
                break;
            }
            TagKey key = all.get(index);
            this.pickerKeys.add(key);
            float rowY = this.listTop + i * ROW_H;
            float[] rect = {this.pickerX + 4.0F, rowY, this.pickerW - 8.0F, ROW_H};
            this.pickerRects.add(rect);
            boolean hovered = hover(f, rect[0], rect[1], rect[2], ROW_H);
            if (hovered) {
                Draw.fill(c, rect[0], rect[1], rect[2], ROW_H, 4.0F, ShopTheme.rowHover());
            }
            String name = displayName(key);
            V2.text(c, name, V2.FS_S, ShopTheme.text(), rect[0] + 6.0F, rowY + 8.0F,
                    rect[2] - 54.0F, Text.Align.LEFT);
            V2.text(c, key.id(), V2.FS_XS, ShopTheme.text3(), rect[0] + 6.0F, rowY + 17.0F,
                    rect[2] - 54.0F, Text.Align.LEFT);
            boolean added = this.order.contains(key);
            V2.text(c, added ? tr("gui.module_shop_tags.stage.added")
                            : tr("gui.module_shop_tags.stage.choose"),
                    V2.FS_XS, added ? ShopTheme.text3() : ShopTheme.accent(),
                    rect[0] + rect[2] - 48.0F, rowY + 12.0F, 44.0F, Text.Align.RIGHT);
        }
        if (all.isEmpty()) {
            V2.empty(c, tr("gui.module_shop_tags.stage.no_match"), this.pickerX, this.listTop,
                    this.pickerW, this.listBottom - this.listTop);
        }
        if (all.size() > rows) {
            float trackH = this.listBottom - this.listTop;
            float thumbH = Math.max(18.0F, trackH * rows / all.size());
            float thumbY = this.listTop + (trackH - thumbH) * this.pickerScroll
                    / Math.max(1, all.size() - rows);
            Draw.fill(c, this.pickerX + this.pickerW - 4.0F, thumbY, 2.0F, thumbH, 1.0F, ShopTheme.accent());
        }
    }

    private List<TagKey> candidateKeys(String query) {
        LinkedHashSet<TagKey> keys = new LinkedHashSet<>(this.order);
        for (String raw : ClientDimensionState.availableTags()) {
            TagKey key = TagKey.parse(raw);
            if (key != null) {
                keys.add(key);
            }
        }
        for (ClientTagPanelState.TagRow row : ClientTagPanelState.tags()) {
            TagKey key = TagKey.parse(row.key());
            if (key != null) {
                keys.add(key);
            }
        }
        String needle = query == null ? "" : query.trim().toLowerCase(java.util.Locale.ROOT);
        List<TagKey> out = new ArrayList<>();
        for (TagKey key : keys) {
            if (this.replacePicking && !key.equals(this.replaceSource) && this.order.contains(key)) {
                continue;
            }
            if (needle.isEmpty() || displayName(key).toLowerCase(java.util.Locale.ROOT).contains(needle)
                    || key.id().toLowerCase(java.util.Locale.ROOT).contains(needle)) {
                out.add(key);
            }
        }
        out.sort(Comparator.comparing((TagKey key) -> !"stage".equals(key.source()))
                .thenComparing(TagKey::id));
        return out;
    }

    private void layout() {
        this.positions.clear();
        this.heights.clear();
        this.widths.clear();
        this.timelineSpine.clear();
        this.timelineAnchors.clear();
        if (this.order.isEmpty()) {
            this.worldW = 0.0F;
            this.worldH = 0.0F;
            return;
        }
        switch (this.layoutMode) {
            case ORG_CHART -> layoutVertical(22.0F);
            case TREE -> layoutVertical(9.0F);
            case TIMELINE -> layoutTimeline();
            default -> layoutHorizontal(this.layoutMode == Layout.BRACKET ? 34.0F : GAP_X);
        }
    }

    private List<TagKey> roots() {
        List<TagKey> roots = new ArrayList<>();
        for (TagKey key : this.order) {
            TagKey parent = this.parents.get(key);
            if (parent == null || !this.order.contains(parent) || parent.equals(key)) {
                roots.add(key);
            }
        }
        if (roots.isEmpty()) {
            roots.add(this.order.get(0));
        }
        return roots;
    }

    private void layoutHorizontal(float gapX) {
        Set<TagKey> placed = new HashSet<>();
        float top = 0.0F;
        for (TagKey root : roots()) {
            float height = height(root, new HashSet<>(), GAP_Y);
            place(root, 0, top, placed, gapX, GAP_Y);
            top += height + GAP_Y;
        }
        for (TagKey key : this.order) {
            if (!placed.contains(key)) {
                place(key, 0, top, placed, gapX, GAP_Y);
                top += NODE_H + GAP_Y;
            }
        }
        measure();
    }

    private float height(TagKey key, Set<TagKey> visiting, float gapY) {
        Float cached = this.heights.get(key);
        if (cached != null) {
            return cached;
        }
        if (!visiting.add(key)) {
            return NODE_H;
        }
        List<TagKey> children = childrenOf(key);
        float total = 0.0F;
        for (TagKey child : children) {
            total += height(child, visiting, gapY);
        }
        if (!children.isEmpty()) {
            total += gapY * (children.size() - 1);
        }
        float result = Math.max(NODE_H, total);
        visiting.remove(key);
        this.heights.put(key, result);
        return result;
    }

    private void place(TagKey key, int depth, float top, Set<TagKey> placed, float gapX, float gapY) {
        if (!placed.add(key)) {
            return;
        }
        float total = height(key, new HashSet<>(), gapY);
        float y = top + (total - NODE_H) / 2.0F;
        this.positions.put(key, new float[]{depth * (NODE_W + gapX), y});
        List<TagKey> children = childrenOf(key);
        float childTop = top;
        for (TagKey child : children) {
            place(child, depth + 1, childTop, placed, gapX, gapY);
            childTop += height(child, new HashSet<>(), gapY) + gapY;
        }
    }

    private void layoutVertical(float gapY) {
        Set<TagKey> placed = new HashSet<>();
        float left = 0.0F;
        for (TagKey root : roots()) {
            float width = width(root, new HashSet<>());
            placeVertical(root, 0, left, placed, gapY);
            left += width + GAP_X;
        }
        for (TagKey key : this.order) {
            if (!placed.contains(key)) {
                placeVertical(key, 0, left, placed, gapY);
                left += NODE_W + GAP_X;
            }
        }
        measure();
    }

    private float width(TagKey key, Set<TagKey> visiting) {
        Float cached = this.widths.get(key);
        if (cached != null) {
            return cached;
        }
        if (!visiting.add(key)) {
            return NODE_W;
        }
        List<TagKey> children = childrenOf(key);
        float total = 0.0F;
        for (TagKey child : children) {
            total += width(child, visiting);
        }
        if (!children.isEmpty()) {
            total += GAP_X * (children.size() - 1);
        }
        float result = Math.max(NODE_W, total);
        visiting.remove(key);
        this.widths.put(key, result);
        return result;
    }

    private void placeVertical(TagKey key, int depth, float left, Set<TagKey> placed, float gapY) {
        if (!placed.add(key)) {
            return;
        }
        float total = width(key, new HashSet<>());
        float x = left + (total - NODE_W) / 2.0F;
        this.positions.put(key, new float[]{x, depth * (NODE_H + gapY)});
        List<TagKey> children = childrenOf(key);
        float childLeft = left;
        for (TagKey child : children) {
            placeVertical(child, depth + 1, childLeft, placed, gapY);
            childLeft += width(child, new HashSet<>()) + GAP_X;
        }
    }

    /**
     * 时间轴：第一个根沿“每个节点第一个子节点”走出一条主线，其余子节点作为侧枝
     * 叠在主线上方（类似“第二阶段上面挂 AP/AD，右边继续第三阶段”）。
     */
    private void layoutTimeline() {
        this.timelineSpine.clear();
        this.timelineAnchors.clear();
        if (this.order.isEmpty()) {
            this.worldW = 0.0F;
            this.worldH = 0.0F;
            return;
        }
        List<TagKey> rootKeys = roots();
        if (rootKeys.size() > 1) {
            // 多个互不相连的根保持原来的横排，避免把别的根误挂成侧枝。
            float x = 0.0F;
            for (TagKey key : this.order) {
                this.positions.put(key, new float[]{x, 0.0F});
                x += NODE_W + 36.0F;
            }
            this.worldW = Math.max(0.0F, x - 36.0F);
            this.worldH = NODE_H;
            return;
        }
        TagKey current = rootKeys.get(0);
        Set<TagKey> seen = new HashSet<>();
        while (current != null && seen.add(current)) {
            this.timelineSpine.add(current);
            List<TagKey> children = childrenOf(current);
            current = children.isEmpty() ? null : primaryChild(children);
        }
        Set<TagKey> spineSet = new HashSet<>(this.timelineSpine);
        float x = 0.0F;
        for (TagKey key : this.timelineSpine) {
            this.positions.put(key, new float[]{x, 0.0F});
            x += NODE_W + 36.0F;
        }
        Map<TagKey, List<TagKey>> groups = new LinkedHashMap<>();
        for (TagKey key : this.order) {
            if (spineSet.contains(key)) {
                continue;
            }
            TagKey anchor = null;
            TagKey walk = this.parents.get(key);
            Set<TagKey> guard = new HashSet<>();
            while (walk != null && guard.add(walk)) {
                if (spineSet.contains(walk)) {
                    anchor = walk;
                    break;
                }
                walk = this.parents.get(walk);
            }
            if (anchor == null) {
                anchor = this.timelineSpine.get(0);
            }
            groups.computeIfAbsent(anchor, ignored -> new ArrayList<>()).add(key);
        }
        int row = 1;
        for (Map.Entry<TagKey, List<TagKey>> entry : groups.entrySet()) {
            float[] anchorPos = this.positions.get(entry.getKey());
            float branchX = anchorPos[0] + NODE_W * 0.55F;
            for (TagKey branch : entry.getValue()) {
                this.positions.put(branch, new float[]{branchX, -row * (NODE_H + GAP_Y)});
                this.timelineAnchors.put(branch, entry.getKey());
                row++;
            }
        }
        float minY = 0.0F;
        for (float[] position : this.positions.values()) {
            minY = Math.min(minY, position[1]);
        }
        if (minY < 0.0F) {
            for (float[] position : this.positions.values()) {
                position[1] -= minY;
            }
        }
        measure();
    }

    /** 主线优先走真正的阶段标签；职业/权限等分支作为侧枝，避免后加的分支顶掉主线。 */
    private static TagKey primaryChild(List<TagKey> children) {
        for (TagKey child : children) {
            if ("stage".equals(child.source())) {
                return child;
            }
        }
        return children.get(0);
    }

    private void measure() {
        float maxX = 0.0F;
        float maxY = 0.0F;
        for (float[] position : this.positions.values()) {
            maxX = Math.max(maxX, position[0] + NODE_W);
            maxY = Math.max(maxY, position[1] + NODE_H);
        }
        this.worldW = maxX;
        this.worldH = maxY;
    }

    private List<TagKey> childrenOf(TagKey key) {
        List<TagKey> out = new ArrayList<>();
        int index = this.order.indexOf(key);
        for (TagKey candidate : this.order) {
            if (key.equals(this.parents.get(candidate))) {
                out.add(candidate);
            }
        }
        out.sort(Comparator.comparingInt(this.order::indexOf));
        return out;
    }

    private void fit() {
        if (this.worldW <= 0.0F || this.worldH <= 0.0F) {
            return;
        }
        float usableW = Math.max(40.0F, this.canvasW - 40.0F);
        float usableH = Math.max(40.0F, this.canvasH - 40.0F);
        this.zoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, Math.min(usableW / this.worldW, usableH / this.worldH)));
        this.panX = this.canvasX + (this.canvasW - this.worldW * this.zoom) / 2.0F;
        this.panY = this.canvasY + (this.canvasH - this.worldH * this.zoom) / 2.0F;
    }

    public boolean mouseClicked(AddonFrame f, double mouseX, double mouseY, int button) {
        if (button == 1) {
            if (this.findOpen) {
                closeFind();
            }
            return rightClick(mouseX, mouseY);
        }
        if (button != 0) {
            return false;
        }
        sync();
        if (this.contextOpen) {
            TagKey anchor = this.contextKey;
            Relation[] relations = {Relation.CHILD, Relation.SIBLING, Relation.PARENT};
            for (int i = 0; i < this.contextRects.size() && i < relations.length; i++) {
                if (hits(mouseX, mouseY, this.contextRects.get(i))) {
                    this.contextOpen = false;
                    openPickerFor(anchor, relations[i]);
                    return true;
                }
            }
            this.contextOpen = false;
            return true;
        }
        if (this.pickerOpen) {
            if (this.searchField.mouseClicked(mouseX, mouseY, button)) {
                return true;
            }
            if (hits(mouseX, mouseY, this.pickerCloseRect)) {
                closePicker();
                return true;
            }
            for (int i = 0; i < this.pickerRects.size(); i++) {
                if (hits(mouseX, mouseY, this.pickerRects.get(i))) {
                    TagKey key = this.pickerKeys.get(i);
                    if (this.order.contains(key)) {
                        this.selected = key;
                        closePicker();
                    } else {
                        addKey(key);
                    }
                    return true;
                }
            }
            if (mouseX >= this.pickerX && mouseX < this.pickerX + this.pickerW
                    && mouseY >= this.pickerY && mouseY < this.pickerY + this.pickerH) {
                return true;
            }
            closePicker();
            return true;
        }
        if (this.structureOpen) {
            for (int i = 0; i < this.structureRects.size() && i < LAYOUTS.length; i++) {
                if (hits(mouseX, mouseY, this.structureRects.get(i))) {
                    this.layoutMode = LAYOUTS[i];
                    this.structureOpen = false;
                    this.fitPending = true;
                    return true;
                }
            }
            this.structureOpen = false;
            return true;
        }
        if (this.findOpen) {
            if (this.findField.mouseClicked(mouseX, mouseY, button)) {
                return true;
            }
            if (hits(mouseX, mouseY, this.findCloseRect)) {
                closeFind();
                return true;
            }
            for (int i = 0; i < this.findRects.size(); i++) {
                if (hits(mouseX, mouseY, this.findRects.get(i))) {
                    this.selected = this.findKeys.get(i);
                    centerOn(this.selected);
                    return true;
                }
            }
            if (this.selected != null && hits(mouseX, mouseY, this.findReplaceRect)) {
                openReplacePicker();
                return true;
            }
            if (mouseX >= this.findX && mouseX < this.findX + this.findW
                    && mouseY >= this.findY && mouseY < this.findY + this.findH) {
                return true;
            }
            if (hits(mouseX, mouseY, this.findRect)) {
                closeFind();
                return true;
            }
            closeFind();
        }
        if (hits(mouseX, mouseY, this.findRect)) {
            openFind();
            return true;
        }
        if (hits(mouseX, mouseY, this.undoRect)) {
            undo();
            return true;
        }
        if (hits(mouseX, mouseY, this.redoRect)) {
            redo();
            return true;
        }
        if (hits(mouseX, mouseY, this.structureRect)) {
            closeFind();
            this.structureOpen = true;
            closePicker();
            return true;
        }
        if (hits(mouseX, mouseY, this.fitRect)) {
            fit();
            this.fitPending = false;
            return true;
        }
        if (hits(mouseX, mouseY, this.rootRect)) {
            makeRoot();
            return true;
        }
        if (hits(mouseX, mouseY, this.deleteRect)) {
            deleteSelected();
            return true;
        }
        if (hits(mouseX, mouseY, this.addRect)) {
            openPickerFor(this.selected, Relation.CHILD);
            return true;
        }
        if (!inCanvas(mouseX, mouseY)) {
            return false;
        }
        TagKey hit = nodeAt(mouseX, mouseY);
        if (hit != null) {
            this.selected = hit;
            this.dragKey = hit;
            this.dropTarget = null;
            this.dragStartX = (float) mouseX;
            this.dragStartY = (float) mouseY;
            this.lastX = (float) mouseX;
            this.lastY = (float) mouseY;
            this.dragging = false;
            this.panning = false;
            return true;
        }
        this.selected = null;
        this.panning = true;
        this.dropTarget = null;
        this.lastX = (float) mouseX;
        this.lastY = (float) mouseY;
        return true;
    }

    /** 右键节点打开新增菜单；右键空白只收起菜单，不改变选择。 */
    private boolean rightClick(double mouseX, double mouseY) {
        if (this.pickerOpen) {
            closePicker();
            return true;
        }
        if (this.structureOpen) {
            this.structureOpen = false;
            return true;
        }
        this.contextOpen = false;
        if (!inCanvas(mouseX, mouseY)) {
            return false;
        }
        TagKey hit = nodeAt(mouseX, mouseY);
        if (hit == null) {
            return true;
        }
        this.selected = hit;
        this.contextKey = hit;
        this.contextX = (float) mouseX;
        this.contextY = (float) mouseY;
        this.contextOpen = true;
        return true;
    }

    public boolean mouseDragged(AddonFrame f, double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (this.panning) {
            this.panX += (float) mouseX - this.lastX;
            this.panY += (float) mouseY - this.lastY;
            this.lastX = (float) mouseX;
            this.lastY = (float) mouseY;
            this.fitPending = false;
            return true;
        }
        if (this.dragKey != null) {
            if (Math.abs(mouseX - this.dragStartX) + Math.abs(mouseY - this.dragStartY) > 3.0F) {
                this.dragging = true;
            }
            this.lastX = (float) mouseX;
            this.lastY = (float) mouseY;
            this.dropTarget = dropCandidate();
            return true;
        }
        return false;
    }

    /** 鼠标停在某个节点附近时把它作为落点；不允许落到自己或自己的后代上。 */
    private TagKey dropCandidate() {
        if (!this.dragging || this.dragKey == null) {
            return null;
        }
        float worldX = (this.lastX - this.panX) / this.zoom;
        float worldY = (this.lastY - this.panY) / this.zoom;
        float pad = 14.0F;
        TagKey best = null;
        float bestDistance = DROP_SNAP / Math.max(MIN_ZOOM, this.zoom);
        for (TagKey key : this.order) {
            if (key.equals(this.dragKey) || isDescendant(key, this.dragKey)) {
                continue;
            }
            float[] position = this.positions.get(key);
            if (position == null) {
                continue;
            }
            float dx = 0.0F;
            if (worldX < position[0] - pad) {
                dx = position[0] - pad - worldX;
            } else if (worldX > position[0] + NODE_W + pad) {
                dx = worldX - (position[0] + NODE_W + pad);
            }
            float dy = 0.0F;
            if (worldY < position[1] - pad) {
                dy = position[1] - pad - worldY;
            } else if (worldY > position[1] + NODE_H + pad) {
                dy = worldY - (position[1] + NODE_H + pad);
            }
            float distance = (float) Math.sqrt(dx * dx + dy * dy);
            if (distance <= bestDistance) {
                bestDistance = distance;
                best = key;
            }
        }
        return best;
    }

    public boolean mouseReleased(AddonFrame f, double mouseX, double mouseY, int button) {
        if (this.dragKey != null) {
            TagKey moving = this.dragKey;
            if (this.dragging) {
                TagKey target = this.dropTarget != null ? this.dropTarget : nodeAt(mouseX, mouseY);
                if (target != null) {
                    reparent(moving, target);
                }
            }
            this.dragKey = null;
            this.dropTarget = null;
            this.dragging = false;
            this.panning = false;
            return true;
        }
        this.panning = false;
        return false;
    }

    public boolean mouseScrolled(AddonFrame f, double mouseX, double mouseY, double scrollY) {
        if (this.contextOpen) {
            this.contextOpen = false;
            return true;
        }
        if (this.pickerOpen) {
            if (mouseX >= this.pickerX && mouseX < this.pickerX + this.pickerW
                    && mouseY >= this.listTop && mouseY < this.listBottom) {
                int rows = Math.max(1, (int) ((this.listBottom - this.listTop) / ROW_H));
                int total = candidateKeys(this.searchField.value()).size();
                this.pickerScroll = Math.max(0, Math.min(this.pickerScroll - (int) Math.signum(scrollY) * 2,
                        Math.max(0, total - rows)));
                return true;
            }
            return false;
        }
        if (this.structureOpen) {
            return true;
        }
        if (this.findOpen) {
            if (mouseX >= this.findX && mouseX < this.findX + this.findW
                    && mouseY >= this.findListTop && mouseY < this.findListBottom) {
                int rows = Math.max(1, (int) ((this.findListBottom - this.findListTop) / ROW_H));
                int total = candidateKeys(this.findField.value()).size();
                this.findScroll = Math.max(0, Math.min(this.findScroll - (int) Math.signum(scrollY) * 2,
                        Math.max(0, total - rows)));
                return true;
            }
            if (mouseX >= this.findX && mouseX < this.findX + this.findW
                    && mouseY >= this.findY && mouseY < this.findY + this.findH) {
                return true;
            }
        }
        if (!inCanvas(mouseX, mouseY)) {
            return false;
        }
        float old = this.zoom;
        float factor = scrollY > 0 ? 1.12F : 0.89F;
        this.zoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, this.zoom * factor));
        if (this.zoom != old) {
            this.panX = (float) mouseX - ((float) mouseX - this.panX) * (this.zoom / old);
            this.panY = (float) mouseY - ((float) mouseY - this.panY) * (this.zoom / old);
            this.fitPending = false;
        }
        return true;
    }

    public void clickedOutside() {
        closePicker();
        closeFind();
        this.structureOpen = false;
        this.contextOpen = false;
        this.panning = false;
        this.dragKey = null;
        this.dropTarget = null;
        this.dragging = false;
    }

    public void cancelInput() {
        closePicker();
        closeFind();
        this.structureOpen = false;
        this.contextOpen = false;
        this.searchField.blur();
        this.dropTarget = null;
        this.dragKey = null;
        this.dragging = false;
    }

    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.contextOpen) {
            if (keyCode == 256) {
                this.contextOpen = false;
                return true;
            }
            return false;
        }
        if (this.structureOpen) {
            if (keyCode == 256) {
                this.structureOpen = false;
                return true;
            }
            return false;
        }
        if (this.pickerOpen) {
            if (keyCode == 256) {
                closePicker();
                return true;
            }
            return false;
        }
        if (this.findOpen) {
            if (keyCode == 256) {
                closeFind();
                return true;
            }
            if (this.findField.isFocused()) {
                return false;
            }
        }
        if ((modifiers & 2) != 0 && !isInputFocused()) {
            if (keyCode == 90) {
                undo();
                return true;
            }
            if (keyCode == 89) {
                redo();
                return true;
            }
        }
        if ((keyCode == 258 || keyCode == 257) && this.selected != null) {
            Relation relation = keyCode == 257 ? Relation.SIBLING
                    : ((modifiers & 1) != 0 ? Relation.PARENT : Relation.CHILD);
            openPickerFor(this.selected, relation);
            return true;
        }
        if (keyCode == 261 && this.selected != null) {
            deleteSelected();
            return true;
        }
        return false;
    }

    public void hideInputs() {
        closePicker();
        closeFind();
        this.structureOpen = false;
        this.contextOpen = false;
        this.searchField.visible(false);
        this.searchField.editBox().setVisible(false);
    }

    public boolean isInputFocused() {
        return (this.searchField != null && this.searchField.isFocused())
                || (this.findField != null && this.findField.isFocused());
    }

    public boolean isDirty() {
        return this.dirty;
    }

    private void sync() {
        long revision = ClientDimensionState.revision();
        if (revision == this.loadedRevision) {
            return;
        }
        this.loadedRevision = revision;
        if (this.pendingSave) {
            this.pendingSave = false;
            if (!ClientDimensionState.error().isEmpty()) {
                this.dirty = true;
                return;
            }
            this.dirty = false;
        }
        if (this.dirty) {
            return;
        }
        loadFromState();
    }

    private void loadFromState() {
        this.order.clear();
        this.parents.clear();
        for (String raw : ClientDimensionState.order()) {
            TagKey key = TagKey.parse(raw);
            if (key != null && !this.order.contains(key)) {
                this.order.add(key);
            }
        }
        if (ClientDimensionState.tree()) {
            for (Map.Entry<String, String> entry : ClientDimensionState.parents().entrySet()) {
                TagKey child = TagKey.parse(entry.getKey());
                TagKey parent = TagKey.parse(entry.getValue());
                if (child != null && parent != null && !child.equals(parent)
                        && this.order.contains(child) && this.order.contains(parent)) {
                    this.parents.put(child, parent);
                }
            }
        } else {
            // 旧线性配置在界面上呈现为一条链，保存后自然转成树。
            for (int i = 1; i < this.order.size(); i++) {
                this.parents.put(this.order.get(i), this.order.get(i - 1));
            }
        }
        this.selected = this.order.isEmpty() ? null : this.order.get(0);
        this.undoStack.clear();
        this.redoStack.clear();
        this.dirty = false;
        this.fitPending = true;
    }

    private Snapshot snapshot() {
        return new Snapshot(new ArrayList<>(this.order), new LinkedHashMap<>(this.parents), this.selected);
    }

    private void pushUndo() {
        while (this.undoStack.size() >= HISTORY_LIMIT) {
            this.undoStack.removeLast();
        }
        this.undoStack.push(snapshot());
        this.redoStack.clear();
    }

    private void restore(Snapshot snapshot) {
        this.order.clear();
        this.order.addAll(snapshot.order());
        this.parents.clear();
        this.parents.putAll(snapshot.parents());
        this.selected = snapshot.selected() != null && this.order.contains(snapshot.selected())
                ? snapshot.selected() : (this.order.isEmpty() ? null : this.order.get(0));
        this.dirty = true;
        this.fitPending = true;
    }

    private void undo() {
        if (this.pendingSave || this.undoStack.isEmpty()) {
            return;
        }
        this.redoStack.push(snapshot());
        restore(this.undoStack.pop());
    }

    private void redo() {
        if (this.pendingSave || this.redoStack.isEmpty()) {
            return;
        }
        this.undoStack.push(snapshot());
        restore(this.redoStack.pop());
    }

    public void save() {
        if (this.pendingSave) {
            return;
        }
        this.pendingSave = true;
        this.dirty = false;
        DimensionClient.save(orderIds(), parentIds(), true, ClientDimensionState.professions());
    }

    private List<String> orderIds() {
        List<String> out = new ArrayList<>();
        for (TagKey key : flatten()) {
            out.add(key.id());
        }
        return out;
    }

    private Map<String, String> parentIds() {
        Map<String, String> out = new LinkedHashMap<>();
        for (TagKey key : flatten()) {
            TagKey parent = this.parents.get(key);
            if (parent != null && this.order.contains(parent) && !parent.equals(key)) {
                out.put(key.id(), parent.id());
            }
        }
        return out;
    }

    /** 按树先序输出，保证父节点总在子节点之前，服务端按列表顺序展示。 */
    private List<TagKey> flatten() {
        List<TagKey> out = new ArrayList<>();
        Set<TagKey> seen = new HashSet<>();
        for (TagKey key : this.order) {
            TagKey parent = this.parents.get(key);
            if (parent == null || !this.order.contains(parent)) {
                visit(key, seen, out);
            }
        }
        for (TagKey key : this.order) {
            visit(key, seen, out);
        }
        return out;
    }

    private void visit(TagKey key, Set<TagKey> seen, List<TagKey> out) {
        if (!seen.add(key)) {
            return;
        }
        out.add(key);
        for (TagKey child : childrenOf(key)) {
            visit(child, seen, out);
        }
    }

    private void addKey(TagKey key) {
        if (this.replacePicking) {
            TagKey source = this.replaceSource;
            closePicker();
            replaceNode(source, key);
            return;
        }
        TagKey anchor = this.pendingAnchor;
        Relation relation = this.pendingRelation;
        if (this.order.contains(key)) {
            this.selected = key;
            closePicker();
            return;
        }
        pushUndo();
        this.order.add(key);
        boolean linked = false;
        if (anchor != null && this.order.contains(anchor) && !anchor.equals(key)) {
            switch (relation) {
                case CHILD -> {
                    this.parents.put(key, anchor);
                    linked = true;
                }
                case SIBLING -> {
                    TagKey parent = this.parents.get(anchor);
                    if (parent != null && this.order.contains(parent) && !parent.equals(key)) {
                        this.parents.put(key, parent);
                    } else {
                        this.parents.remove(key);
                    }
                    linked = true;
                }
                case PARENT -> {
                    TagKey grand = this.parents.get(anchor);
                    this.parents.put(anchor, key);
                    if (grand != null && this.order.contains(grand) && !grand.equals(key)) {
                        this.parents.put(key, grand);
                    } else {
                        this.parents.remove(key);
                    }
                    linked = true;
                }
            }
        }
        if (!linked) {
            this.parents.remove(key);
        }
        this.selected = key;
        this.dirty = true;
        this.fitPending = true;
        closePicker();
    }

    private void reparent(TagKey moving, TagKey target) {
        if (moving == null || target == null || moving.equals(target) || isDescendant(target, moving)) {
            return;
        }
        if (target.equals(this.parents.get(moving))) {
            return;
        }
        pushUndo();
        this.parents.put(moving, target);
        this.selected = moving;
        this.dirty = true;
        this.fitPending = true;
    }

    private boolean isDescendant(TagKey candidate, TagKey ancestor) {
        TagKey current = candidate;
        Set<TagKey> seen = new HashSet<>();
        while (current != null && seen.add(current)) {
            if (current.equals(ancestor)) {
                return true;
            }
            current = this.parents.get(current);
        }
        return false;
    }

    private void deleteSelected() {
        if (this.selected == null) {
            return;
        }
        TagKey removing = this.selected;
        TagKey parent = this.parents.get(removing);
        pushUndo();
        for (TagKey child : childrenOf(removing)) {
            if (parent != null && this.order.contains(parent)) {
                this.parents.put(child, parent);
            } else {
                this.parents.remove(child);
            }
        }
        this.order.remove(removing);
        this.parents.remove(removing);
        this.selected = parent != null && this.order.contains(parent) ? parent : null;
        this.dirty = true;
        this.fitPending = true;
    }

    private void makeRoot() {
        if (this.selected == null || !this.parents.containsKey(this.selected)) {
            return;
        }
        pushUndo();
        this.parents.remove(this.selected);
        this.dirty = true;
        this.fitPending = true;
    }

    private void openPickerFor(TagKey anchor, Relation relation) {
        closeFind();
        this.contextOpen = false;
        this.structureOpen = false;
        this.replacePicking = false;
        this.replaceSource = null;
        this.pendingAnchor = anchor != null && this.order.contains(anchor) ? anchor : null;
        this.pendingRelation = relation;
        this.pickerTitleKey = relationPickerTitle(relation);
        this.pickerOpen = true;
        DimensionClient.requestConfig();
        TagPanelClient.requestSnapshot();
        this.searchField.setValue("");
        this.searchField.visible(true);
        this.searchField.editBox().setVisible(true);
        this.searchField.focus();
        this.pickerScroll = 0;
        this.lastPickerQuery = "";
    }

    private void closePicker() {
        this.pickerOpen = false;
        this.replacePicking = false;
        this.replaceSource = null;
        this.pendingAnchor = null;
        this.pendingRelation = Relation.CHILD;
        this.pickerTitleKey = "gui.module_shop_tags.stage.picker_title";
        this.searchField.blur();
        this.searchField.visible(false);
        this.searchField.editBox().setVisible(false);
    }

    private void replaceNode(TagKey source, TagKey replacement) {
        if (source == null || replacement == null || source.equals(replacement)
                || !this.order.contains(source) || this.order.contains(replacement)) {
            return;
        }
        pushUndo();
        int index = this.order.indexOf(source);
        this.order.set(index, replacement);
        TagKey parent = this.parents.remove(source);
        if (parent != null) {
            this.parents.put(replacement, parent);
        }
        for (Map.Entry<TagKey, TagKey> entry : this.parents.entrySet()) {
            if (entry.getValue().equals(source)) {
                entry.setValue(replacement);
            }
        }
        this.selected = replacement;
        this.dirty = true;
        this.fitPending = true;
    }

    private boolean inCanvas(double mouseX, double mouseY) {
        return mouseX >= this.canvasX && mouseX < this.canvasX + this.canvasW
                && mouseY >= this.canvasY && mouseY < this.canvasY + this.canvasH;
    }

    private TagKey nodeAt(double mouseX, double mouseY) {
        float worldX = ((float) mouseX - this.panX) / this.zoom;
        float worldY = ((float) mouseY - this.panY) / this.zoom;
        for (TagKey key : this.order) {
            float[] position = this.positions.get(key);
            if (position != null && worldX >= position[0] && worldX < position[0] + NODE_W
                    && worldY >= position[1] && worldY < position[1] + NODE_H) {
                return key;
            }
        }
        return null;
    }

    private boolean isOnPath(TagKey key) {
        if (this.selected == null) {
            return false;
        }
        TagKey current = this.selected;
        Set<TagKey> seen = new HashSet<>();
        while (current != null && seen.add(current)) {
            if (current.equals(key)) {
                return true;
            }
            current = this.parents.get(current);
        }
        return false;
    }

    private static String ellipsis(String text, float width, float size) {
        if (text == null || V2.width(text, size, false) <= width) {
            return text == null ? "" : text;
        }
        String value = text;
        while (!value.isEmpty() && V2.width(value + "…", size, false) > width) {
            value = value.substring(0, value.length() - 1);
        }
        return value + "…";
    }

    private String displayName(TagKey key) {
        String known = ClientDimensionState.availableTagNames().get(key.id());
        if (known != null && !known.isBlank()) {
            return known;
        }
        for (ClientTagPanelState.TagRow row : ClientTagPanelState.tags()) {
            if (key.id().equals(row.key())) {
                return row.displayName() == null || row.displayName().isBlank() ? key.rawId() : row.displayName();
            }
        }
        return key.rawId();
    }

    private static String sourceLabel(String source) {
        if (source == null || source.isBlank()) {
            return tr("gui.module_shop_tags.editor.source.custom");
        }
        return switch (source) {
            case "stage" -> tr("gui.module_shop_tags.editor.source.stage");
            case "entity_tag" -> tr("gui.module_shop_tags.editor.source.entity_tag");
            case "player_nbt" -> tr("gui.module_shop_tags.editor.source.player_nbt");
            case "item_component" -> tr("gui.module_shop_tags.editor.source.item_component");
            case "permission" -> tr("gui.module_shop_tags.editor.source.permission");
            case "quest" -> tr("gui.module_shop_tags.editor.source.quest");
            case "profession" -> tr("gui.module_shop_tags.editor.source.profession");
            default -> tr("gui.module_shop_tags.editor.source.custom");
        };
    }

    private String statusText() {
        if (this.pendingSave) {
            return tr("gui.module_shop_tags.stage.saving");
        }
        if (this.dirty) {
            return tr("gui.module_shop_tags.stage.dirty");
        }
        String error = ClientDimensionState.error();
        if (!error.isEmpty()) {
            String key = "gui.module_shop_tags.dimension.error." + error;
            String translated = Component.translatable(key).getString();
            return translated.equals(key) ? error : translated;
        }
        return tr("gui.module_shop_tags.stage.saved");
    }

    private static boolean hover(AddonFrame f, float x, float y, float w) {
        return hover(f, x, y, w, V2.CTRL);
    }

    private static boolean hover(AddonFrame f, float x, float y, float w, float h) {
        return f.mouseX() >= x && f.mouseX() < x + w && f.mouseY() >= y && f.mouseY() < y + h;
    }

    private static boolean hits(double mouseX, double mouseY, float[] rect) {
        return mouseX >= rect[0] && mouseX < rect[0] + rect[2]
                && mouseY >= rect[1] && mouseY < rect[1] + rect[3];
    }

    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }
}
