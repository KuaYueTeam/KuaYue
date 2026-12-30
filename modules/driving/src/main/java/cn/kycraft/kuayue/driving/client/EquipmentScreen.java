package cn.kycraft.kuayue.driving.client;

import cn.kycraft.kuayue.driving.BuiltinDevices;
import cn.kycraft.kuayue.driving.CircuitPanelState;
import cn.kycraft.kuayue.driving.EquipmentContainer;
import cn.kycraft.kuayue.driving.EquipmentContainer.Form;
import cn.kycraft.kuayue.driving.EquipmentPackets;
import cn.kycraft.kuayue.driving.EquipmentPackets.Slot;
import cn.kycraft.lattice.content.equipment.InstalledDevice.Lamp;
import cn.kycraft.lattice.core.ui.SharedAttachment;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Native item handling for a vertical rack, independent cab instruments or a fixed device. */
final class EquipmentScreen extends AbstractContainerScreen<EquipmentContainer> {
    private static final int INK = 0xff404040;
    private final List<Control> controls = new ArrayList<>();

    EquipmentScreen(EquipmentContainer menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = menu.width();
        imageHeight = menu.height();
        titleLabelX = 7;
        titleLabelY = 4;
        inventoryLabelX = menu.getSlot(menu.capacity).x;
        inventoryLabelY = menu.inventoryY() - 12;
    }

    @Override
    protected void init() {
        super.init();
        controls.clear();
        for (int i = 0; i < menu.capacity; i++) {
            var slot = menu.getSlot(i);
            int x = leftPos + slot.x, y = topPos + slot.y;
            int wire = x + (menu.form == Form.CAB ? 50 : 139);
            controls.add(addRenderableWidget(new Control(i, Icon.LOCK, x - 19, y)));
            controls.add(addRenderableWidget(new Control(i, Icon.WIRE, wire, y)));
            controls.add(addRenderableWidget(new Control(i, Icon.SETTINGS, wire + 19, y)));
        }
    }

    private static Component text(String key) {
        return Component.translatable("gui.kuayue.vehicle_equipment." + key);
    }

    private void send(Slot unit, String action) {
        PacketDistributor.sendToServer(new EquipmentPackets.Action(menu.containerId,
                action, unit.slot(), unit.device(), SharedAttachment.requestKey()));
    }

    private void press(int index, Icon icon) {
        var row = menu.row(index);
        if (row == null || row.device() == null || !menu.getCarried().isEmpty()) return;
        if (icon == Icon.LOCK) {
            send(row, row.locked() ? "unlock" : "lock");
        } else if (icon == Icon.SETTINGS) {
            if (menu.controllerView() != null) minecraft.pushGuiLayer(new CircuitSwitchPanel(menu));
            else if (!row.selector().isEmpty()) minecraft.pushGuiLayer(new Settings(row));
        }
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float tick) {
        for (var control : controls) control.update();
        super.render(g, mx, my, tick);
        renderTooltip(g, mx, my);
        if (!menu.getCarried().isEmpty()) return;
        for (var unit : menu.view().slots()) {
            if (unit.device() == null) continue;
            int i = unit.slot();
            var slot = menu.getSlot(i);
            boolean overPlate = menu.form == Form.CAB
                    ? isHovering(slot.x - 19, slot.y - 19, 104, 16, mx, my)
                    : isHovering(44, slot.y, 117, plateHeight(i), mx, my);
            if (!overPlate) continue;
            List<Component> lines = new ArrayList<>();
            lines.add(Component.literal(unit.title()));
            if (BuiltinDevices.HOST.id().equals(unit.type()))
                lines.add(Component.literal(CircuitPanelState.shortHostId(unit.device())));
            String message = unit.status().message();
            lines.add(message.isBlank() ? text(unit.status().lamp().name().toLowerCase(Locale.ROOT))
                    : Component.literal(message));
            if (!unit.selector().isBlank()) lines.add(Component.literal(unit.selector()));
            g.renderComponentTooltip(font, lines, mx, my);
            break;
        }
    }

    private int plateHeight(int i) {
        int end = i + 1;
        while (end < menu.capacity && menu.row(end) == null) end++;
        return 18 * (end - i) - 2;
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mx, int my) {
        g.drawString(font, title, titleLabelX, titleLabelY, INK, false);
        if (menu.form != Form.RACK)
            g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, INK, false);
    }

    @Override
    protected void renderBg(GuiGraphics g, float tick, int mx, int my) {
        panel(g, leftPos, topPos, imageWidth, imageHeight);
        for (var slot : menu.slots) {
            if (!slot.isActive()) continue;
            int x = leftPos + slot.x, y = topPos + slot.y;
            boolean target = slot.index < menu.capacity && menu.fits(slot.index, menu.getCarried());
            inset(g, x - 1, y - 1, 18, 18, target ? 0xff7b9973 : 0xff8b8b8b);
            if (slot.index >= menu.capacity) continue;
            var row = menu.row(slot.index);
            if (menu.form == Form.CAB) {
                plate(g, row, x - 19, y - 19, 104, 16);
            } else {
                int h = plateHeight(slot.index);
                plate(g, row, leftPos + 44, y, 117, h);
                if (h > 16) {
                    String span = (h + 2) / 18 + "U";
                    g.drawString(font, span, x + 8 - font.width(span) / 2, y + 22, INK, false);
                }
            }
        }
    }

    private void plate(GuiGraphics g, Slot row, int x, int y, int w, int h) {
        boolean installed = row.device() != null;
        inset(g, x, y, w, h, installed ? 0xff42474b : 0xffababab);
        if (!installed) return;
        int max = w - 26;
        String name = row.title();
        if (font.width(name) > max) name = font.plainSubstrByWidth(name, max - font.width("…")) + "…";
        g.drawString(font, name, x + 4, y + 4, 0xffffffff, false);
        if (h > 16) {
            String data = row.selector();
            boolean multipleHosts = BuiltinDevices.HOST.id().equals(row.type()) && menu.view().slots()
                    .stream().anyMatch(s -> s.slot() != row.slot() && row.type().equals(s.type()));
            if (multipleHosts) data += "  " + CircuitPanelState.shortHostId(row.device());
            else if (!row.status().message().isBlank()) data += "  " + row.status().message();
            g.drawString(font, font.plainSubstrByWidth(data.strip(), w - 8), x + 4, y + 21, 0xffc4cacc, false);
        }
        int lx = x + w - 20, ly = y + 5;
        var lamp = row.status().lamp();
        light(g, lx, ly, lamp == Lamp.READY ? 0xff74f576 : 0xff405943);
        light(g, lx + 6, ly, lamp == Lamp.ACTIVE ? 0xffffd658 : 0xff62553b);
        light(g, lx + 12, ly, lamp == Lamp.FAULT ? 0xffff5345 : 0xff693f3e);
    }

    static void light(GuiGraphics g, int x, int y, int color) {
        g.fill(x, y, x + 5, y + 5, 0xff242729);
        g.fill(x + 1, y + 1, x + 4, y + 4, color);
        g.fill(x + 1, y + 1, x + 3, y + 2, 0x4dffffff);
    }

    static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x + 2, y, x + w - 2, y + h, 0xff000000);
        g.fill(x, y + 2, x + w, y + h - 2, 0xff000000);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xff000000);
        g.fill(x + 1, y + 3, x + w - 1, y + h - 3, 0xff555555);
        g.fill(x + 3, y + 1, x + w - 3, y + h - 1, 0xff555555);
        g.fill(x + 2, y + 2, x + w - 2, y + h - 2, 0xff555555);
        g.fill(x + 1, y + 3, x + 3, y + h - 3, 0xffffffff);
        g.fill(x + 3, y + 1, x + w - 3, y + 3, 0xffffffff);
        g.fill(x + 2, y + 2, x + 3, y + 3, 0xffffffff);
        g.fill(x + 3, y + 3, x + w - 3, y + h - 3, 0xffc6c6c6);
    }

    static void inset(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w - 1, y + h - 1, 0xff373737);
        g.fill(x + 1, y + 1, x + w, y + h, 0xffffffff);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, color);
    }

    private enum Icon { LOCK, WIRE, SETTINGS }

    private final class Control extends Button {
        private final int index;
        private final Icon icon;
        private String label = "";
        private boolean installed, locked;

        Control(int index, Icon icon, int x, int y) {
            super(x, y, 16, 16, Component.empty(), b -> press(index, icon), DEFAULT_NARRATION);
            this.index = index;
            this.icon = icon;
        }

        void update() {
            var row = menu.row(index);
            visible = row != null;
            installed = visible && row.device() != null;
            locked = installed && row.locked();
            active = installed && menu.getCarried().isEmpty() && switch (icon) {
                case WIRE -> false;
                case LOCK -> menu.form != Form.FIXED;
                case SETTINGS -> !row.selector().isEmpty() || menu.controllerView() != null;
            };
            String key = switch (icon) {
                case LOCK -> menu.form == Form.FIXED ? "fixed" : locked ? "unlock" : "lock";
                case WIRE -> "wire";
                case SETTINGS -> "settings";
            };
            if (!label.equals(key)) {
                label = key;
                setMessage(text(key));
                setTooltip(Tooltip.create(getMessage()));
            }
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mx, int my, float tick) {
            if (installed) {
                super.renderWidget(g, mx, my, tick);
                return;
            }
            // Keep the item well visually dominant until it contains a device.
            int x = getX(), y = getY();
            g.fill(x, y, x + 16, y + 16, 0xffbcbcbc);
            renderString(g, font, 0);
        }

        @Override
        public void renderString(GuiGraphics g, net.minecraft.client.gui.Font font, int color) {
            int x = getX() + 2, y = getY() + 2;
            int ink = !installed ? 0xff929292 : active ? 0xff262525 : 0xff454545;
            int face = !installed ? 0xffbcbcbc : active ? 0xfff1f2f1 : 0xff9b9b9b;
            switch (icon) {
                case LOCK -> {
                    int arch = x + (locked ? 2 : 4);
                    g.fill(arch, y + 1, arch + 7, y + 7, ink);
                    g.fill(arch + 1, y, arch + 6, y + 2, ink);
                    g.fill(arch + 2, y + 2, arch + 5, y + 6, installed ? 0xff747474 : face);
                    if (!locked) g.fill(arch + 5, y + 4, arch + 7, y + 6, installed ? 0xff747474 : face);
                    g.fill(x + 1, y + 5, x + 11, y + 12, ink);
                    g.fill(x + 2, y + 6, x + 10, y + 11, locked && menu.form != Form.FIXED ? 0xffffc944 : face);
                    g.fill(x + 5, y + 7, x + 7, y + 10, ink);
                }
                case WIRE -> {
                    int tint = installed ? face : ink;
                    g.fill(x + 3, y + 2, x + 5, y + 7, tint);
                    g.fill(x + 7, y + 2, x + 9, y + 7, tint);
                    g.fill(x + 2, y + 5, x + 10, y + 8, tint);
                    g.fill(x + 3, y + 8, x + 9, y + 9, tint);
                    g.fill(x + 5, y + 9, x + 7, y + 12, tint);
                }
                case SETTINGS -> {
                    int tint = installed ? face : ink;
                    g.fill(x + 5, y, x + 7, y + 12, tint);
                    g.fill(x, y + 5, x + 12, y + 7, tint);
                    for (int dx = 2; dx <= 8; dx += 6)
                        for (int dy = 2; dy <= 8; dy += 6)
                            g.fill(x + dx, y + dy, x + dx + 2, y + dy + 2, tint);
                    g.fill(x + 3, y + 3, x + 9, y + 9, tint);
                    g.fill(x + 4, y + 2, x + 8, y + 10, tint);
                    g.fill(x + 2, y + 4, x + 10, y + 8, tint);
                    g.fill(x + 5, y + 4, x + 7, y + 8, installed ? ink : face);
                    g.fill(x + 4, y + 5, x + 8, y + 7, installed ? ink : face);
                }
            }
        }
    }

    /** Keep the underlying inventory open; all setting values still come from the physical unit. */
    private final class Settings extends Screen {
        private final Slot unit;
        private Button mode;
        private int x, y, w, h;

        Settings(Slot unit) {
            super(Component.literal(unit.title()));
            this.unit = unit;
        }

        private Slot current() {
            var row = menu.row(unit.slot());
            return row != null && unit.device().equals(row.device()) ? row : null;
        }

        @Override
        protected void init() {
            // Leave space for all gauges to reach three or four digits after opening.
            int lines = (int) menu.view().rows().stream().filter(s -> !s.isBlank()).count();
            w = Math.min(width - 8, lines == 0 ? 180 : 272);
            h = 76 + lines * 12;
            x = (width - w) / 2;
            y = (height - h) / 2;
            mode = addRenderableWidget(Button.builder(Component.empty(), button -> send(unit, "operate"))
                    .bounds(x + 8, y + 19, w - 16, 20).build());
            addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose())
                    .bounds((width - 100) / 2, y + h - 28, 100, 20).build());
        }

        @Override
        public void tick() {
            if (current() == null) onClose();
        }

        @Override
        public boolean isPauseScreen() { return false; }

        @Override
        public void onClose() { minecraft.popGuiLayer(); }

        @Override
        public void renderBackground(GuiGraphics g, int mx, int my, float tick) {
            renderTransparentBackground(g);
            panel(g, x, y, w, h);
            var row = current();
            if (row == null) return;
            g.drawString(font, font.plainSubstrByWidth(row.title(), w - 16), x + 8, y + 6, INK, false);
            mode.setMessage(text("selector").copy().append("  ").append(row.selector()));
            int line = y + 44;
            for (var s : menu.view().rows()) {
                if (s.isBlank()) continue;
                g.drawString(font, s, x + 8, line, INK, false);
                line += 12;
            }
        }
    }
}
