package cn.kycraft.kuayue.content.booking.client;

import cn.kycraft.kuayue.client.ui.ComputerSkin;
import cn.kycraft.kuayue.content.booking.ComputerNetwork;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/** Shared scanner viewport. Only explicit operator actions scan or print. */
final class DrawingScreen extends Screen {
    private final TicketOfficeComputerPanel pc;
    private EditBox name;
    private int left, top, page;
    private String status = "";
    private List<String> drawings = List.of();

    DrawingScreen(TicketOfficeComputerPanel pc) {
        super(Component.literal("扫描与打印"));
        this.pc = pc;
    }

    private Button button(String title, int x, int y, int width, boolean row, Runnable action) {
        return addRenderableWidget(new Button(left + x, top + y, width, 18,
                Component.literal(title), b -> action.run(), narration -> narration.get()) {
            @Override protected void renderWidget(GuiGraphics g, int mx, int my, float tick) {
                if (row) {
                    boolean selected = getMessage().getString().equals(selectedName());
                    if (selected || isHoveredOrFocused())
                        TrsSkin.rect(g, getX(), getY(), getWidth(), getHeight(), selected ? TrsSkin.NAVY : 0xffd6e4f6);
                    TrsSkin.textIn(g, font, font.plainSubstrByWidth(getMessage().getString(), getWidth() - 12),
                            getX() + 6, getY(), getHeight(), selected ? TrsSkin.WHITE : TrsSkin.BLACK);
                } else {
                    TrsSkin.button(g, font, getMessage().getString(), getX(), getY(), getWidth(), getHeight(), active, false);
                    if (active && isHoveredOrFocused())
                        TrsSkin.focusDots(g, getX() + 3, getY() + 3, getWidth() - 6, getHeight() - 6, TrsSkin.BLACK);
                }
            }
        });
    }

    private String selectedName() {
        return pc.selected.startsWith(ComputerNetwork.SCANS)
                ? pc.selected.substring(ComputerNetwork.SCANS.length()) : "";
    }

    private long pendingName;
    private boolean following;

    void refresh(String result, net.minecraft.nbt.CompoundTag state) {
        status = result;
        drawings = scans();
        rebuildWidgets();
        follow(state);
    }

    void follow(net.minecraft.nbt.CompoundTag state) {
        int target = state.getInt("ScanPage");
        if (target < 0) target = Math.max(0, drawings.indexOf(pc.selected)) / 5;
        target = Math.clamp(target, 0, Math.max(0, (drawings.size() - 1) / 5));
        if (target != page) {
            page = target;
            rebuildWidgets();
        }
        if (pendingName == state.getLong("Completed")) pendingName = 0;
        if (pendingName != 0 || state.getString("ScanName").equals(name.getValue())) return;
        following = true;
        try { name.setValue(state.getString("ScanName")); }
        finally { following = false; }
    }

    private void turn(int offset) {
        page += offset;
        rebuildWidgets();
        pc.scanPage(page);
    }

    private List<String> scans() {
        return pc.paths().stream().filter(f -> f.startsWith(ComputerNetwork.SCANS)).toList();
    }

    private void scan() {
        var value = name.getValue().strip();
        if (value.isBlank()) status = "请输入扫描件名称";
        else if (drawings.contains(ComputerNetwork.SCANS + value + ".nbt")) status = "已有同名扫描件，请更换名称";
        else pc.request("scan", value);
    }

    @Override protected void init() {
        left = (width - 300) / 2;
        top = (height - 212) / 2;
        drawings = scans();
        if (name == null) page = Math.max(0, drawings.indexOf(pc.selected)) / 5;
        String draft = name == null ? "" : name.getValue();
        name = addRenderableWidget(new EditBox(font, left + 16, top + 36, 174, 12, Component.literal("扫描件名称")));
        name.setBordered(false);
        name.setTextColor(TrsSkin.BLACK);
        name.setMaxLength(64);
        name.setHint(Component.literal("扫描件名称"));
        name.setValue(draft);
        name.setResponder(value -> {
            if (!following && !minecraft.player.isSpectator()) pendingName = pc.scanName(value);
        });
        button("扫描原稿", 201, 31, 89, false, this::scan);
        page = Math.clamp(page, 0, Math.max(0, (drawings.size() - 1) / 5));
        for (int i = page * 5; i < Math.min(drawings.size(), page * 5 + 5); i++) {
            String path = drawings.get(i);
            button(path.substring(ComputerNetwork.SCANS.length()), 12, 58 + (i % 5) * 18, 276, true, () -> pc.choose(path));
        }
        button("<", 10, 156, 22, false, () -> turn(-1)).active = page > 0;
        button(">", 34, 156, 22, false, () -> turn(1)).active = (page + 1) * 5 < drawings.size();
        button("打印所选", 116, 156, 85, false, () -> pc.request("print", "")).active = drawings.contains(pc.selected);
        button("返回", 206, 156, 84, false, this::onClose);
    }

    @Override public void render(GuiGraphics g, int x, int y, float t) {
        renderBackground(g, x, y, t);
        pc.present(g, () -> paint(g, x, y, t));
    }

    private void paint(GuiGraphics g, int x, int y, float t) {
        int rim = Math.clamp(Math.min(left, 2 * top / 3), 0, 8);
        if (rim >= 5) new ComputerSkin.Monitor(left, top, 300, 212, 1, rim).draw(g);
        TrsSkin.windowChrome(g, left, top, 300, 212);
        TrsSkin.modalTitleBar(g, left + 3, top + 3, 294, 19);
        TrsSkin.textIn(g, font, title.getString(), left + 10, top + 3, 19, TrsSkin.WHITE);
        TrsSkin.textInRight(g, font, pc.printer ? "打印机就绪" : "打印机脱机", left + 289, top + 3, 19, TrsSkin.BLACK);
        TrsSkin.rect(g, left + 10, top + 31, 185, 18, TrsSkin.WHITE);
        TrsSkin.sunken(g, left + 10, top + 31, 185, 18);
        TrsSkin.rect(g, left + 10, top + 56, 280, 94, TrsSkin.WHITE);
        TrsSkin.sunken(g, left + 10, top + 56, 280, 94);
        if (drawings.isEmpty()) TrsSkin.textCentered(g, font, "尚无扫描件", left + 150, top + 98, TrsSkin.SILVER_DARKER);
        TrsSkin.textIn(g, font, (page + 1) + " / " + Math.max(1, (drawings.size() + 4) / 5),
                left + 65, top + 156, 18, TrsSkin.BLACK);
        TrsSkin.sunken(g, left + 5, top + 182, 290, 24);
        String message = status.isEmpty() ? "扫描只含已保存内容，原稿保留。单图用纸，图册用空白路网图。" : status;
        TrsSkin.textIn(g, font, font.plainSubstrByWidth(message, 278), left + 11, top + 182, 24, TrsSkin.BLACK);
        for (var widget : renderables) widget.render(g, x, y, t);
    }

    @Override public boolean isPauseScreen() { return false; }
}
