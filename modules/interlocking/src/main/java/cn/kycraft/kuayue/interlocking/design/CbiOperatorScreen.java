package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.client.ui.ComputerSkin;
import cn.kycraft.kuayue.interlocking.design.CbiOperatorPackets.Op;
import cn.kycraft.kuayue.interlocking.design.CbiScreenLayout.ButtonWidget;
import cn.kycraft.kuayue.interlocking.design.CbiScreenLayout.PointWidget;
import cn.kycraft.kuayue.interlocking.design.CbiScreenLayout.ScreenPage;
import cn.kycraft.kuayue.interlocking.design.CbiScreenLayout.SectionWidget;
import cn.kycraft.kuayue.interlocking.design.CbiScreenLayout.SignalWidget;
import cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.PortBindingDescriptor;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.Role;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.StandardPortId;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.PointPosition;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.StationTelemetrySnapshot;

import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;

import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;

import org.lwjgl.glfw.GLFW;

import java.util.*;

/**
 * Client-side CBI operator screen hosted inside a workstation computer monitor.
 *
 * <p>Implements single-mouse prefix arming (8s flashing hold for {@code ZRA}/{@code ZDA}/{@code
 * ZFA} without sending any server pulse until the target button is clicked), read-only repeater
 * enforcement, real telemetry rendering, port audit warnings, and offline gray-out.
 */
final class CbiOperatorScreen {
    static final int PREFIX_ARM_TICKS = 160; // 8 seconds at 20 TPS

    private record HostEntry(UUID id, String name, String kind, boolean online) {
        String label() {
            return (online ? "● " : "○ ") + name;
        }
    }

    private final Player player;
    private final UIElement root = new UIElement();
    private final Selector<String> hostSelector = new Selector<>();
    private final Selector<String> screenSelector = new Selector<>();
    private final UIElement pageTabs = new UIElement();
    private final Label statusLabel = new Label();
    private final Label auditLabel = new Label();
    private final Label modeBadge = new Label();
    private final SchematicCanvas canvas;

    private final List<HostEntry> hosts = new ArrayList<>();
    private final List<String> hostLabels = new ArrayList<>();
    private final List<String> screenFiles = new ArrayList<>();
    private UUID selectedHostId;
    private boolean hostOnline;
    private List<PortBindingDescriptor> availablePorts = List.of();
    private CbiScreenLayout layout;
    private int activePageIndex;
    private StationTelemetrySnapshot telemetry =
            new StationTelemetrySnapshot(
                    List.of(), List.of(), List.of(), List.of(), List.of(), false, Set.of());
    private List<String> portIssues = List.of();
    private CompoundTag lastTag;
    private long tickCount;
    private boolean suppressingSelectors;

    // Single-mouse prefix arming state (no packet sent while armed!)
    private StandardPortId armedPrefix;
    private String armedPrefixLabel = "";
    private long armedUntilTick;

    private CbiOperatorScreen(Player player) {
        this.player = player;
        this.canvas = new SchematicCanvas();
    }

    static ModularUI build(Player player) {
        return new CbiOperatorScreen(player).create();
    }

    private ModularUI create() {
        int rim = 8;
        var monitor = new UIElement();
        monitor.layout(
                l ->
                        l.widthPercent(100)
                                .heightPercent(100)
                                .paddingAll(rim)
                                .paddingBottom(rim + rim / 2));
        monitor.style(
                s ->
                        s.backgroundTexture(
                                (g, mx, my, x, y, w, h, tick) -> {
                                    int rw = Math.round(w), rh = Math.round(h);
                                    int drawRim =
                                            Math.max(
                                                    0,
                                                    Math.min(
                                                            rim,
                                                            Math.min((rw - 1) / 2, (rh - 1) / 3)));
                                    new ComputerSkin.Monitor(
                                                    Math.round(x) + drawRim,
                                                    Math.round(y) + drawRim,
                                                    Math.max(1, rw - 2 * drawRim),
                                                    Math.max(1, rh - 2 * drawRim - drawRim / 2),
                                                    1,
                                                    drawRim)
                                            .draw(g);
                                }));

        root.layout(l -> l.widthPercent(100).heightPercent(100).flexDirection(FlexDirection.COLUMN));
        root.style(s -> s.backgroundTexture(new ColorRectTexture(0xff14181e)));

        // Top toolbar
        var bar = new UIElement();
        bar.layout(
                l ->
                        l.widthPercent(100)
                                .height(22)
                                .flexDirection(FlexDirection.ROW)
                                .alignItems(AlignItems.CENTER)
                                .gapAll(4)
                                .paddingHorizontal(6));
        bar.style(s -> s.backgroundTexture(new ColorRectTexture(0xff1e2630)));

        hostSelector.setOnValueChanged(
                val -> {
                    if (suppressingSelectors) return;
                    int idx = hostLabels.indexOf(val);
                    if (idx >= 0 && idx < hosts.size()) {
                        clearArm();
                        send(Op.SELECT_HOST, hosts.get(idx).id().toString(), "", false);
                    }
                });
        screenSelector.setOnValueChanged(
                val -> {
                    if (suppressingSelectors || val == null || val.isBlank()) return;
                    clearArm();
                    send(Op.LOAD_SCREEN, val, "", false);
                });
        var tempBtn =
                new Button()
                        .setText("测绘临时图", false)
                        .setOnClick(
                                e -> {
                                    clearArm();
                                    send(Op.GENERATE_TEMP_SCREEN, "", "", false);
                                });
        var refreshBtn =
                new Button()
                        .setText("刷新", false)
                        .setOnClick(e -> send(Op.REFRESH, "", "", false));
        var closeBtn =
                new Button().setText("关闭", false).setOnClick(e -> player.closeContainer());

        bar.addChildren(
                hostSelector.layout(l -> l.width(150).height(16)),
                screenSelector.layout(l -> l.width(130).height(16)),
                tempBtn.layout(l -> l.width(72).height(16)),
                refreshBtn.layout(l -> l.width(38).height(16)),
                modeBadge.layout(l -> l.width(64).height(14)),
                new UIElement().layout(l -> l.flex(1)),
                closeBtn.layout(l -> l.width(38).height(16)));

        // Page tabs + port audit strip
        var tabBar = new UIElement();
        tabBar.layout(
                l ->
                        l.widthPercent(100)
                                .height(18)
                                .flexDirection(FlexDirection.ROW)
                                .alignItems(AlignItems.CENTER)
                                .gapAll(4)
                                .paddingHorizontal(6));
        tabBar.style(s -> s.backgroundTexture(new ColorRectTexture(0xff192028)));
        pageTabs.layout(l -> l.flexDirection(FlexDirection.ROW).gapAll(3).flex(1));
        auditLabel.layout(l -> l.height(14));
        tabBar.addChildren(pageTabs, auditLabel);

        // Status strip
        var foot = new UIElement();
        foot.layout(
                l ->
                        l.widthPercent(100)
                                .height(16)
                                .flexDirection(FlexDirection.ROW)
                                .alignItems(AlignItems.CENTER)
                                .paddingHorizontal(6));
        foot.style(s -> s.backgroundTexture(new ColorRectTexture(0xff1e2630)));
        statusLabel.setText(Component.literal("正在连接联锁宿主…"));
        foot.addChild(statusLabel.layout(l -> l.flex(1)));

        root.addChildren(bar, tabBar, canvas.layout(l -> l.flex(1).widthPercent(100)), foot);
        monitor.addChild(root);

        root.addEventListener(UIEvents.TICK, e -> tick());
        root.addEventListener(
                UIEvents.KEY_DOWN,
                e -> {
                    if (e.keyCode == GLFW.GLFW_KEY_ESCAPE && armedPrefix != null) {
                        clearArm();
                        statusLabel.setText(Component.literal("已取消前缀预选"));
                        e.hasHandler = true;
                        e.stopPropagation();
                    }
                },
                true);

        send(Op.REFRESH, "", "", false);
        return ModularUI.of(UI.of(monitor, StylesheetManager.GDP), player)
                .shouldCloseOnKeyInventory(false);
    }

    private void send(Op op, String a1, String a2, boolean flag) {
        CbiOperatorPackets.send(player.containerMenu.containerId, op, a1, a2, flag);
    }

    private void clearArm() {
        armedPrefix = null;
        armedPrefixLabel = "";
        armedUntilTick = 0;
    }

    private void tick() {
        tickCount++;
        if (armedPrefix != null && tickCount >= armedUntilTick) {
            clearArm();
            statusLabel.setText(Component.literal("前缀预选已超时取消"));
        }
        var tag = CbiOperatorMenu.VIEW.get(CbiOperatorMenu.VIEW_ID);
        if (tag != null && tag != lastTag) {
            lastTag = tag;
            applySync(tag);
        }
        if (tickCount % 5 == 0) {
            send(Op.REFRESH, "", "", false);
        }
    }

    private void applySync(CompoundTag tag) {
        String status = tag.getString("Status");
        boolean err = tag.getBoolean("StatusError");
        if (armedPrefix == null && !status.isEmpty()) {
            statusLabel.setText(Component.literal(status).withColor(err ? 0xff7070 : 0xd0e4f0));
        }

        hosts.clear();
        hostLabels.clear();
        for (var el : tag.getList("Hosts", Tag.TAG_COMPOUND)) {
            var ht = (CompoundTag) el;
            var entry =
                    new HostEntry(
                            ht.getUUID("Id"),
                            ht.getString("Name"),
                            ht.getString("Kind"),
                            ht.getBoolean("Online"));
            hosts.add(entry);
            hostLabels.add(entry.label());
        }
        selectedHostId = tag.hasUUID("SelectedHost") ? tag.getUUID("SelectedHost") : null;
        hostOnline = tag.getBoolean("HostOnline");

        screenFiles.clear();
        for (var el : tag.getList("ScreenFiles", Tag.TAG_STRING)) {
            screenFiles.add(el.getAsString());
        }
        String selectedScreen = tag.getString("SelectedScreen");

        suppressingSelectors = true;
        try {
            hostSelector.setCandidates(hostLabels.isEmpty() ? List.of("(无已连宿主)") : hostLabels);
            if (selectedHostId != null) {
                for (var h : hosts) {
                    if (h.id().equals(selectedHostId)) {
                        hostSelector.setSelected(h.label(), false);
                        break;
                    }
                }
            }
            screenSelector.setCandidates(
                    screenFiles.isEmpty() ? List.of("(无画面文件)") : screenFiles);
            if (!selectedScreen.isEmpty() && screenFiles.contains(selectedScreen)) {
                screenSelector.setSelected(selectedScreen, false);
            }
        } finally {
            suppressingSelectors = false;
        }

        availablePorts =
                CbiOperatorPackets.readPortBindings(tag.getList("AvailablePorts", Tag.TAG_COMPOUND));
        telemetry = CbiOperatorPackets.readTelemetry(tag.getCompound("Telemetry"));
        portIssues =
                CbiOperatorPackets.readIssueMessages(tag.getList("PortIssues", Tag.TAG_COMPOUND));

        if (tag.contains("ScreenLayout", Tag.TAG_COMPOUND)) {
            layout = CbiScreenCodec.decodeNbt(tag.getCompound("ScreenLayout"));
            if (activePageIndex >= layout.pages().size()) activePageIndex = 0;
            rebuildPageTabs();
        }
        if (layout != null && layout.readOnly()) {
            modeBadge.setText(Component.literal("只读复示").withColor(0xffd066));
        } else {
            modeBadge.setText(Component.literal("控制模式").withColor(0x66e088));
        }
        if (!portIssues.isEmpty()) {
            auditLabel.setText(
                    Component.literal("⚠ 端口异常 " + portIssues.size() + " 项").withColor(0xff8060));
        } else if (layout != null) {
            auditLabel.setText(Component.literal("端口校核正常").withColor(0x70d890));
        } else {
            auditLabel.setText(Component.literal(""));
        }
    }

    private void rebuildPageTabs() {
        pageTabs.clearAllChildren();
        if (layout == null) return;
        for (int i = 0; i < layout.pages().size(); i++) {
            int idx = i;
            var p = layout.pages().get(i);
            var b =
                    new Button()
                            .setText(p.title(), false)
                            .setOnClick(
                                    e -> {
                                        activePageIndex = idx;
                                        rebuildPageTabs();
                                    });
            b.buttonStyle(
                    s ->
                            s.baseTexture(
                                            new ColorRectTexture(
                                                    idx == activePageIndex
                                                            ? 0xff3b5b78
                                                            : 0xff28313b))
                                    .hoverTexture(new ColorRectTexture(0xff4c6f8e)));
            b.layout(l -> l.height(14).paddingHorizontal(6));
            pageTabs.addChild(b);
        }
    }

    private void onButtonClicked(ButtonWidget btn) {
        if (layout != null && layout.readOnly()) {
            statusLabel.setText(Component.literal("只读复示画面禁止操作").withColor(0xffd066));
            return;
        }
        if (!hostOnline) {
            statusLabel.setText(Component.literal("通信中断，无法下发操作").withColor(0xff7070));
            return;
        }
        // Prefix arming flow: clicking ZRA/ZDA/ZFA arms locally without sending any packet!
        if (armedPrefix == null && (btn.prefixCapable() || CbiScreenLayout.isPrefixRole(btn.port().role()))) {
            armedPrefix = btn.port();
            armedPrefixLabel = btn.label();
            armedUntilTick = tickCount + PREFIX_ARM_TICKS;
            statusLabel.setText(
                    Component.literal("预选挂起 [" + armedPrefixLabel + "]，请点击目标按钮（右键/ESC 取消）")
                            .withColor(0xffe066));
            return;
        }
        if (armedPrefix != null) {
            var prefix = armedPrefix;
            String prefixLabel = armedPrefixLabel;
            clearArm();
            if (prefix.equals(btn.port())) {
                statusLabel.setText(Component.literal("已取消前缀预选"));
                return;
            }
            if (btn.requiresSealConfirm()
                    || StandardPorts.PortBindingDescriptor.isSealConfirmPort(btn.port())) {
                confirmSeal(
                        "确认破封执行组合操作：" + prefixLabel + " + " + btn.label() + "？",
                        () -> send(Op.COMBO, prefix.encode(), btn.port().encode(), true));
            } else {
                send(Op.COMBO, prefix.encode(), btn.port().encode(), false);
            }
            return;
        }
        if (btn.maintained()) {
            boolean nextLocked = !isLatched(btn.port());
            send(Op.LATCH, btn.port().encode(), "", nextLocked);
            return;
        }
        if (btn.requiresSealConfirm()
                || StandardPorts.PortBindingDescriptor.isSealConfirmPort(btn.port())) {
            confirmSeal(
                    "确认破封操作：" + btn.label() + "？",
                    () -> send(Op.PRESS, btn.port().encode(), "", true));
            return;
        }
        send(Op.PRESS, btn.port().encode(), "", false);
    }

    private boolean isLatched(StandardPortId port) {
        if (!telemetry.online()) return false;
        return switch (port) {
            case StandardPorts.PointPort p ->
                    telemetry
                            .point(p.forkId())
                            .map(s -> s.singleLocked() == Value.ON)
                            .orElse(false);
            case StandardPorts.ZonePort z ->
                    telemetry
                            .zone(z.forkIds())
                            .map(s -> z.role() == Role.YZSA && s.yzsj() == Value.ON)
                            .orElse(false);
            default -> false;
        };
    }

    private void confirmSeal(String message, Runnable onConfirm) {
        Dialog.showCheckBox(
                        "破封确认",
                        message,
                        ok -> {
                            if (ok) onConfirm.run();
                        })
                .show(root);
    }

    private final class SchematicCanvas extends UIElement {
        private double scale = 1.0, offX = 0.0, offY = 0.0;

        SchematicCanvas() {
            style(s -> s.backgroundTexture(new ColorRectTexture(0xff0d1117)));
            addEventListener(
                    UIEvents.MOUSE_DOWN,
                    e -> {
                        if (e.button == 1 && armedPrefix != null) {
                            clearArm();
                            statusLabel.setText(Component.literal("已取消前缀预选"));
                            e.hasHandler = true;
                            e.stopPropagation();
                            return;
                        }
                        if (e.button != 0 || layout == null || layout.pages().isEmpty()) return;
                        var page = layout.pages().get(activePageIndex);
                        double lx = (e.x - getPositionX() - offX) / scale;
                        double ly = (e.y - getPositionY() - offY) / scale;
                        for (var btn : page.buttons()) {
                            if (!btn.visible()) continue;
                            if (Math.abs(lx - btn.x()) <= 18 && Math.abs(ly - btn.y()) <= 11) {
                                onButtonClicked(btn);
                                e.hasHandler = true;
                                e.stopPropagation();
                                return;
                            }
                        }
                    });
        }

        @Override
        public void drawBackgroundTexture(com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext ctx) {
            super.drawBackgroundTexture(ctx);
            GuiGraphics g = ctx.graphics;
            float x = getPositionX(), y = getPositionY(), w = getSizeWidth(), h = getSizeHeight();
            if (layout == null || layout.pages().isEmpty()) {
                g.drawCenteredString(
                        Minecraft.getInstance().font,
                        "请选择或生成 CBI 操表画面",
                        Math.round(x + w / 2),
                        Math.round(y + h / 2),
                        0xff8c9aa8);
                return;
            }
            ScreenPage page = layout.pages().get(activePageIndex);
            scale = Math.min(w / page.canvasWidth(), h / page.canvasHeight());
            offX = (w - page.canvasWidth() * scale) / 2.0;
            offY = (h - page.canvasHeight() * scale) / 2.0;
            var font = Minecraft.getInstance().font;
            boolean online = hostOnline && telemetry.online();

            // Sections
            for (SectionWidget sec : page.sections()) {
                if (!sec.visible() || sec.polyline().size() < 2) continue;
                var snap = telemetry.section(sec.sectionId()).orElse(null);
                int color = sectionColor(online, snap);
                for (int i = 0; i + 1 < sec.polyline().size(); i++) {
                    var a = sec.polyline().get(i);
                    var b = sec.polyline().get(i + 1);
                    drawLine(
                            g,
                            sx(x, a.x()),
                            sy(y, a.y()),
                            sx(x, b.x()),
                            sy(y, b.y()),
                            color,
                            3);
                }
            }

            // Points
            for (PointWidget pt : page.points()) {
                if (!pt.visible()) continue;
                var snap = telemetry.point(pt.forkId()).orElse(null);
                int px = sx(x, pt.x()), py = sy(y, pt.y());
                int color = pointColor(online, snap);
                g.fill(px - 4, py - 4, px + 4, py + 4, color);
                if (pt.groupForks().size() > 1) {
                    g.renderOutline(px - 6, py - 6, 12, 12, 0xff5ac8fa);
                }
                g.drawString(font, pt.label(), px - 10, py + 6, online ? 0xffcfd8e3 : 0xff6e7781, false);
            }

            // Signals
            for (SignalWidget sig : page.signals()) {
                if (!sig.visible()) continue;
                var snap = telemetry.signal(sig.signalId()).orElse(null);
                int px = sx(x, sig.x()), py = sy(y, sig.y());
                drawSignalAspect(g, px, py, online, snap);
                g.drawString(font, sig.label(), px - 8, py + 6, online ? 0xffe6edf3 : 0xff6e7781, false);
            }

            // Buttons
            boolean flash = (tickCount / 6) % 2 == 0;
            for (ButtonWidget btn : page.buttons()) {
                if (!btn.visible()) continue;
                int bx = sx(x, btn.x()), by = sy(y, btn.y());
                boolean isArmed = armedPrefix != null && armedPrefix.equals(btn.port());
                boolean readOnly = layout.readOnly();
                int fill;
                if (!online) fill = 0xff2b3036;
                else if (isArmed) fill = flash ? 0xffe6b800 : 0xff665200;
                else if (readOnly) fill = 0xff2d333b;
                else if (btn.requiresSealConfirm()) fill = 0xff6e2b2b;
                else if (btn.prefixCapable()) fill = 0xff704b1a;
                else if (btn.maintained()) fill = 0xff2f4a6b;
                else fill = 0xff2d543c;
                g.fill(bx - 16, by - 7, bx + 16, by + 7, fill);
                g.renderOutline(bx - 16, by - 7, 32, 14, isArmed ? 0xfffff066 : 0xff6e7b8b);
                String shortTxt =
                        btn.label().length() > 6 ? btn.port().role().name() : btn.label();
                g.drawCenteredString(
                        font, shortTxt, bx, by - 4, online ? 0xffffffff : 0xff8b949e);
            }

            // Block / alarm band
            for (var blk : page.blocks()) {
                if (!blk.visible()) continue;
                var bSnap = telemetry.block(blk.gateId()).orElse(null);
                int bx = sx(x, blk.x()), by = sy(y, blk.y());
                g.fill(bx - 30, by - 12, bx + 30, by + 12, online ? 0xff1f2833 : 0xff252a30);
                g.renderOutline(bx - 30, by - 12, 60, 24, online ? 0xff5a6a7c : 0xff444b54);
                g.drawCenteredString(font, blk.label(), bx, by - 9, online ? 0xffd0e0f0 : 0xff77808a);
                if (online && bSnap != null && bSnap.online()) {
                    int dot =
                            bSnap.axleOccupied() == Value.ON
                                    ? 0xffff3b30
                                    : bSnap.axleClear() == Value.ON
                                            ? 0xff30d158
                                            : bSnap.bell() == Value.ON
                                                    ? 0xffffd60a
                                                    : 0xff6e7b8b;
                    g.fill(bx - 4, by + 2, bx + 4, by + 8, dot);
                }
            }

            // Offline / UNKNOWN banner
            if (!online) {
                g.fill(Math.round(x + 12), Math.round(y + 8), Math.round(x + w - 12), Math.round(y + 26), 0xcc5a1e1e);
                g.drawCenteredString(
                        font,
                        "通信中断 / UNKNOWN — 表示已失效",
                        Math.round(x + w / 2),
                        Math.round(y + 13),
                        0xffffb3b3);
            }
        }

        private int sx(float x, double lx) {
            return Math.round((float) (x + offX + lx * scale));
        }

        private int sy(float y, double ly) {
            return Math.round((float) (y + offY + ly * scale));
        }

        private int sectionColor(boolean online, StationTelemetry.SectionSnapshot snap) {
            if (!online || snap == null || !snap.online()) return 0xff4a5159;
            if (snap.occupied() == Value.ON) return 0xffff3b30;
            if (snap.unlocking() == Value.ON) return (tickCount / 6) % 2 == 0 ? 0xffffc040 : 0xffffffff;
            if (snap.locked() == Value.ON) return 0xfff5f5f5;
            return 0xff6c8296;
        }

        private int pointColor(boolean online, StationTelemetry.PointSnapshot snap) {
            if (!online || snap == null || !snap.online()) return 0xff4a5159;
            if (snap.position() == PointPosition.LOST) return 0xffff5555;
            if (snap.singleLocked() == Value.ON) return 0xff5ac8fa;
            return snap.position() == PointPosition.REVERSE ? 0xffffd60a : 0xff34c759;
        }

        private void drawSignalAspect(
                GuiGraphics g,
                int px,
                int py,
                boolean online,
                StationTelemetry.SignalSnapshot snap) {
            if (!online || snap == null || !snap.online() || snap.valid() != Value.ON) {
                g.renderOutline(px - 4, py - 4, 8, 8, 0xff6e7781);
                return;
            }
            var aspects = snap.aspects();
            if (aspects.contains("UU")) {
                g.fill(px - 7, py - 3, px - 1, py + 3, 0xffffd60a);
                g.fill(px + 1, py - 3, px + 7, py + 3, 0xffffd60a);
            } else if (aspects.contains("LU")) {
                g.fill(px - 7, py - 3, px - 1, py + 3, 0xff30d158);
                g.fill(px + 1, py - 3, px + 7, py + 3, 0xffffd60a);
            } else if (aspects.contains("HB")) {
                g.fill(px - 7, py - 3, px - 1, py + 3, 0xffff3b30);
                g.fill(px + 1, py - 3, px + 7, py + 3, 0xffffffff);
            } else if (aspects.contains("L")) {
                g.fill(px - 3, py - 3, px + 3, py + 3, 0xff30d158);
            } else if (aspects.contains("U")) {
                g.fill(px - 3, py - 3, px + 3, py + 3, 0xffffd60a);
            } else if (aspects.contains("B")) {
                g.fill(px - 3, py - 3, px + 3, py + 3, 0xffffffff);
            } else if (aspects.contains("H")) {
                g.fill(px - 3, py - 3, px + 3, py + 3, 0xffff3b30);
            } else {
                g.renderOutline(px - 4, py - 4, 8, 8, 0xff8b949e);
            }
        }

        private void drawLine(GuiGraphics g, int x0, int y0, int x1, int y1, int color, int width) {
            int dx = x1 - x0, dy = y1 - y0;
            int steps = Math.max(Math.abs(dx), Math.abs(dy));
            if (steps == 0) {
                g.fill(x0 - width / 2, y0 - width / 2, x0 + width / 2 + 1, y0 + width / 2 + 1, color);
                return;
            }
            for (int i = 0; i <= steps; i += 2) {
                int px = x0 + dx * i / steps;
                int py = y0 + dy * i / steps;
                g.fill(px - width / 2, py - width / 2, px + width / 2 + 1, py + width / 2 + 1, color);
            }
        }
    }
}
