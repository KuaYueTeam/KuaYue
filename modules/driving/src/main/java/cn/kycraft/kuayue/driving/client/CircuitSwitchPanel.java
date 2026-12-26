package cn.kycraft.kuayue.driving.client;

import cn.kycraft.kuayue.driving.CircuitPanelState;
import cn.kycraft.kuayue.driving.CabPresentation;

import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;

import dev.vfyjxf.taffy.style.TaffyPosition;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

import java.util.function.BiConsumer;
import java.util.function.Supplier;

/** LDLib switch panel. All switch positions come back from the server. */
public final class CircuitSwitchPanel extends UIElement {
    public static final int WIDTH = 244, HEIGHT = 286, ROWS = 5;
    private final Supplier<CircuitPanelState> state;
    private final BiConsumer<String, Integer> send;
    private boolean expanded;
    private int page;
    private float screenWidth, screenHeight, scale = 1, x, y, grabX, grabY;
    private boolean moving;
    private int sent = -1;

    public CircuitSwitchPanel(Supplier<CircuitPanelState> state, BiConsumer<String, Integer> send) {
        this.state = state;
        this.send = send;
        setId("train_circuit_switch_panel");
        layout(l -> l.positionType(TaffyPosition.ABSOLUTE));
        style(
                s ->
                        s.zIndex(500)
                                .backgroundTexture(
                                        (g, mx, my, px, py, w, h, pt) -> {
                                            g.pose().pushPose();
                                            g.pose().translate(px, py, 0);
                                            g.pose()
                                                    .scale(
                                                            w / (expanded ? WIDTH : 72),
                                                            h / (expanded ? HEIGHT : 18),
                                                            1);
                                            draw(g);
                                            g.pose().popPose();
                                        }));
        addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    if (e.button != 0) return;
                    float lx = (e.x - getPositionX()) / scale;
                    float ly = (e.y - getPositionY()) / scale;
                    if (!expanded || (ly < 18 && lx >= WIDTH - 24)) {
                        send.accept("window_toggle", 0);
                    } else if (ly < 18) {
                        moving = true;
                        sent = -1;
                        grabX = e.x - x;
                        grabY = e.y - y;
                        startDrag(this, IGuiTexture.EMPTY);
                    } else click(lx, ly);
                    e.stopPropagation();
                });
        addEventListener(
                UIEvents.DRAG_SOURCE_UPDATE,
                e -> {
                    if (!moving) return;
                    int pair = CabPresentation.pack(
                            (e.x - grabX - 2) / Math.max(1, screenWidth - WIDTH * scale - 4),
                            (e.y - grabY - 2) / Math.max(1, screenHeight - HEIGHT * scale - 4));
                    if (sent != pair) {
                        sent = pair;
                        send.accept("window_switches", pair);
                    }
                    e.stopPropagation();
                });
        addEventListener(UIEvents.DRAG_END, e -> moving = false);
        addEventListener(UIEvents.MOUSE_UP, e -> moving = false);
    }

    public void resize(float width, float height, float scale, float controllerHeight) {
        screenWidth = width;
        screenHeight = height - controllerHeight;
        this.scale = scale;
    }

    void present(CabPresentation desk) {
        expanded = desk.expanded();
        page = desk.page();
        int pair = desk.switches();
        if (expanded && pair >= 0) {
            x = 2 + CabPresentation.x(pair) * Math.max(0, screenWidth - WIDTH * scale - 4);
            y = 2 + CabPresentation.y(pair) * Math.max(0, screenHeight - HEIGHT * scale - 4);
        } else {
            x = screenWidth - (expanded ? WIDTH + 4 : 76) * scale;
            y = screenHeight - (expanded ? HEIGHT + 4 : 22) * scale;
        }
        place();
    }

    private void place() {
        float w = (expanded ? WIDTH : 72) * scale, h = (expanded ? HEIGHT : 18) * scale;
        x = Math.clamp(x, 2, Math.max(2, screenWidth - w - 2));
        y = Math.clamp(y, 2, Math.max(2, screenHeight - h - 2));
        layout(l -> l.left(x).top(y).width(w).height(h));
    }

    private void draw(GuiGraphics g) {
        fill(g, 0, 0, expanded ? WIDTH : 72, expanded ? HEIGHT : 18, 0xff232a31);
        fill(g, 0, 0, expanded ? WIDTH : 72, 18, 0xff435365);
        text(g, "控制切换", 8, 5, 0xffffffff);
        if (!expanded) return;
        text(g, "−", WIDTH - 17, 5, 0xffffffff);
        var v = state.get();
        text(g, "牵引系统", 10, 26, 0xffc4d2df);
        button(g, "Lattice", 10, 40, 108, v.latticeTraction(), v.connected());
        button(g, "原始牵引", 126, 40, 108, !v.latticeTraction(), v.connected());
        fill(g, 10, 68, WIDTH - 20, 1, 0xff53606b);
        button(g, v.master() ? "本端主控 · 转补机" : "本端非主控 · 转主控", 10, 77, 146, v.master(), v.connected());
        button(g, "紧急复位", 164, 77, 70, v.emergency(), v.connected());
        fill(g, 10, 105, WIDTH - 20, 1, 0xff53606b);
        String bandLabel =
                v.signalBandHost().isEmpty() ? "机车信号载频" : "机车信号载频 · " + v.signalBandHost();
        text(
                g,
                Minecraft.getInstance().font.plainSubstrByWidth(bandLabel, WIDTH - 20),
                10,
                113,
                v.connected() && !v.hasSignalBand() && !v.signalBandHost().isEmpty()
                        ? 0xfff1bd66
                        : 0xffc4d2df);
        boolean bandEnabled = v.connected() && v.hasSignalBand();
        button(g, "下行", 10, 127, 108, !v.signalBandUp(), bandEnabled);
        button(g, "上行", 126, 127, 108, v.signalBandUp(), bandEnabled);
        fill(g, 10, 155, WIDTH - 20, 1, 0xff53606b);
        text(g, "车载设备", 10, 162, 0xffc4d2df);
        int pages = Math.max(1, (v.devices().size() + ROWS - 1) / ROWS);
        page = Math.min(page, pages - 1);
        text(g, "<  " + (page + 1) + "/" + pages + "  >", 170, 162, 0xffc4d2df);
        for (int row = 0; row < ROWS && page * ROWS + row < v.devices().size(); row++) {
            var device = v.devices().get(page * ROWS + row);
            int top = 177 + row * 17;
            String name =
                    device.label()
                            + (device.master() ? " [主控]" : "")
                            + ((device.source() || device.host())
                                    ? (device.selected() ? " [选用]" : " [选择]")
                                    : "");
            text(
                    g,
                    Minecraft.getInstance().font.plainSubstrByWidth(name, 164),
                    10,
                    top + 4,
                    device.bypassed() ? 0xfff1bd66 : 0xffe1e8ee);
            button(
                    g,
                    device.host()
                            ? (device.selected() ? "已选" : "载频")
                            : device.bypassed() ? "旁路" : "投入",
                    184,
                    top,
                    50,
                    !device.bypassed(),
                    v.connected(),
                    15);
        }
        if (v.devices().isEmpty()) text(g, "暂无已装车设备", 10, 185, 0xffaab4bd);
        text(
                g,
                Minecraft.getInstance().font.plainSubstrByWidth(v.status(), WIDTH - 20),
                10,
                271,
                v.emergency() ? 0xffff8d85 : 0xffaab4bd);
    }

    private void click(float x, float y) {
        var v = state.get();
        if (!v.connected()) return;
        if (y >= 40 && y < 62) {
            if (x >= 10 && x < 118) send.accept("tcs_mode", 1);
            if (x >= 126 && x < 234) send.accept("tcs_mode", 0);
        } else if (y >= 77 && y < 99) {
            if (x >= 10 && x < 156) send.accept("tcs_master", v.master() ? 0 : 1);
            if (x >= 164 && x < 234) send.accept("tcs_reset", 0);
        } else if (y >= 127 && y < 149) {
            if (!v.hasSignalBand()) return;
            var target = v.devices().stream().filter(d -> d.host() && d.selected()).findFirst();
            if (target.isEmpty()) return;
            String action = "tcs_signal_band:" + target.get().id();
            if (x >= 10 && x < 118) send.accept(action, 0);
            if (x >= 126 && x < 234) send.accept(action, 1);
        } else if (y >= 159 && y < 174) {
            if (x >= 165 && x < 190) send.accept("window_page", -1);
            if (x >= 210 && x < 234) send.accept("window_page", 1);
        } else if (x >= 10 && x < 234 && y >= 177 && y < 177 + ROWS * 17) {
            int index = page * ROWS + (int) (y - 177) / 17;
            if (index < v.devices().size()) {
                var device = v.devices().get(index);
                if (device.host()) send.accept("tcs_band_host:" + device.id(), 1);
                else if (x >= 184)
                    send.accept("tcs_bypass:" + device.id(), device.bypassed() ? 0 : 1);
                else if (device.source()) send.accept("tcs_source:" + device.id(), 1);
            }
        }
    }

    private static void button(
            GuiGraphics g,
            String text,
            int x,
            int y,
            int width,
            boolean selected,
            boolean enabled) {
        button(g, text, x, y, width, selected, enabled, 22);
    }

    private static void button(
            GuiGraphics g,
            String text,
            int x,
            int y,
            int width,
            boolean selected,
            boolean enabled,
            int height) {
        fill(g, x, y, width, height, !enabled ? 0xff353b41 : selected ? 0xff375e56 : 0xff48515b);
        var font = Minecraft.getInstance().font;
        text(
                g,
                text,
                x + (width - font.width(text)) / 2,
                y + (height - 8) / 2,
                enabled ? 0xffedf3f6 : 0xff80878d);
    }

    private static void text(GuiGraphics g, String value, int x, int y, int color) {
        g.drawString(Minecraft.getInstance().font, value, x, y, color, false);
    }

    private static void fill(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + h, color);
    }
}
