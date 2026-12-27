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
    private Window focused, moving, topWindow;
    private final UIElement bag = new UIElement().addClass("panel_bg");
    private boolean bagOpen;

    private void toggleBag() {
        bagOpen = !bagOpen;
        for (var child : getChildren()) {
            if (child != bag) child.setVisible(!bagOpen).setActive(!bagOpen);
        }
        bag.setVisible(bagOpen).setActive(bagOpen);
        bag.getChildren().forEach(slot -> slot.setVisible(bagOpen).setActive(bagOpen));
        moving = null;
        if (bagOpen) bag.focus();
        else focus();
    }

    private boolean cardSlot(double x, double y) {
        if (bagOpen) return false;
        for (var window : windows.values().stream().sorted(Comparator.comparing(w -> w != topWindow)).toList()) {
            float u = (float)(x - window.panel.getPositionX()) / scale;
            float v = (float)(y - window.panel.getPositionY()) / scale;
            if (u < 0 || v < 0 || u >= window.windowWidth() || v >= window.windowHeight()) continue;
            if (!window.type.equals(BuiltinDevices.LKJ_DISPLAY.id())
                    || !CabLayout.cardHit(u - PADDING, v - TITLE - PADDING)) return false;
            send(window.id, "lkj_card_slot", 0, window.snapshot.epoch());
            return true;
        }
        return false;
    }

    @net.neoforged.fml.common.EventBusSubscriber(modid="kuayue", value=net.neoforged.api.distmarker.Dist.CLIENT)
    public static final class Keys {
        private static CabUiWrapper current(net.minecraft.client.gui.screens.Screen screen) {
            if (screen instanceof com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerScreen gui
                    && gui.getMenu().uiHolder instanceof CabMenu
                    && gui.getMenu().getModularUI().ui.rootElement instanceof CabUiWrapper cab) return cab;
            return null;
        }

        @net.neoforged.bus.api.SubscribeEvent
        public static void key(net.neoforged.neoforge.client.event.ScreenEvent.KeyPressed.Pre e) {
            var cab = current(e.getScreen());
            if (cab == null) return;
            if (!cab.bagOpen && cab.focused != null && cab.focused.view.enteringLetters()
                    && e.getKeyCode() >= 65 && e.getKeyCode() <= 90) {
                cab.focused.view.key(e.getKeyCode());
                e.setCanceled(true);
                return;
            }
            var inventory = net.minecraft.client.Minecraft.getInstance().options.keyInventory;
            if (inventory.matches(e.getKeyCode(), e.getScanCode()) || cab.bagOpen && e.getKeyCode() == 256) {
                cab.toggleBag();
                e.setCanceled(true);
            }
        }

        @net.neoforged.bus.api.SubscribeEvent
        public static void click(net.neoforged.neoforge.client.event.ScreenEvent.MouseButtonPressed.Pre e) {
            var cab = current(e.getScreen());
            if (cab != null && e.getButton() == 0 && cab.cardSlot(e.getMouseX(),e.getMouseY())) e.setCanceled(true);
        }
    }
    private float width, height, scale = 1, grabX, grabY;
    private List<String> installed = List.of();

    private final class Window {
        final UUID id;
        final net.minecraft.resources.ResourceLocation type;
        final UIElement panel = new UIElement();
        final InstrumentViews.View view;
        CabPackets.Instrument snapshot;
        float x, y;
        int sent = -1;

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
                                                topWindow == this ? 0xff434b59 : 0xff30353e);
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
                        if (!id.equals(menu.view.desk().front())) send(id, "window_front", 0, 0);
                        float x = (e.x - panel.getPositionX()) / scale,
                                y = (e.y - panel.getPositionY()) / scale;
                        if (y < TITLE) {
                            moving = this;
                            sent = -1;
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
            if (bagOpen) panel.setVisible(false).setActive(false);
        }

        int windowWidth() {
            return view.width() + 2 * PADDING;
        }

        int windowHeight() {
            return view.height() + TITLE + 2 * PADDING;
        }

        void raise() {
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
        addChildren(controls, circuit, bag);
        bag.setFocusable(true);
        bag.layout(l -> l.positionType(TaffyPosition.ABSOLUTE).width(178).height(96));
        bag.style(s -> s.zIndex(5 * DEPTH).backgroundTexture((g,mx,my,x,y,w,h,t) -> {
            g.fill((int)x, (int)y, (int)(x+w), (int)(y+h), 0xffc6c6c6);
            g.fill((int)x, (int)y, (int)(x+w), (int)y+1, 0xffffffff);
        }));
        for (int i=0; i<36; i++) {
            int x = 8 + (i % 9)*18, y = i < 27 ? 8 + i/9*18 : 69;
            var slot = CabMenu.inventorySlot(player,i);
            slot.layout(l -> l.positionType(TaffyPosition.ABSOLUTE).left(x).top(y).width(18).height(18));
            bag.addChild(slot);
        }
        bagOpen = true;
        toggleBag();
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
        menu.onInstrumentUpdate(this::refresh);
        refresh();
        addEventListener(
                UIEvents.KEY_DOWN,
                e -> {
                    if (!bagOpen && focused != null) {
                        focused.view.key(e.keyCode);
                        e.stopPropagation();
                    }
                });
        addEventListener(
                UIEvents.DRAG_SOURCE_UPDATE,
                e -> {
                    if (moving != null) {
                        float x = e.x - getPositionX() - grabX - MARGIN;
                        float y = e.y - getPositionY() - grabY - MARGIN;
                        int pair = CabPresentation.pack(x / Math.max(1, rangeX(moving)), y / Math.max(1, rangeY(moving)));
                        if (moving.sent != pair) {
                            moving.sent = pair;
                            send(moving.id, "window_move", pair, 0);
                        }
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
                                List.of(com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager.INSTANCE
                                        .getStylesheetSafe(com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager.MC)),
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
            arrange();
        }
        if (!menu.view.desk().equals(shown)) present();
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
        bag.layout(l -> l.left((width - 178) / 2).top((height - 96) / 2));
        arrange();
    }

    private void arrange() {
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
            place(w, x, MARGIN);
            x += w.windowWidth() * scale + MARGIN;
        }
        if (focused == null && !windows.isEmpty()) focused = windows.values().iterator().next();
        present();
        moving = null;
    }

    private CabPresentation shown;

    private float rangeX(Window w) {
        return Math.max(0, width - 2 * MARGIN - w.windowWidth() * scale);
    }

    private float rangeY(Window w) {
        return Math.max(0, height - 2 * MARGIN - (w.windowHeight() + CabControlLayout.HEIGHT) * scale);
    }

    private void present() {
        shown = menu.view.desk();
        for (var w : windows.values()) {
            Integer pair = shown.windows().get(w.id);
            if (pair != null) place(w, MARGIN + CabPresentation.x(pair) * rangeX(w),
                    MARGIN + CabPresentation.y(pair) * rangeY(w));
        }
        var front = windows.get(shown.front());
        if (front == null && !windows.isEmpty()) front = windows.values().iterator().next();
        topWindow = front;
        if (front != null) front.raise();
        circuit.present(shown);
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
                        cn.kycraft.lattice.core.ui.SharedAttachment.requestKey()));
    }
}
