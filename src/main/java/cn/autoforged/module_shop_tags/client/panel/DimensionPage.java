package cn.autoforged.module_shop_tags.client.panel;

import cn.autoforged.module_shop_tags.client.ClientDimensionState;
import cn.autoforged.module_shop_tags.client.DimensionClient;
import cn.autoforged.module_shop_tags.core.batch.ShopScopeRef;
import cn.autoforged.module_shop.api.client.AddonFrame;
import cn.autoforged.module_shop.api.client.AddonPage;
import cn.autoforged.module_shop.api.client.AddonPageHost;
import cn.autoforged.module_shop.client.ui.render.Draw;
import cn.autoforged.module_shop.client.ui.render.Text;
import cn.autoforged.module_shop.client.ui.v2.V2;
import cn.autoforged.module_shop.client.ui.widget.SkiaTextField;
import io.github.humbleui.skija.Canvas;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;

/**
 * 维度配置页（阶段顺序 / 职业映射 / 玩家标签查询）。
 *
 * <p>草稿全部在客户端编辑，点"保存"才提交；服务端校验失败会回 {@code dimension_result}，
 * 页面只显示错误码，不自行猜测配置。查询玩家走权威 {@code forceFresh}，展示的是服务端计算结果。</p>
 */
public final class DimensionPage implements AddonPage {

    private static final int TEXT = 0xFFE6E6E6;
    private static final int TEXT_2 = 0xFF9AA0A6;
    private static final int TEXT_3 = 0xFF6B7280;
    private static final int OK = 0xFF3DD68C;
    private static final int WARN = 0xFFF0A02A;
    private static final int DANGER = 0xFFE5484D;

    private AddonPageHost host;
    private int tab;
    private final List<String> draftOrder = new ArrayList<>();
    private final Map<String, String> draftProfessions = new LinkedHashMap<>();
    private long loadedRevision = -1;
    private float scroll;

    private SkiaTextField stageField;
    private SkiaTextField profIdField;
    private SkiaTextField profNameField;
    private SkiaTextField queryField;
    private SkiaTextField entryField;
    private int testScope;
    private float entryY;
    private float[] scopeRect = new float[4];
    private float[] testRect = new float[4];

    // 每次 render 计算出的命中区域
    private final List<float[]> stageRects = new ArrayList<>();
    private final List<float[]> profRects = new ArrayList<>();
    private final float[][] tabRects = new float[3][];
    private float[] addRect = new float[4];
    private float[] saveRect = new float[4];
    private float[] queryRect = new float[4];
    private float fieldY;
    private float profFieldY;

    @Override
    public void init(AddonPageHost host) {
        this.host = host;
        this.stageField = new SkiaTextField(host.screen(), host.font(), 64)
                .placeholder("stage:iron")
                .clearable(true)
                .fontSize(V2.FS_S);
        this.profIdField = new SkiaTextField(host.screen(), host.font(), 36)
                .placeholder("玩家 UUID")
                .clearable(true)
                .fontSize(V2.FS_S);
        this.profNameField = new SkiaTextField(host.screen(), host.font(), 64)
                .placeholder("职业 ID")
                .clearable(true)
                .fontSize(V2.FS_S);
        this.queryField = new SkiaTextField(host.screen(), host.font(), 32)
                .placeholder("玩家名或 UUID")
                .clearable(true)
                .fontSize(V2.FS_S);
        host.registerInput(this.stageField.editBox());
        host.registerInput(this.profIdField.editBox());
        host.registerInput(this.profNameField.editBox());
        this.entryField = new SkiaTextField(host.screen(), host.font(), 64)
                .placeholder(tr("gui.module_shop_tags.dimension.entry_hint"))
                .clearable(true)
                .fontSize(V2.FS_S);
        host.registerInput(this.queryField.editBox());
        host.registerInput(this.entryField.editBox());
        DimensionClient.requestConfig();
    }

    @Override
    public void render(Canvas c, AddonFrame f) {
        syncDraft();
        float x = f.x();
        float y = f.y();
        float w = f.w();
        float h = Math.max(60.0F, f.barTop() - y);

        V2.bold(c, Component.translatable("gui.module_shop_tags.dimension.title").getString(), V2.FS_T, TEXT,
                x, y + V2.CTRL / 2, w * 0.6F, Text.Align.LEFT);

        String[] tabs = {
                Component.translatable("gui.module_shop_tags.dimension.tab_stage").getString(),
                Component.translatable("gui.module_shop_tags.dimension.tab_profession").getString(),
                Component.translatable("gui.module_shop_tags.dimension.tab_query").getString()
        };
        float tabX = x;
        for (int i = 0; i < tabs.length; i++) {
            float tw = Math.max(64.0F, V2.buttonWidth(tabs[i]) + 16.0F);
            this.tabRects[i] = new float[]{tabX, y + 2, tw, V2.CTRL};
            V2.button(c, tabs[i], i == this.tab ? V2.Btn.PRIMARY : V2.Btn.GHOST, tabX, y + 2, tw, V2.CTRL,
                    hover(f, tabX, y + 2, tw) ? 1.0F : 0.0F);
            tabX += tw + 6;
        }
        if (this.tab < 2) {
            String save = Component.translatable("gui.module_shop_tags.dimension.save").getString();
            float sw = Math.max(56.0F, V2.buttonWidth(save) + 16.0F);
            this.saveRect = new float[]{x + w - sw, y + 2, sw, V2.CTRL};
            V2.button(c, save, V2.Btn.PRIMARY, this.saveRect[0], this.saveRect[1], sw, V2.CTRL,
                    hover(f, this.saveRect[0], this.saveRect[1], sw) ? 1.0F : 0.0F);
        }

        float contentY = y + V2.CTRL + 10;
        float contentH = h - V2.CTRL - 10 - V2.FOOT;
        String error = ClientDimensionState.error();
        if (!error.isEmpty()) {
            V2.text(c, Component.translatable("gui.module_shop_tags.dimension.error." + error).getString(),
                    V2.FS_S, DANGER, x, contentY, w, Text.Align.LEFT);
            contentY += V2.ROW;
            contentH -= V2.ROW;
        }
        switch (this.tab) {
            case 0 -> renderStage(c, f, x, contentY, w, contentH);
            case 1 -> renderProfession(c, f, x, contentY, w, contentH);
            default -> renderQuery(c, f, x, contentY, w, contentH);
        }
    }

    private void renderStage(Canvas c, AddonFrame f, float x, float y, float w, float h) {
        this.stageRects.clear();
        float rowY = y;
        float visibleBottom = y + h - V2.ROW - 8;
        for (int i = 0; i < this.draftOrder.size(); i++) {
            if (rowY + V2.ROW > visibleBottom) {
                break;
            }
            String key = this.draftOrder.get(i);
            V2.text(c, (i + 1) + ".  " + key, V2.FS, TEXT, x, rowY + V2.ROW / 2, w - 96, Text.Align.LEFT);
            float bx = x + w - 92;
            float[] up = {bx, rowY + 2, 26, V2.ROW - 4};
            V2.button(c, "▲", V2.Btn.GHOST, up[0], up[1], up[2], up[3], hover(f, up[0], up[1], up[2]) ? 1.0F : 0.0F);
            float[] down = {bx + 30, rowY + 2, 26, V2.ROW - 4};
            V2.button(c, "▼", V2.Btn.GHOST, down[0], down[1], down[2], up[3], hover(f, down[0], down[1], down[2]) ? 1.0F : 0.0F);
            float[] del = {bx + 60, rowY + 2, 26, V2.ROW - 4};
            V2.button(c, "✕", V2.Btn.DANGER, del[0], del[1], del[2], up[3], hover(f, del[0], del[1], del[2]) ? 1.0F : 0.0F);
            this.stageRects.add(up);
            this.stageRects.add(down);
            this.stageRects.add(del);
            rowY += V2.ROW;
        }
        if (this.draftOrder.isEmpty()) {
            V2.empty(c, Component.translatable("gui.module_shop_tags.dimension.empty_stage").getString(), x, y, w, V2.ROW * 3);
        }
        this.fieldY = y + h - V2.ROW;
        this.stageField.render(c, x, this.fieldY, w - 100);
        this.addRect = new float[]{x + w - 92, this.fieldY, 92, V2.CTRL};
        V2.button(c, Component.translatable("gui.module_shop_tags.dimension.add").getString(), V2.Btn.NORMAL,
                this.addRect[0], this.addRect[1], this.addRect[2], V2.CTRL, hover(f, this.addRect[0], this.addRect[1], this.addRect[2]) ? 1.0F : 0.0F);
        V2.foot(c, x, y + h, w, Component.translatable("gui.module_shop_tags.dimension.hint_stage").getString(), "");
    }

    private void renderProfession(Canvas c, AddonFrame f, float x, float y, float w, float h) {
        this.profRects.clear();
        float rowY = y;
        float visibleBottom = y + h - V2.ROW * 2 - 12;
        for (Map.Entry<String, String> entry : this.draftProfessions.entrySet()) {
            if (rowY + V2.ROW > visibleBottom) {
                break;
            }
            V2.text(c, entry.getKey(), V2.FS_S, TEXT_2, x, rowY + V2.ROW / 2, w * 0.62F, Text.Align.LEFT);
            V2.text(c, "→  " + entry.getValue(), V2.FS, OK, x + w * 0.62F, rowY + V2.ROW / 2, w * 0.30F, Text.Align.LEFT);
            float[] del = {x + w - 28, rowY + 2, 26, V2.ROW - 4};
            V2.button(c, "✕", V2.Btn.DANGER, del[0], del[1], del[2], del[3], hover(f, del[0], del[1], del[2]) ? 1.0F : 0.0F);
            this.profRects.add(del);
            rowY += V2.ROW;
        }
        if (this.draftProfessions.isEmpty()) {
            V2.empty(c, Component.translatable("gui.module_shop_tags.dimension.empty_profession").getString(), x, y, w, V2.ROW * 3);
        }
        this.profFieldY = y + h - V2.ROW * 2;
        this.profIdField.render(c, x, this.profFieldY, w * 0.45F);
        this.profNameField.render(c, x + w * 0.47F, this.profFieldY, w * 0.35F);
        float bx = x + w * 0.84F;
        float bw = w * 0.16F;
        V2.button(c, Component.translatable("gui.module_shop_tags.dimension.add").getString(), V2.Btn.NORMAL,
                bx, this.profFieldY, bw, V2.CTRL, hover(f, bx, this.profFieldY, bw) ? 1.0F : 0.0F);
        V2.foot(c, x, y + h, w, Component.translatable("gui.module_shop_tags.dimension.hint_profession").getString(), "");
    }

    private void renderQuery(Canvas c, AddonFrame f, float x, float y, float w, float h) {
        this.queryField.render(c, x, y, w - 96);
        this.queryRect = new float[]{x + w - 92, y, 92, V2.CTRL};
        V2.button(c, Component.translatable("gui.module_shop_tags.dimension.query").getString(), V2.Btn.PRIMARY,
                this.queryRect[0], this.queryRect[1], this.queryRect[2], V2.CTRL,
                hover(f, this.queryRect[0], this.queryRect[1], this.queryRect[2]) ? 1.0F : 0.0F);

        // 判定测试：在线玩家 × 作用域 × 商品 ID
        this.entryY = y + V2.CTRL + 6;
        this.entryField.render(c, x, this.entryY, w - 190);
        ShopScopeRef scope = ShopScopeRef.values()[this.testScope];
        String scopeLabel = Component.translatable("gui.module_shop_tags.scope." + scope.key()).getString();
        this.scopeRect = new float[]{x + w - 186, this.entryY, 88, V2.CTRL};
        V2.button(c, scopeLabel, V2.Btn.GHOST, this.scopeRect[0], this.scopeRect[1], this.scopeRect[2], V2.CTRL,
                hover(f, this.scopeRect[0], this.scopeRect[1], this.scopeRect[2]) ? 1.0F : 0.0F);
        this.testRect = new float[]{x + w - 94, this.entryY, 94, V2.CTRL};
        V2.button(c, tr("gui.module_shop_tags.dimension.test"), V2.Btn.NORMAL, this.testRect[0], this.testRect[1],
                this.testRect[2], V2.CTRL, hover(f, this.testRect[0], this.testRect[1], this.testRect[2]) ? 1.0F : 0.0F);

        float rowY = this.entryY + V2.CTRL + 8;
        String state = ClientDimensionState.accessState();
        if (!state.isEmpty()) {
            int color = switch (state) {
                case "ALLOW" -> OK;
                case "LOCKED" -> WARN;
                default -> DANGER;
            };
            String entry = ClientDimensionState.accessEntry();
            String line = ClientDimensionState.accessPlayer() + " · " + entry + " · " + state;
            V2.text(c, line, V2.FS_S, color, x, rowY, w, Text.Align.LEFT);
            rowY += V2.ROW;
            String reason = ClientDimensionState.accessReason();
            if (!reason.isEmpty()) {
                V2.text(c, reason, V2.FS_XS, TEXT_2, x + 8, rowY, w - 16, Text.Align.LEFT);
                rowY += V2.ROW;
            }
            V2.text(c, tr("gui.module_shop_tags.dimension.test_tags",
                    ClientDimensionState.accessHit().size(), ClientDimensionState.accessMissing().size()),
                    V2.FS_XS, TEXT_3, x + 8, rowY, w - 16, Text.Align.LEFT);
            rowY += V2.ROW;
        }
        String name = ClientDimensionState.playerName();
        if (!name.isEmpty()) {
            V2.text(c, name + "  ·  " + ClientDimensionState.playerTags().size(), V2.FS_S, TEXT_2, x, rowY, w, Text.Align.LEFT);
            rowY += V2.ROW;
        }
        List<String> tags = ClientDimensionState.playerTags();
        if (tags.isEmpty()) {
            V2.empty(c, Component.translatable("gui.module_shop_tags.dimension.empty_tags").getString(),
                    x, rowY, w, Math.max(V2.ROW * 3, y + h - rowY));
            return;
        }
        float lineY = rowY;
        for (String tag : tags) {
            if (lineY > y + h - V2.ROW) {
                break;
            }
            V2.text(c, tag, V2.FS_S, OK, x + 8, lineY + V2.ROW / 2, w - 16, Text.Align.LEFT);
            lineY += V2.ROW;
        }
    }

    private static boolean hover(AddonFrame f, float x, float y, float w) {
        return f.mouseX() >= x && f.mouseX() < x + w && f.mouseY() >= y && f.mouseY() < y + V2.CTRL;
    }

    @Override
    public boolean mouseClicked(AddonFrame f, double mouseX, double mouseY, int button) {
        if (button != 0) {
            return false;
        }
        if (this.tab < 2 && this.stageField.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (this.tab == 1 && this.profIdField.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (this.tab == 1 && this.profNameField.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (this.tab == 2 && this.queryField.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (this.tab == 2 && this.entryField.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        for (int i = 0; i < 3; i++) {
            if (this.tabRects[i] != null && hits(mouseX, mouseY, this.tabRects[i])) {
                this.tab = i;
                return true;
            }
        }
        if (this.tab < 2 && this.saveRect != null && hits(mouseX, mouseY, this.saveRect)) {
            DimensionClient.save(this.draftOrder, this.draftProfessions);
            return true;
        }
        if (this.tab == 0) {
            return clickStage(mouseX, mouseY);
        }
        if (this.tab == 1) {
            return clickProfession(mouseX, mouseY);
        }
        if (this.queryRect != null && hits(mouseX, mouseY, this.queryRect)) {
            DimensionClient.queryPlayer(this.queryField.value());
            return true;
        }
        if (this.scopeRect != null && hits(mouseX, mouseY, this.scopeRect)) {
            this.testScope = (this.testScope + 1) % ShopScopeRef.values().length;
            return true;
        }
        if (this.testRect != null && hits(mouseX, mouseY, this.testRect)) {
            DimensionClient.accessTest(this.queryField.value(), ShopScopeRef.values()[this.testScope],
                    this.entryField.value());
            return true;
        }
        return false;
    }

    private boolean clickStage(double mx, double my) {
        if (this.addRect != null && hits(mx, my, this.addRect)) {
            String value = this.stageField.value().trim();
            if (!value.isEmpty() && !this.draftOrder.contains(value)) {
                this.draftOrder.add(value);
            }
            this.stageField.setValue("");
            return true;
        }
        for (int i = 0; i < this.stageRects.size(); i++) {
            if (!hits(mx, my, this.stageRects.get(i))) {
                continue;
            }
            int row = i / 3;
            int action = i % 3;
            if (action == 0 && row > 0) {
                String moved = this.draftOrder.remove(row);
                this.draftOrder.add(row - 1, moved);
            } else if (action == 1 && row < this.draftOrder.size() - 1) {
                String moved = this.draftOrder.remove(row);
                this.draftOrder.add(row + 1, moved);
            } else if (action == 2) {
                this.draftOrder.remove(row);
            }
            return true;
        }
        return false;
    }

    private boolean clickProfession(double mx, double my) {
        if (this.addRect != null && hits(mx, my, this.addRect)) {
            String uuid = this.profIdField.value().trim();
            String profession = this.profNameField.value().trim();
            if (!uuid.isEmpty() && !profession.isEmpty()) {
                this.draftProfessions.put(uuid, profession);
            }
            this.profIdField.setValue("");
            this.profNameField.setValue("");
            return true;
        }
        for (int i = 0; i < this.profRects.size(); i++) {
            if (hits(mx, my, this.profRects.get(i))) {
                int index = 0;
                String target = null;
                for (String key : this.draftProfessions.keySet()) {
                    if (index++ == i) {
                        target = key;
                        break;
                    }
                }
                if (target != null) {
                    this.draftProfessions.remove(target);
                }
                return true;
            }
        }
        return false;
    }

    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }

    private static boolean hits(double mx, double my, float[] rect) {
        return mx >= rect[0] && mx < rect[0] + rect[2] && my >= rect[1] && my < rect[1] + rect[3];
    }

    /** 首次配置到达时同步草稿；之后只由按钮改草稿，避免服务端回包覆盖未保存的编辑。 */
    private void syncDraft() {
        long revision = ClientDimensionState.revision();
        if (revision == this.loadedRevision) {
            return;
        }
        this.loadedRevision = revision;
        if (this.draftOrder.isEmpty()) {
            this.draftOrder.addAll(ClientDimensionState.order());
        }
        if (this.draftProfessions.isEmpty()) {
            this.draftProfessions.putAll(ClientDimensionState.professions());
        }
    }

    @Override
    public boolean mouseScrolled(AddonFrame f, double mouseX, double mouseY, double scrollY) {
        this.scroll += (float) scrollY;
        return true;
    }
}
