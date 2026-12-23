package cn.kycraft.kuayue.coupling.client.diagnostics;

import static cn.kycraft.kuayue.coupling.client.diagnostics.MeterPanel.*;
import static cn.kycraft.kuayue.coupling.diagnostics.VehicleBus.*;
import static cn.kycraft.kuayue.coupling.diagnostics.VehicleMonitor.*;

import cn.kycraft.kuayue.coupling.attachment.EndFittings;
import cn.kycraft.kuayue.coupling.diagnostics.*;
import cn.kycraft.kuayue.spi.ui.ClientUiHooks;

import com.lowdragmc.lowdraglib2.gui.ui.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.player.Player;

import java.util.*;

public final class TesterLayout {
    private final VehicleMonitor menu;
    private VehicleBus active = BRAKE;
    private final Set<VehicleBus> expanded = new HashSet<>(Set.of(BRAKE));
    private final Map<VehicleBus, UIElement> instruments = new LinkedHashMap<>();
    private UUID selection;
    private int offset;
    private static final int TREE = 145, TOP = 24, LEFT = 7, DETAIL = WIDTH - W - LEFT;
    private static final int VISIBLE = 13, START = HEAD + 2;

    private record Row(VehicleBus bus, UUID id, String name, String info, int color, boolean end) {}

    private TesterLayout(VehicleMonitor menu) {
        this.menu = menu;
    }

    public static void register() {
        ClientUiHooks.register(
                VehicleMonitor.class, (menu, player) -> new TesterLayout(menu).create(player));
        TCS.preview(CircuitMeter::new);
        TSS.preview(EventMeter::new);
        TIS.preview(EventMeter::new);
        BRAKE.preview(AirMeter::new);
        MAIN.preview(AirMeter::new);
    }

    private ModularUI create(Player player) {
        var root = new UIElement().setId("vehicle_tester");
        var panel =
                new MeterPanel() {
                    void draw(GuiGraphics g, int mx, int my) {
                        casework(g, mx, my);
                    }

                    void press(int x, int y) {
                        if (x >= WIDTH - 24 && x < WIDTH - 6 && y >= 5 && y < 20)
                            player.closeContainer();
                    }
                };
        at(root, panel, 0, 0, WIDTH, HEIGHT);
        var tree = new Tree();
        tree.setId("carriage_buses");
        at(panel, tree, LEFT, TOP, TREE, H);
        for (var type : VehicleBus.types()) {
            UIElement preview = type.createPreview(menu);
            if (preview == null) preview = new TerminalMeter(menu, type);
            preview.setId("bus_" + type.id.getNamespace() + "_" + type.id.getPath());
            at(panel, preview, DETAIL, TOP, W, H);
            preview.setDisplay(false);
            instruments.put(type, preview);
        }
        root.addEventListener(
                UIEvents.TICK,
                e -> {
                    if (menu.header() == null) return;
                    if (menu.sample(active) == null)
                        active =
                                instruments.keySet().stream()
                                        .filter(t -> menu.sample(t) != null)
                                        .findFirst()
                                        .orElse(BRAKE);
                    for (var entry : instruments.entrySet()) {
                        boolean show = entry.getKey() == active && menu.sample(active) != null;
                        if (entry.getValue().isDisplayed() != show)
                            entry.getValue().setDisplay(show);
                    }
                });
        return ModularUI.of(
                UI.of(
                        root,
                        List.of(),
                        size -> {
                            float scale =
                                    Math.min(
                                            1f,
                                            Math.min(
                                                    (size.width - 6f) / WIDTH,
                                                    (size.height - 6f) / HEIGHT));
                            panel.layout(
                                    l ->
                                            l.left(Math.round((size.width - WIDTH * scale) / 2))
                                                    .top(
                                                            Math.round(
                                                                    (size.height - HEIGHT * scale)
                                                                            / 2)));
                            panel.transform(t -> t.pivot(0, 0).scale(scale));
                            return size;
                        }),
                player);
    }

    private void casework(GuiGraphics g, int mx, int my) {
        // One vanilla-style window. The split is the only frame inside it.
        rect(g, 1, 1, WIDTH - 2, HEIGHT - 2, CHROME);
        border(g, 0, 0, WIDTH, HEIGHT, 0xff191a19, 0xff191a19);
        border(g, 1, 1, WIDTH - 2, HEIGHT - 2, LIGHT, SHADE);
        border(g, 2, 2, WIDTH - 4, HEIGHT - 4, 0xffe6e5de, 0xff92928a);
        g.renderItem(EndFittings.TESTER.toStack(), 6, 4);
        text(g, "车辆调试仪", 26, 9, TEXT);
        var h = menu.header();
        if (h != null) {
            String car = h.physical() ? "航空学" : "机械动力";
            text(g, clip(car + "   " + h.train(), 250), 107, 9, SUBTLE);
            if (h.count() > 0)
                right(
                        g,
                        "第 " + (h.index() + 1) + " 辆   共 " + h.count() + " 辆",
                        WIDTH - 34,
                        9,
                        TEXT);
        }
        int close = WIDTH - 24;
        button(g, close, 5, 18, 15, mx >= close && mx < close + 18 && my >= 5 && my < 20);
        for (int i = 0; i < 7; i++) {
            rect(g, close + 6 + i, 9 + i, 1, 1, TEXT);
            rect(g, close + 12 - i, 9 + i, 1, 1, TEXT);
        }
        for (int x : new int[] {LEFT, DETAIL}) {
            int w = x == LEFT ? TREE : W;
            border(g, x - 1, TOP - 1, w + 2, H + 2, SHADE, LIGHT);
            rect(g, x, TOP, w, H, PAPER);
        }
        if (menu.sample(active) == null)
            center(g, h == null ? "读取中" : "本车未注册总线", DETAIL + W / 2, TOP + H / 2, SUBTLE);
        if (h != null) {
            text(
                    g,
                    (h.count() > 0 ? "CDS   " : "载具   ") + compact(h.carriage()),
                    9,
                    HEIGHT - 14,
                    SUBTLE);
            var data = menu.sample(active);
            if (data != null) {
                var row =
                        selection == null
                                ? null
                                : rows().stream()
                                        .filter(r -> r.bus == active && selection.equals(r.id))
                                        .findFirst()
                                        .orElse(null);
                String details =
                        row == null
                                ? ("端子 " + data.ends().size() + "     设备 " + data.devices().size())
                                : row.name + "   " + compact(row.id) + "   " + row.info;
                right(g, clip(details, 345), WIDTH - 9, HEIGHT - 14, TEXT);
            }
        }
    }

    private List<Row> rows() {
        var rows = new ArrayList<Row>();
        for (var type : instruments.keySet()) {
            var s = menu.sample(type);
            if (s == null) continue;
            rows.add(new Row(type, null, type.name, "", TEXT, false));
            if (!expanded.contains(type)) continue;
            for (var port : s.ends()) {
                String title =
                        (port.front() ? "前端" : "后端")
                                + (type.line.valve() ? "塞门" : type.line.mechanical() ? "车钩" : "插座");
                String state = TerminalMeter.status(type, port);
                rows.add(
                        new Row(
                                type,
                                port.id(),
                                title,
                                state + "   " + port.pos().toShortString(),
                                TerminalMeter.tint(type, port),
                                true));
            }
            for (var device : s.devices())
                rows.add(new Row(type, device.id(), device.label(), device.state(), TEXT, false));
        }
        return rows;
    }

    private final class Tree extends MeterPanel {
        void press(int x, int y) {
            var list = rows();
            int index = (y - START) / ROW_HEIGHT + offset;
            if (y < START || index >= list.size() || index >= offset + VISIBLE) return;
            var row = list.get(index);
            if (row.id == null) {
                if (x < 19 || active == row.bus) {
                    if (!expanded.remove(row.bus)) expanded.add(row.bus);
                    if (x < 19 && active != row.bus && hasChildren(row.bus)) return;
                } else {
                    expanded.remove(active);
                    expanded.add(row.bus);
                }
            }
            if (row.end && instruments.get(row.bus) instanceof AirMeter air) air.show(row.id);
            selection = row.id;
            active = row.bus;
        }

        void wheel(int step) {
            offset = Math.clamp(offset + step * 2, 0, Math.max(0, rows().size() - VISIBLE));
        }

        void draw(GuiGraphics g, int mx, int my) {
            var list = rows();
            offset = Math.clamp(offset, 0, Math.max(0, list.size() - VISIBLE));
            header(g, TREE, "车载总线");
            right(
                    g,
                    Long.toString(list.stream().filter(r -> r.id == null).count()),
                    TREE - 9,
                    5,
                    SUBTLE);
            for (int i = 0; i < VISIBLE && i + offset < list.size(); i++) {
                var row = list.get(i + offset);
                int y = START + i * ROW_HEIGHT;
                boolean over = mx >= 0 && mx < TREE && my >= y && my < y + ROW_HEIGHT;
                boolean selected = row.bus == active && Objects.equals(row.id, selection);
                if (selected || over) rect(g, 1, y, TREE - 4, ROW_HEIGHT, selected ? BLUE : HOVER);
                int ink = selected ? 0xffffffff : TEXT;
                if (row.id == null) {
                    if (i + offset + 1 < list.size() && list.get(i + offset + 1).id != null)
                        rect(g, 10, y + 10, 1, ROW_HEIGHT - 10, RULE);
                    if (hasChildren(row.bus)) {
                        border(g, 6, y + 2, 9, 9, ink, ink);
                        rect(g, 8, y + 6, 5, 1, ink);
                        if (!expanded.contains(row.bus)) rect(g, 10, y + 4, 1, 5, ink);
                    }
                    text(g, row.bus.code, 21, y + 3, selected ? ink : SUBTLE);
                    text(g, clip(row.name, TREE - 56), 50, y + 3, ink);
                } else {
                    boolean last =
                            i + offset + 1 == list.size() || list.get(i + offset + 1).id == null;
                    rect(g, 10, y, 1, last ? 7 : ROW_HEIGHT, RULE);
                    rect(g, 10, y + 6, 10, 1, RULE);
                    text(g, clip(row.name, row.end ? 74 : TREE - 31), 24, y + 3, ink);
                    if (row.end)
                        right(
                                g,
                                row.info.split("   ")[0],
                                TREE - 8,
                                y + 3,
                                selected ? ink : row.color);
                }
            }
            scroll(g, TREE - 3, START, ROW_HEIGHT * VISIBLE, offset, list.size(), VISIBLE);
        }

        private boolean hasChildren(VehicleBus bus) {
            var sample = menu.sample(bus);
            return !sample.devices().isEmpty() || !sample.ends().isEmpty();
        }
    }
}
