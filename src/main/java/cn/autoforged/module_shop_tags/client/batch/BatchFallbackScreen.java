package cn.autoforged.module_shop_tags.client.batch;

import cn.autoforged.module_shop_tags.client.BatchClient;
import cn.autoforged.module_shop_tags.client.BindingClient;
import cn.autoforged.module_shop_tags.client.ClientBatchState;
import cn.autoforged.module_shop_tags.client.ClientBindingState;
import cn.autoforged.module_shop_tags.client.ClientTagPanelState;
import cn.autoforged.module_shop_tags.client.TagPanelClient;
import cn.autoforged.module_shop_tags.core.access.DisplayStrategy;
import cn.autoforged.module_shop_tags.core.batch.BatchOp;
import cn.autoforged.module_shop_tags.core.batch.ShopScopeRef;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * 批量打标签的简易界面：UI v2 页面（{@link BatchPage}）在模块商店界面内可用；
 * 从管理页按钮直接进入时没有 {@code AddonPageHost}，因此用原版控件兜底，功能与服务端同源。
 */
public final class BatchFallbackScreen extends Screen {

    private static final int ROW_H = 14;
    private static final int LIST_TOP = 128;
    private static final int ROWS = 8;

    private final Screen parent;
    private final LinkedHashSet<TagKey> chosen = new LinkedHashSet<>();
    private int page;
    private int tagScroll;
    private int lastRevision = -1;
    private int lastTagRevision = -1;
    private EditBox condBox;
    private EditBox lockBox;
    private DisplayStrategy strategy = DisplayStrategy.DEFAULT;
    private long lastBindingRevision = -1;

    public BatchFallbackScreen(@Nullable Screen parent) {
        super(Component.translatable("gui.module_shop_tags.batch.title"));
        this.parent = parent;
    }

    private static ShopScopeRef scope() {
        return BatchPage.currentScope();
    }

    @Override
    protected void init() {
        if (ClientBatchState.scope() != scope() || ClientBatchState.rows().isEmpty()) {
            BatchClient.requestList(scope());
        }
        if (!ClientTagPanelState.loaded()) {
            TagPanelClient.requestSnapshot();
        }
        int y = 20;
        int x = 10;
        for (ShopScopeRef value : ShopScopeRef.values()) {
            String label = Component.translatable("gui.module_shop_tags.scope." + value.key()).getString();
            boolean active = value == scope();
            this.addRenderableWidget(Button.builder(Component.literal((active ? "> " : "") + label), b -> {
                BatchPage.preferredScope(value);
                this.page = 0;
                BatchClient.requestList(scope());
                this.rebuild();
            }).bounds(x, y, 90, 18).build());
            x += 94;
        }
        int opX = 10;
        int opY = 44;
        for (BatchOp value : BatchOp.values()) {
            String label = Component.translatable("gui.module_shop_tags.batch.op." + value.key()).getString();
            this.addRenderableWidget(Button.builder(Component.literal((value == this.op() ? "> " : "") + label), b -> {
                this.op = value;
                this.rebuild();
            }).bounds(opX, opY, 60, 18).build());
            opX += 64;
        }
        this.addRenderableWidget(Button.builder(Component.translatable("gui.module_shop_tags.batch.apply"), b -> {
            if (!this.chosen.isEmpty()) {
                BatchClient.apply(scope(), this.op(), Set.copyOf(this.chosen), this.selected());
            }
        }).bounds(this.width - 150, opY, 68, 18).build());
        this.addRenderableWidget(Button.builder(Component.translatable("gui.module_shop_tags.batch.undo"), b -> {
            if (ClientBatchState.undoDepth() > 0) {
                BatchClient.undo(scope());
            }
        }).bounds(this.width - 78, opY, 68, 18).build());
        this.addRenderableWidget(Button.builder(Component.translatable("gui.module_shop_tags.back"), b -> this.onClose())
                .bounds(this.width - 78, this.height - 26, 68, 18).build());

        // 条件绑定一行：条件 / 提示 / 策略 / 读取 / 写入
        this.condBox = new EditBox(this.font, 12, 66, this.width - 260, 16,
                Component.translatable("gui.module_shop_tags.binding.condition"));
        this.condBox.setHint(Component.translatable("gui.module_shop_tags.binding.condition_hint"));
        this.condBox.setMaxLength(512);
        this.addRenderableWidget(this.condBox);
        this.lockBox = new EditBox(this.font, 12, 86, this.width - 260, 16,
                Component.translatable("gui.module_shop_tags.binding.reason"));
        this.lockBox.setHint(Component.translatable("gui.module_shop_tags.binding.reason_hint"));
        this.lockBox.setMaxLength(120);
        this.addRenderableWidget(this.lockBox);
        this.addRenderableWidget(Button.builder(this.strategyLabel(), b -> {
            this.strategy = nextStrategy(this.strategy);
            b.setMessage(this.strategyLabel());
        }).bounds(12, 106, 150, 16).build());
        this.addRenderableWidget(Button.builder(Component.translatable("gui.module_shop_tags.binding.load"), b -> {
            List<String> selected = List.copyOf(this.selected());
            if (selected.size() == 1) {
                BindingClient.request(selected.get(0));
            }
        }).bounds(166, 106, 70, 16).build());
        this.addRenderableWidget(Button.builder(Component.translatable("gui.module_shop_tags.binding.apply_short"), b -> {
            List<String> selected = List.copyOf(this.selected());
            if (!selected.isEmpty()) {
                BindingClient.set(scope(), selected, this.condBox.getValue(), this.strategy.key(),
                        this.lockBox.getValue());
            }
        }).bounds(240, 106, 110, 16).build());
    }

    private BatchOp op = BatchOp.ADD;

    private BatchOp op() {
        return this.op;
    }

    private Component strategyLabel() {
        return Component.translatable("gui.module_shop_tags.binding.strategy." + this.strategy.key());
    }

    private static DisplayStrategy nextStrategy(DisplayStrategy current) {
        DisplayStrategy[] values = DisplayStrategy.values();
        return values[(current.ordinal() + 1) % values.length];
    }

    private Set<String> selected() {
        return BatchPage.selectionFor(scope()).selected();
    }

    private void rebuild() {
        this.clearWidgets();
        this.init();
    }

    private List<ClientBatchState.Row> rows() {
        return ClientBatchState.rows();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g, mouseX, mouseY, partialTick);
        g.drawCenteredString(this.font, this.title, this.width / 2, 6, 0xFFFFFF);
        List<ClientBatchState.Row> rows = this.rows();
        int from = Math.min(rows.size(), this.page * ROWS);
        int to = Math.min(rows.size(), from + ROWS);
        int y = LIST_TOP;
        for (int i = from; i < to; i++) {
            ClientBatchState.Row row = rows.get(i);
            boolean sel = BatchPage.selectionFor(scope()).isSelected(row.entryId());
            String line = (sel ? "[x] " : "[ ] ") + row.displayName() + "  " + row.itemId() + "  " + row.tags().size() + " tags";
            g.drawString(this.font, line, 12, y, sel ? 0x66FF99 : 0xCCCCCC, false);
            y += ROW_H;
        }
        int total = rows.size();
        g.drawString(this.font, "page " + (this.page + 1) + " / " + Math.max(1, (total + ROWS - 1) / ROWS)
                + "  (" + total + ")", 12, this.height - 36, 0x888888, false);
        if (ClientBindingState.revision() != this.lastBindingRevision) {
            this.lastBindingRevision = ClientBindingState.revision();
            List<String> selected = List.copyOf(this.selected());
            if (selected.size() == 1 && selected.get(0).equals(ClientBindingState.entryId())) {
                this.condBox.setValue(ClientBindingState.condition());
                this.lockBox.setValue(ClientBindingState.lockReason());
                this.strategy = DisplayStrategy.byKeyOr(ClientBindingState.strategy(), DisplayStrategy.DEFAULT);
            }
        }
        String bindingText = ClientBindingState.error().isEmpty()
                ? (ClientBindingState.updated() + " set / " + ClientBindingState.failed() + " failed")
                : ClientBindingState.error();
        g.drawString(this.font, bindingText, 12, this.height - 64,
                ClientBindingState.error().isEmpty() ? 0x888888 : 0xFF5555, false);
        if (ClientBatchState.lastResult() != null) {
            ClientBatchState.Result r = ClientBatchState.lastResult();
            String text = r.hasError() ? r.error()
                    : r.success() + " applied / " + r.unchanged() + " unchanged / " + r.failed() + " failed";
            g.drawString(this.font, text, 12, this.height - 50, r.hasError() ? 0xFF5555 : 0x66FF99, false);
        }
        super.render(g, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (button != 0) {
            return false;
        }
        int row = (int) ((mouseY - LIST_TOP) / ROW_H);
        if (row >= 0 && row < ROWS) {
            List<ClientBatchState.Row> rows = this.rows();
            int index = this.page * ROWS + row;
            if (index < rows.size()) {
                BatchPage.selectionFor(scope()).toggle(rows.get(index).entryId());
                if (this.selected().size() == 1) {
                    BindingClient.request(rows.get(index).entryId());
                }
                return true;
            }
        }
        // 右侧标签区：点击切换选中标签
        int tagX = this.width - 210;
        if (mouseX >= tagX && mouseY >= LIST_TOP) {
            List<ClientTagPanelState.TagRow> tags = ClientTagPanelState.tags();
            int index = (int) ((mouseY - LIST_TOP) / ROW_H);
            if (index >= 0 && index < tags.size()) {
                TagKey key = TagKey.parse(tags.get(index).key());
                if (key != null && !this.chosen.remove(key)) {
                    this.chosen.add(key);
                }
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollX != 0) {
            this.page = Math.max(0, this.page - (int) Math.signum(scrollX));
            return true;
        }
        if (mouseX >= this.width - 210.0D) {
            this.tagScroll = Math.max(0, this.tagScroll - (int) Math.signum(scrollY) * 2);
            return true;
        }
        this.page = Math.max(0, this.page + (int) Math.signum(scrollY));
        return true;
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
