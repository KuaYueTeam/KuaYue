package cn.kycraft.kuayue.driving.client;

import cn.kycraft.kuayue.driving.*;

import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.math.Size;

import dev.vfyjxf.taffy.style.TaffyPosition;

import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

/** Generic desktop. Installed item identities determine windows and input routing. */
public final class CabUiWrapper extends UIElement {
    private static final int TITLE = 14, PADDING = 8, DEPTH = 100;
    private static final float MARGIN = 6;
    private final CabMenu menu;
    private final Player player;
    private final Map<UUID, Window> windows = new LinkedHashMap<>();
    private final CabControlLayout controls;
    private final CircuitSwitchPanel circuit;
    private Window focused, moving;
    private float width, height, scale = 1, grabX, grabY;
    private List<String> installed = List.of();

    private final class Window {
        final UUID id;
        final net.minecraft.resources.ResourceLocation type;
        final UIElement panel = new UIElement();
        final InstrumentViews.View view;
        CabPackets.Instrument snapshot;
        float x, y;

        Window(CabPackets.Instrument item) {
            id = item.id();
            type = item.type();
            snapshot = item;
            view =
                    InstrumentViews.create(
                            type, (action, value) -> send(id, action, value, snapshot.epoch()));
            if (view == null) return;
            view.update(item);
            panel.setId("instrument_" + id);
            panel.layout(l -> l.positionType(TaffyPosition.ABSOLUTE));
            panel.style(
                    s ->
                            s.backgroundTexture(
                                    (g, mx, my, x, y, w, h, pt) -> {
                                        g.pose().pushPose();
                                        g.pose().translate(x, y, 0);
                                        g.pose().scale(w / windowWidth(), h / windowHeight(), 1);
                                        DevicePaint.fill(
                                                g, 0, 0, windowWidth(), windowHeight(), 0xff28292c);
                                        DevicePaint.fill(
                                                g,
                                                1,
                                                1,
                                                windowWidth() - 2,
                                                TITLE - 1,
                                                focused == this ? 0xff434b59 : 0xff30353e);
                                        DevicePaint.border(
                                                g, 0, 0, windowWidth(), windowHeight(), 0xff68717e);
                                        DevicePaint.text(g, view.title(), 5, 2, 9, 0xffeeeeee);
                                        g.pose().translate(PADDING, TITLE + PADDING, 0);
                                        view.draw(g);
                                        g.pose().popPose();
                                    }));
            panel.addEventListener(
                    UIEvents.MOUSE_DOWN,
                    e -> {
                        if (e.button != 0) return;
                        focus();
                        focused = this;
                        raise();
                        float x = (e.x - panel.getPositionX()) / scale,
                                y = (e.y - panel.getPositionY()) / scale;
                        if (y < TITLE) {
                            moving = this;
                            grabX = e.x - panel.getPositionX();
                            grabY = e.y - panel.getPositionY();
                            panel.startDrag(panel, IGuiTexture.EMPTY);
                        } else if (x >= PADDING
                                && y >= TITLE + PADDING
                                && x < PADDING + view.width()
                                && y < TITLE + PADDING + view.height())
                            view.click(x - PADDING, y - TITLE - PADDING);
                        e.stopPropagation();
                    });
            addChild(panel);
        }

        int windowWidth() {
            return view.width() + 2 * PADDING;
        }

        int windowHeight() {
            return view.height() + TITLE + 2 * PADDING;
        }

        void raise() {
            int z = 1;
            for (var w : windows.values()) if (w != this) w.panel.style(s -> s.zIndex(DEPTH));
            panel.style(s -> s.zIndex(2 * DEPTH));
        }
    }

    private CabUiWrapper(CabMenu menu, Player player) {
        this.menu = menu;
        this.player = player;
        setId("cab");
        layout(l -> l.widthPercent(100).heightPercent(100));
        setFocusable(true);
        controls = new CabControlLayout(() -> menu.view.controls(), (a, v) -> send(null, a, v, 0));
        circuit = new CircuitSwitchPanel(() -> menu.view.circuit(), (a, v) -> send(null, a, v, 0));
        addChildren(controls, circuit);
        controls.layout(l -> l.positionType(TaffyPosition.ABSOLUTE));
        controls.style(s -> s.zIndex(3 * DEPTH));
        controls.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    focused = null;
                    focus();
                },
                true);
        circuit.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    focused = null;
                    focus();
                },
                true);
        addEventListener(UIEvents.TICK, e -> refresh());
        addEventListener(
                UIEvents.KEY_DOWN,
                e -> {
                    if (focused != null) {
                        focused.view.key(e.keyCode);
                        e.stopPropagation();
                    }
                });
        addEventListener(
                UIEvents.DRAG_SOURCE_UPDATE,
                e -> {
                    if (moving != null) {
                        place(moving, e.x - getPositionX() - grabX, e.y - getPositionY() - grabY);
                        e.stopPropagation();
                    }
                },
                true);
        addEventListener(UIEvents.DRAG_END, e -> moving = null, true);
        addEventListener(
                UIEvents.MOUSE_UP,
                e -> {
                    if (e.button == 0) moving = null;
                },
                true);
    }

    public static ModularUI build(CabMenu menu, Player player) {
        var root = new CabUiWrapper(menu, player);
        return ModularUI.of(
                        UI.of(
                                root,
                                List.of(),
                                size -> {
                                    root.resize(size);
                                    return size;
                                }),
                        player)
                .shouldCloseOnKeyInventory(false);
    }

    private void refresh() {
        var next = menu.view.instruments().stream().map(i -> i.id() + "/" + i.type()).toList();
        boolean changed = !next.equals(installed);
        if (changed) {
            var present =
                    menu.view.instruments().stream()
                            .map(CabPackets.Instrument::id)
                            .collect(java.util.stream.Collectors.toSet());
            for (var id : Set.copyOf(windows.keySet()))
                if (!present.contains(id)) {
                    var w = windows.remove(id);
                    w.panel.removeSelf();
                    if (focused == w) focused = null;
                    if (moving == w) moving = null;
                }
            for (var item : menu.view.instruments()) {
                var existing = windows.get(item.id());
                if (existing != null && !existing.type.equals(item.type())) {
                    existing.panel.removeSelf();
                    windows.remove(item.id());
                    if (focused == existing) focused = null;
                    if (moving == existing) moving = null;
                }
                if (!windows.containsKey(item.id())) {
                    var window = new Window(item);
                    if (window.view != null) windows.put(item.id(), window);
                }
            }
            installed = next;
            arrange(true);
        }
        for (var item : menu.view.instruments()) {
            var window = windows.get(item.id());
            if (window != null && !item.equals(window.snapshot)) {
                window.snapshot = item;
                window.view.update(item);
            }
        }
    }

    private void resize(Size size) {
        if (width == size.width && height == size.height) return;
        width = size.width;
        height = size.height;
        arrange(false);
    }

    private void arrange(boolean initial) {
        int total = windows.values().stream().mapToInt(Window::windowWidth).sum();
        int tallest = windows.values().stream().mapToInt(Window::windowHeight).max().orElse(200);
        scale =
                Math.max(
                        .01f,
                        Math.min(
                                1.5f,
                                Math.min(
                                        (width - (windows.size() + 1) * MARGIN)
                                                / Math.max(512, total),
                                        (height - 2 * MARGIN)
                                                / (tallest + CabControlLayout.HEIGHT))));
        controls.layout(
                l ->
                        l.left((width - CabControlLayout.WIDTH * scale) / 2)
                                .bottom(0)
                                .width(CabControlLayout.WIDTH * scale)
                                .height(CabControlLayout.HEIGHT * scale));
        circuit.resize(width, height, scale, CabControlLayout.HEIGHT * scale);
        float x =
                Math.max(
                        MARGIN,
                        (width - total * scale - Math.max(0, windows.size() - 1) * MARGIN) / 2);
        for (var w : windows.values()) {
            w.panel.layout(l -> l.width(w.windowWidth() * scale).height(w.windowHeight() * scale));
            place(w, initial ? x : w.x, initial ? MARGIN : w.y);
            x += w.windowWidth() * scale + MARGIN;
        }
        if (focused == null && !windows.isEmpty()) focused = windows.values().iterator().next();
        if (focused != null) focused.raise();
        moving = null;
    }

    private void place(Window window, float x, float y) {
        window.x =
                Math.clamp(
                        x, MARGIN, Math.max(MARGIN, width - MARGIN - window.windowWidth() * scale));
        window.y =
                Math.clamp(
                        y,
                        MARGIN,
                        Math.max(
                                MARGIN,
                                height
                                        - MARGIN
                                        - (window.windowHeight() + CabControlLayout.HEIGHT)
                                                * scale));
        window.panel.layout(l -> l.left(window.x).top(window.y));
    }

    private void send(UUID device, String action, int value, long epoch) {
        PacketDistributor.sendToServer(
                new CabPackets.Action(
                        player.containerMenu.containerId,
                        device,
                        action,
                        value,
                        epoch,
                        ++menu.nextRequest));
    }
}
