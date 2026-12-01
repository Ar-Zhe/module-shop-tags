package cn.autoforged.module_shop_tags.client.panel;

import cn.autoforged.module_shop_tags.client.ClientTagPanelState;
import cn.autoforged.module_shop_tags.client.TagPanelClient;
import cn.autoforged.module_shop.api.client.AddonFrame;
import cn.autoforged.module_shop.api.client.AddonPage;
import cn.autoforged.module_shop.api.client.AddonPageHost;
import cn.autoforged.module_shop.client.ui.render.Draw;
import cn.autoforged.module_shop.client.ui.render.Text;
import cn.autoforged.module_shop.client.ui.v2.ListTable;
import cn.autoforged.module_shop.client.ui.v2.V2;
import io.github.humbleui.skija.Canvas;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.network.chat.Component;

/**
 * 标签管理页（UI v2 版）：在主模组商店界面内以模块页形式展示标签定义。
 *
 * <p>列表只读展示；编辑入口留到后续阶段的批量打标签/绑定编辑器。数据全部来自服务端快照，
 * 客户端不做任何推断。所有坐标以 {@link AddonFrame} 给出的区域为准，不写死像素。</p>
 */
public final class TagPanelPage implements AddonPage {

    private static final ListTable TABLE = new ListTable();
    private static final String[] HEADS = {"来源", "标签 ID", "显示名", "分组", "关联", "状态"};
    private static final Text.Align[] ALIGNS = {
            Text.Align.LEFT, Text.Align.LEFT, Text.Align.LEFT, Text.Align.LEFT, Text.Align.RIGHT, Text.Align.RIGHT
    };

    private static final int TEXT = 0xFFE6E6E6;
    private static final int TEXT_2 = 0xFF9AA0A6;
    private static final int TEXT_3 = 0xFF6B7280;
    private static final int OK = 0xFF3DD68C;

    private AddonPageHost host;
    private String query = "";

    private float btnRefreshX, btnRefreshY, btnRefreshW;
    private float btnReloadX, btnReloadY, btnReloadW;
    private float btnH;

    @Override
    public void init(AddonPageHost host) {
        this.host = host;
        if (!ClientTagPanelState.loaded()) {
            TagPanelClient.requestSnapshot();
        }
        TagPanelClient.requestUsage();
    }

    @Override
    public void render(Canvas c, AddonFrame f) {
        float x = f.x();
        float y = f.y();
        float w = f.w();
        float h = Math.max(40.0F, f.barTop() - y);
        float cy = y + V2.CTRL / 2 + 4;

        V2.bold(c, Component.translatable("gui.module_shop_tags.tag_manager").getString(), V2.FS_T, TEXT, x, cy, w * 0.5F, Text.Align.LEFT);
        String count = Component.translatable("gui.module_shop_tags.count",
                visibleRows().size(), ClientTagPanelState.tags().size()).getString();
        V2.text(c, count, V2.FS_XS, TEXT_3, x, cy, w * 0.5F, Text.Align.LEFT);

        this.btnH = V2.CTRL;
        this.btnRefreshW = Math.max(48.0F, V2.buttonWidth(Component.translatable("gui.module_shop_tags.refresh").getString()) + 12.0F);
        this.btnReloadW = Math.max(48.0F, V2.buttonWidth(Component.translatable("gui.module_shop_tags.reload").getString()) + 12.0F);
        this.btnReloadX = x + w - this.btnReloadW;
        this.btnReloadY = y + 2;
        this.btnRefreshX = this.btnReloadX - this.btnRefreshW - 6;
        this.btnRefreshY = this.btnReloadY;
        V2.button(c, Component.translatable("gui.module_shop_tags.refresh").getString(), V2.Btn.NORMAL,
                this.btnRefreshX, this.btnRefreshY, this.btnRefreshW, this.btnH, hover(f, this.btnRefreshX, this.btnRefreshY, this.btnRefreshW) ? 1.0F : 0.0F);
        V2.button(c, Component.translatable("gui.module_shop_tags.reload").getString(), V2.Btn.GHOST,
                this.btnReloadX, this.btnReloadY, this.btnReloadW, this.btnH, hover(f, this.btnReloadX, this.btnReloadY, this.btnReloadW) ? 1.0F : 0.0F);

        float tableY = y + this.btnH + 10;
        float tableH = h - this.btnH - 10 - V2.FOOT;
        float[][] cols = V2.columns(x, w, 10, 8, 118, 0, 132, 92, 44, 56);
        TABLE.layout(x, tableY, w, Math.max(V2.ROW * 3, tableH), cols, HEADS, ALIGNS, null);
        V2.tableHead(c, x, tableY, w, cols, HEADS, ALIGNS, -1, false);

        List<ClientTagPanelState.TagRow> rows = visibleRows();
        if (rows.isEmpty()) {
            V2.empty(c, Component.translatable("gui.module_shop_tags.empty").getString(),
                    x, tableY + V2.HEAD, w, Math.max(V2.ROW * 2, tableH - V2.HEAD));
            return;
        }
        TABLE.render(c, this.host == null ? null : this.host.items(), f.mouseX(), f.mouseY(), f.dtMs(), rows.size(),
                (cv, row, ry, hover) -> {
                    ClientTagPanelState.TagRow entry = rows.get(row);
                    float rowCy = ry + V2.ROW / 2;
                    Draw.fill(cv, cols[0][0] - 6, ry + 4, 2.0F, V2.ROW - 8, 1.0F, entry.enabled() ? OK : TEXT_3);
                    V2.text(cv, entry.namespace() + " · " + categoryLabel(entry.category()), V2.FS_XS, TEXT_2,
                            cols[0][0], rowCy, cols[0][1], Text.Align.LEFT);
                    V2.text(cv, entry.rawId(), V2.FS, entry.enabled() ? TEXT : TEXT_3, cols[1][0], rowCy, cols[1][1], Text.Align.LEFT);
                    V2.text(cv, entry.displayName(), V2.FS_S, TEXT_2, cols[2][0], rowCy, cols[2][1], Text.Align.LEFT);
                    V2.text(cv, groupName(entry.groupId()), V2.FS_S, TEXT_3, cols[3][0], rowCy, cols[3][1], Text.Align.LEFT);
                    int used = ClientTagPanelState.usageOf(entry.key());
                    V2.text(cv, used <= 0 ? "—" : String.valueOf(used), V2.FS_XS, used > 0 ? TEXT_2 : TEXT_3,
                            cols[4][0], rowCy, cols[4][1], Text.Align.RIGHT);
                    V2.text(cv, Component.translatable(entry.enabled()
                                    ? "gui.module_shop_tags.enabled" : "gui.module_shop_tags.disabled").getString(),
                            V2.FS_S, entry.enabled() ? OK : TEXT_3, cols[5][0], rowCy, cols[5][1], Text.Align.RIGHT);
                });

        if (TABLE.hoverRow() >= 0 && TABLE.hoverRow() < rows.size() && this.host != null) {
            ClientTagPanelState.TagRow entry = rows.get(TABLE.hoverRow());
            int used = ClientTagPanelState.usageOf(entry.key());
            Component tip = Component.literal(entry.key() + "  ·  " + entry.source()
                    + "  ·  " + categoryLabel(entry.category()) + "  ·  " + groupName(entry.groupId()));
            this.host.textTooltip(used > 0
                    ? tip.copy().append(Component.literal("  ·  "))
                            .append(Component.translatable("gui.module_shop_tags.usage", used))
                    : tip);
        }
        V2.foot(c, x, tableY + tableH, w, Component.translatable("gui.module_shop_tags.providers",
                ClientTagPanelState.providers().size()).getString(),
                Component.translatable("gui.module_shop_tags.sources_hint").getString());
    }

    private static boolean hover(AddonFrame f, float x, float y, float w) {
        return f.mouseX() >= x && f.mouseX() < x + w && f.mouseY() >= y && f.mouseY() < y + V2.CTRL;
    }

    private List<ClientTagPanelState.TagRow> visibleRows() {
        if (this.query.isBlank()) {
            return ClientTagPanelState.tags();
        }
        String key = this.query.toLowerCase(Locale.ROOT);
        List<ClientTagPanelState.TagRow> out = new ArrayList<>();
        for (ClientTagPanelState.TagRow row : ClientTagPanelState.tags()) {
            if (row.key().toLowerCase(Locale.ROOT).contains(key)
                    || row.displayName().toLowerCase(Locale.ROOT).contains(key)) {
                out.add(row);
            }
        }
        return List.copyOf(out);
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

    @Override
    public boolean mouseClicked(AddonFrame f, double mouseX, double mouseY, int button) {
        if (button != 0) {
            return false;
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
        return hit != null;
    }

    @Override
    public boolean mouseDragged(AddonFrame f, double mouseX, double mouseY, int button, double dragX, double dragY) {
        return TABLE.dragBar(mouseX);
    }

    @Override
    public boolean mouseReleased(AddonFrame f, double mouseX, double mouseY, int button) {
        TABLE.releaseBar();
        return false;
    }

    @Override
    public boolean mouseScrolled(AddonFrame f, double mouseX, double mouseY, double scrollY) {
        return TABLE.wheel(mouseX, mouseY, scrollY, false);
    }
}
