package cn.kycraft.kuayue.driving.client;

import cn.kycraft.kuayue.driving.CabPackets;

import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.SpriteTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;

import dev.vfyjxf.taffy.style.TaffyPosition;

import java.util.function.BiConsumer;
import java.util.function.Supplier;

/** Native LDLib controller tree. The background owns every gauge, switch, slot and handle. */
public final class CabControlLayout extends UIElement {
    public static final int WIDTH = 512;
    public static final float HEIGHT = 750 * CabHandles.SCALE;
    private final Supplier<CabPackets.Controls> view;
    private final BiConsumer<String, Integer> send;
    private final UIElement[] knobs = new UIElement[4], tracks = new UIElement[4];
    private final int[] shown = {-1, -1, -1, -1};
    private int dragging = -1, lastNotch;
    private float grab;

    public CabControlLayout(Supplier<CabPackets.Controls> view, BiConsumer<String, Integer> send) {
        this.view = view;
        this.send = send;
        setId("cab_controls");
        var body =
                element(
                        this,
                        "control_body",
                        0,
                        CabHandles.BODY_TOP,
                        WIDTH,
                        CabHandles.BODY_HEIGHT,
                        WIDTH,
                        HEIGHT);
        body.style(s -> s.background(sprite(0, 0, 548, 80)));
        for (int i = 0; i < 2; i++) {
            var gauge =
                    bodyPart(
                            body,
                            "control_gauge_" + i,
                            CabHandles.box(i == 0 ? 250 : 600, 200, 300, 300));
            gauge.style(s -> s.background(sprite(0, 80, 35, 35)));
        }
        for (int i = 0; i < 5; i++) {
            var lamp =
                    bodyPart(
                            body,
                            "control_lamp_" + i,
                            CabHandles.box(250 + 130 * i, 520, 100, 100));
            lamp.style(
                    s ->
                            s.background(sprite(35, 80, 12, 13))
                                    .overlay(sprite(35, 93, 12, 13).setColor(0xff00ff00)));
        }
        for (int i = 0; i < 6; i++) {
            var toggle =
                    bodyPart(
                            body,
                            "control_switch_" + i,
                            CabHandles.box(950 + i % 3 * 125, 300 + i / 3 * 130, 120, 140));
            toggle.style(s -> s.background(sprite(48, 80, 18, 21)));
        }
        var lock = bodyPart(body, "driver_key", CabHandles.box(3330, 173, 398, 390));
        lock.style(s -> s.backgroundTexture((g, mx, my, x, y, w, h, pt) -> {
            g.pose().pushPose();
            try {
                g.pose().translate(x, y, 0);
                g.pose().scale(w / 40f, h / 40f, 1);
                LkjDisplay.circle(g, 20, 14, 13, 0xff22262b);
                LkjDisplay.circle(g, 20, 14, 11, 0xffc1c6c8);
                LkjDisplay.circle(g, 20, 14, 9, 0xff656c6f);
                LkjDisplay.circle(g, 20, 12, 4, 0xff17191a);
                DevicePaint.fill(g, 18, 13, 4, 8, 0xff17191a);
                if (view.get().keyed()) {
                    DevicePaint.fill(g, 19, 11, 14, 5, 0xffffdc83);
                    DevicePaint.fill(g, 26, 6, 11, 16, 0xff131719);
                    DevicePaint.border(g, 29, 9, 5, 10, 0xff7c8489);
                }
                DevicePaint.centered(g, view.get().keyed() ? "拔钥匙" : "插钥匙", 0, 29, 40, 10, 0xffffffff);
            } finally {
                g.pose().popPose();
            }
        }));
        lock.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button != 0) return;
            send.accept("driver_key", view.get().keyed() ? 0 : 1);
            e.stopPropagation();
        });
        var brakes = bodyPart(body, "control_brakes", CabHandles.BRAKES);
        brakes.style(s -> s.background(sprite(160, 80, 102, 71)));
        var power = bodyPart(body, "control_power", CabHandles.POWER);
        var direction = bodyPart(body, "control_direction", CabHandles.DIRECTION);
        for (var slot : new UIElement[] {power, direction})
            slot.style(s -> s.background(sprite(264, 80, 53, 72)));
        label(power, () -> "P" + view.get().power());
        label(direction, () -> new String[] {"↑", "-", "↓"}[view.get().direction()]);
        var slots = new UIElement[] {power, direction, brakes, brakes};
        for (int i = 0; i < 4; i++) {
            final int index = i;
            var h = CabHandles.HANDLES.get(i);
            var slot = CabHandles.SLOTS.get(i);
            var track =
                    tracks[i] =
                            element(
                                    slots[i],
                                    "control_track_" + i,
                                    h.x() - slot.x(),
                                    h.top() - slot.y(),
                                    h.width(),
                                    h.travel() + h.height(),
                                    slot.width(),
                                    slot.height());
            knobs[i] =
                    element(
                            track,
                            "control_handle_" + i,
                            0,
                            0,
                            h.width(),
                            h.height(),
                            h.width(),
                            h.travel() + h.height());
            track.addEventListener(
                    UIEvents.MOUSE_DOWN,
                    e -> {
                        if (e.button != 0) return;
                        dragging = index;
                        track.startDrag(track, IGuiTexture.EMPTY);
                        var knob = knobs[index];
                        boolean onKnob =
                                e.y >= knob.getPositionY()
                                        && e.y < knob.getPositionY() + knob.getSizeHeight();
                        grab = onKnob ? (e.y - knob.getPositionY()) / knob.getSizeHeight() : .5f;
                        lastNotch = onKnob ? value(index) : -1;
                        drag(e.y);
                        e.stopPropagation();
                    });
        }
        addEventListener(
                UIEvents.DRAG_SOURCE_UPDATE,
                e -> {
                    if (dragging >= 0) {
                        drag(e.y);
                        e.stopPropagation();
                    }
                },
                true);
        addEventListener(UIEvents.DRAG_END, e -> dragging = -1, true);
        addEventListener(
                UIEvents.MOUSE_UP,
                e -> {
                    if (e.button == 0) dragging = -1;
                },
                true);
        refresh();
    }

    @Override
    public void screenTick() {
        refresh();
        super.screenTick();
    }

    private int value(int i) {
        var v = view.get();
        return switch (i) {
            case 0 -> v.power();
            case 1 -> v.direction();
            case 2 -> v.brakeI();
            default -> v.brakeD();
        };
    }

    private void refresh() {
        for (int i = 0; i < 4; i++) {
            int value = value(i);
            if (shown[i] == value) continue;
            shown[i] = value;
            var h = CabHandles.HANDLES.get(i);
            knobs[i].layout(
                    l -> l.topPercent((h.y(value) - h.top()) / (h.travel() + h.height()) * 100));
            int u = i == 0 ? 24 : i == 1 ? new int[] {48, 0, 24}[value] : 0;
            int v = i == 0 || i == 1 && value == 1 ? 144 : 121;
            var texture = sprite(u, v, i == 0 ? 41 : 24, i == 0 ? 19 : 23);
            knobs[i].style(s -> s.background(texture));
        }
    }

    private void drag(float mouseY) {
        var h = CabHandles.HANDLES.get(dragging);
        var track = tracks[dragging];
        var knob = knobs[dragging];
        float travel = track.getSizeHeight() - knob.getSizeHeight();
        if (travel <= 0) return;
        int notch =
                Math.clamp(
                        Math.round(
                                (mouseY - track.getPositionY() - grab * knob.getSizeHeight())
                                        / travel
                                        * h.steps()),
                        0,
                        h.steps());
        int value = h.reversed() ? h.steps() - notch : notch;
        if (value != lastNotch) {
            send.accept("handle" + dragging, value);
            lastNotch = value;
        }
    }

    private static UIElement bodyPart(UIElement body, String id, CabHandles.Box b) {
        return element(
                body,
                id,
                b.x(),
                b.y() - CabHandles.BODY_TOP,
                b.width(),
                b.height(),
                WIDTH,
                CabHandles.BODY_HEIGHT);
    }

    private static UIElement element(
            UIElement parent, String id, float x, float y, float w, float h, float pw, float ph) {
        var e =
                new UIElement()
                        .setId(id)
                        .layout(
                                l ->
                                        l.positionType(TaffyPosition.ABSOLUTE)
                                                .leftPercent(100 * x / pw)
                                                .topPercent(100 * y / ph)
                                                .widthPercent(100 * w / pw)
                                                .heightPercent(100 * h / ph));
        parent.addChild(e);
        return e;
    }

    private static SpriteTexture sprite(int x, int y, int w, int h) {
        return SpriteTexture.of("kuayue:textures/gui/lkj2000/control.png").setSprite(x, y, w, h);
    }

    private static void label(UIElement slot, Supplier<String> text) {
        var label = element(slot, slot.getId() + "_label", 180, 30, 100, 40, 450, 612);
        label.style(
                s ->
                        s.background(
                                (g, mx, my, x, y, w, h, pt) -> {
                                    g.pose().pushPose();
                                    g.pose().translate(x, y, 1);
                                    DevicePaint.text(
                                            g, text.get(), 0, 0, h * .9f, DevicePaint.WHITE);
                                    g.pose().popPose();
                                }));
    }
}
