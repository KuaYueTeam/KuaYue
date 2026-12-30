package cn.kycraft.kuayue.driving.client;

import cn.kycraft.kuayue.driving.CabPackets;
import cn.kycraft.kuayue.driving.CircuitPanelState;
import cn.kycraft.kuayue.driving.EquipmentContainer;
import cn.kycraft.lattice.core.ui.SharedAttachment;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.UUID;

/** Native settings layer of the mounted controller. The shared desk owns both page and switches. */
final class CircuitSwitchPanel extends Screen {
    private static final int WIDTH = 286, ROWS = 5, ROW_Y = 95, PITCH = 19;
    // Leave the full LKJ2000 name and its eight-digit plate visible with both switches.
    private static final int LEFT = 8, RECEIVER_X = 171, BYPASS_X = 223, GAP = 3;
    private static final int INK = 0xff404040;
    private final EquipmentContainer menu;
    private final Button[] actions = new Button[ROWS];
    private final Button[] receivers = new Button[ROWS];
    private Button previous, next, reset;
    private Option lattice, nativeDrive, down, up;
    private int x, y, rows, page, pages;
    private CircuitPanelState state;
    private UUID target;

    CircuitSwitchPanel(EquipmentContainer menu) {
        super(Component.translatable("block.kuayue.locomotive_controller"));
        this.menu = menu;
    }

    private static Component label(String key) {
        return Component.translatable("gui.kuayue.controller." + key);
    }

    private void send(String action, int value) {
        PacketDistributor.sendToServer(new CabPackets.Action(menu.containerId,
                null, action, value, 0, SharedAttachment.requestKey()));
    }

    private int panelHeight() { return ROW_Y + rows * PITCH + 32; }

    @Override
    protected void init() {
        rows = Math.clamp(menu.controllerView().circuit().devices().size(), 1, ROWS);
        x = (width - WIDTH) / 2;
        y = (height - panelHeight()) / 2;
        lattice = addRenderableWidget(new Option(100, 25, Component.literal("Lattice"), b -> send("tcs_mode", 1)));
        nativeDrive = addRenderableWidget(new Option(191, 25, label("native"), b -> send("tcs_mode", 0)));
        down = addRenderableWidget(new Option(100, 49, label("down"), b -> band(0)));
        up = addRenderableWidget(new Option(191, 49, label("up"), b -> band(1)));
        previous = addRenderableWidget(Button.builder(Component.literal("<"), b -> send("window_page", -1))
                .bounds(x + 193, y + 74, 20, 17).build());
        next = addRenderableWidget(Button.builder(Component.literal(">"), b -> send("window_page", 1))
                .bounds(x + 258, y + 74, 20, 17).build());
        for (int i = 0; i < rows; i++) {
            int row = i;
            int top = y + ROW_Y + row * PITCH;
            receivers[i] = addRenderableWidget(Button.builder(Component.empty(), b ->
                    send("tcs_band_host:" + state.devices().get(page * ROWS + row).id(), 1))
                    .bounds(x + RECEIVER_X, top, BYPASS_X - RECEIVER_X - GAP, 17).build());
            actions[i] = addRenderableWidget(Button.builder(Component.empty(), b -> operate(row))
                    .bounds(x + BYPASS_X, top, WIDTH - LEFT - BYPASS_X, 17).build());
        }
        int footer = y + panelHeight() - 27;
        reset = addRenderableWidget(Button.builder(label("reset"), b -> send("tcs_reset", 0))
                .bounds(x + 8, footer, 92, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                .bounds(x + WIDTH - 100, footer, 92, 20).build());
        refresh();
    }

    private void band(int value) {
        if (target != null) send("tcs_signal_band:" + target, value);
    }

    private void operate(int row) {
        var device = state.devices().get(page * ROWS + row);
        send("tcs_bypass:" + device.id(), device.bypassed() ? 0 : 1);
    }

    private void refresh() {
        var view = menu.controllerView();
        state = view.circuit();
        boolean online = state.connected();
        lattice.update(online, state.latticeTraction());
        nativeDrive.update(online, !state.latticeTraction());
        target = null;
        for (var d : state.devices()) if (d.host() && d.bandTarget()) target = d.id();
        boolean band = online && state.hasSignalBand() && target != null;
        down.update(band, !state.signalBandUp());
        up.update(band, state.signalBandUp());
        reset.active = online;
        pages = Math.max(1, (state.devices().size() + ROWS - 1) / ROWS);
        page = Math.clamp(view.desk().page(), 0, pages - 1);
        previous.visible = next.visible = pages > 1;
        previous.active = page > 0;
        next.active = page + 1 < pages;
        boolean choose = state.offersHostChoice();
        for (int i = 0; i < rows; i++) {
            var button = actions[i];
            var receiver = receivers[i];
            receiver.visible = false;
            int index = page * ROWS + i;
            button.visible = index < state.devices().size();
            if (!button.visible) continue;
            var device = state.devices().get(index);
            button.active = online;
            button.setMessage(label(device.bypassed() ? "bypassed" : "enabled"));
            receiver.visible = device.host() && choose;
            receiver.active = online && !device.bandTarget();
            receiver.setMessage(label(device.bandTarget() ? "current" : "select"));
        }
    }

    @Override
    public void tick() {
        if (minecraft.player == null || minecraft.player.containerMenu != menu) {
            onClose();
        } else if (rows != Math.clamp(menu.controllerView().circuit().devices().size(), 1, ROWS)) {
            rebuildWidgets();
        } else {
            refresh();
        }
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void onClose() { minecraft.popGuiLayer(); }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        renderTransparentBackground(g);
        EquipmentScreen.panel(g, x, y, WIDTH, panelHeight());
        g.drawString(font, title, x + 8, y + 9, INK, false);
        EquipmentScreen.inset(g, x + 100, y + 5, 178, 16, 0xff42474b);
        EquipmentScreen.light(g, x + 105, y + 10,
                state.emergency() ? 0xffff5345 : state.master() ? 0xff74f576 : 0xff656565);
        g.drawString(font, font.plainSubstrByWidth(state.status(), 160), x + 114, y + 9,
                state.emergency() ? 0xffff9b97 : 0xffffffff, false);
        g.drawString(font, label("traction"), x + 8, y + 31, INK, false);
        boolean named = !state.signalBandHost().isEmpty();
        g.drawString(font, label("carrier"), x + 8, y + (named ? 49 : 55), INK, false);
        if (named) g.drawString(font, font.plainSubstrByWidth(state.signalBandHost(), 89),
                x + 8, y + 60, state.hasSignalBand() ? 0xff555555 : 0xff8f391e, false);
        g.drawString(font, label("devices"), x + 8, y + 79, INK, false);
        if (pages > 1) g.drawCenteredString(font, (page + 1) + "/" + pages, x + 235, y + 79, 0xffffffff);
        for (int i = 0; i < rows; i++) {
            if (!actions[i].visible) continue;
            var d = state.devices().get(page * ROWS + i);
            int top = y + ROW_Y + i * PITCH;
            var name = Component.literal(d.label());
            if (d.master()) name.append(" ").append(label("master"));
            if (d.collector() && !d.bypassed()) name.append(" · ").append(label("auto"));
            if (!d.connected()) name.append(" ").append(label("offline"));
            int light = !d.connected() ? 0xffff5345 : d.bypassed() ? 0xffffd658 : 0xff74f576;
            int plate = (receivers[i].visible ? RECEIVER_X : BYPASS_X) - GAP - LEFT;
            EquipmentScreen.inset(g, x + LEFT, top, plate, 17, 0xff42474b);
            EquipmentScreen.light(g, x + 13, top + 6, light);
            String code = d.host() ? " " + CircuitPanelState.shortHostId(d.id()) : "";
            int max = plate - 18 - font.width(code);
            String text = name.getString();
            if (font.width(text) > max) text = font.plainSubstrByWidth(text, max - font.width("…")) + "…";
            g.drawString(font, text + code, x + 22, top + 5, 0xffffffff, false);
            if (mx >= x + LEFT && mx < x + LEFT + plate && my >= top && my < top + 17)
                setTooltipForNextRenderPass(name.append(code));
        }
        if (state.devices().isEmpty())
            g.drawString(font, label("empty"), x + 8, y + ROW_Y + 5, 0xff666666, false);
    }

    /** Depressed switches reflect the last server report, including changes by another driver. */
    private final class Option extends Button {
        private boolean selected;

        Option(int dx, int dy, Component title, OnPress action) {
            super(CircuitSwitchPanel.this.x + dx, CircuitSwitchPanel.this.y + dy,
                    87, 20, title, action, DEFAULT_NARRATION);
        }

        void update(boolean enabled, boolean value) {
            selected = enabled && value;
            active = enabled && !selected;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mx, int my, float partial) {
            if (!selected) {
                super.renderWidget(g, mx, my, partial);
                return;
            }
            EquipmentScreen.inset(g, getX(), getY(), getWidth(), getHeight(), 0xff555555);
            EquipmentScreen.light(g, getX() + 5, getY() + 7, 0xff74f576);
            g.drawCenteredString(font, getMessage(), getX() + getWidth() / 2 + 3, getY() + 6, 0xffffffff);
        }
    }
}
