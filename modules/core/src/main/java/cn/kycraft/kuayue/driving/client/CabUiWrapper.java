package cn.kycraft.kuayue.driving.client;

import cn.kycraft.kuayue.driving.*;

import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.math.Size;

import dev.vfyjxf.taffy.style.TaffyPosition;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;

/**
 * LDLib desktop with movable instruments and switch panel; the driving console stays at the bottom.
 */
public final class CabUiWrapper extends UIElement {
    public static final int TITLE_HEIGHT = 14, DEVICE_WIDTH = 256, PADDING = 8;
    public static final int WINDOW_WIDTH = DEVICE_WIDTH + 2 * PADDING;
    // LDLib applies zIndex as a depth offset. Reserve room for each device's nested dialogs/text.
    private static final int LAYER_DEPTH = 100;
    private static final float MARGIN = 6;
    private final CabMenu menu;
    private final Player player;
    private final UIElement cir = new UIElement().setId("cab_cir");
    private final UIElement lkj = new UIElement().setId("cab_lkj");
    private final CabControlLayout controls;
    private final CircuitSwitchPanel circuit;
    private UIElement focused, moving;
    private float scale, width, height, grabX, grabY;
    private float cirX, cirY, lkjX, lkjY;

    private CabUiWrapper(CabMenu menu, Player player) {
        this.menu = menu;
        this.player = player;
        controls = new CabControlLayout(() -> menu.view, this::send);
        circuit = new CircuitSwitchPanel(() -> menu.view.circuit(), this::send);
        setId("cab");
        layout(l -> l.widthPercent(100).heightPercent(100));
        setFocusable(true);
        focused = lkj;
        addChildren(cir, lkj, controls, circuit);
        circuit.addEventListener(UIEvents.MOUSE_DOWN, e -> focused = circuit, true);
        instrument(cir, "CIR");
        instrument(lkj, "LKJ2000");
        controls.layout(l -> l.positionType(TaffyPosition.ABSOLUTE));
        controls.style(s -> s.zIndex(3 * LAYER_DEPTH));
        controls.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    if (e.button == 0) {
                        focus();
                        focused = controls;
                    }
                },
                true);
        // Capture on the full-screen wrapper keeps dragging alive across siblings and blank space.
        addEventListener(
                UIEvents.DRAG_SOURCE_UPDATE,
                e -> {
                    if (moving != null) {
                        place(moving, e.x - getPositionX() - grabX, e.y - getPositionY() - grabY);
                        e.stopPropagation();
                    }
                },
                true);
        addEventListener(
                UIEvents.DRAG_END,
                e -> {
                    moving = null;
                },
                true);
        addEventListener(
                UIEvents.MOUSE_UP,
                e -> {
                    if (e.button == 0) {
                        moving = null;
                    }
                },
                true);
        addEventListener(
                UIEvents.KEY_DOWN,
                e -> {
                    if (focused == controls || focused == circuit) return;
                    String key =
                            switch (e.keyCode) {
                                case 257, 335 -> "confirm";
                                case 259, 263 -> "left";
                                case 262 -> "right";
                                case 265 -> "up";
                                case 264 -> "down";
                                case 46, 330 -> ".";
                                default ->
                                        e.keyCode >= 48 && e.keyCode <= 57
                                                ? "" + (e.keyCode - 48)
                                                : "";
                            };
                    if (!key.isEmpty()) {
                        send(
                                focused == cir
                                        ? "cir_" + (e.keyCode == 259 ? "backspace" : key)
                                        : key,
                                0);
                        e.stopPropagation();
                    }
                });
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

    private void instrument(UIElement panel, String title) {
        int contentHeight = panel == cir ? CirLayout.HEIGHT : CabLayout.HEIGHT;
        int windowHeight = windowHeight(panel);
        panel.layout(l -> l.positionType(TaffyPosition.ABSOLUTE));
        panel.style(
                s ->
                        s.zIndex((panel == lkj ? 2 : 1) * LAYER_DEPTH)
                                .backgroundTexture(
                                        (g, mx, my, x, y, w, h, pt) -> {
                                            g.pose().pushPose();
                                            g.pose().translate(x, y, 0);
                                            g.pose().scale(w / WINDOW_WIDTH, h / windowHeight, 1);
                                            DevicePaint.fill(
                                                    g,
                                                    0,
                                                    0,
                                                    WINDOW_WIDTH,
                                                    windowHeight,
                                                    0xff28292c);
                                            DevicePaint.fill(
                                                    g,
                                                    1,
                                                    1,
                                                    WINDOW_WIDTH - 2,
                                                    TITLE_HEIGHT - 1,
                                                    focused == panel ? 0xff434b59 : 0xff30353e);
                                            DevicePaint.border(
                                                    g,
                                                    0,
                                                    0,
                                                    WINDOW_WIDTH,
                                                    windowHeight,
                                                    0xff68717e);
                                            DevicePaint.text(g, title, 5, 2, 9, DevicePaint.WHITE);
                                            for (int i = 0; i < 3; i++)
                                                DevicePaint.fill(
                                                        g,
                                                        WINDOW_WIDTH - 17,
                                                        4 + i * 3,
                                                        11,
                                                        1,
                                                        0xffa0a7b2);
                                            g.pose().popPose();
                                        }));
        var content =
                (panel == cir
                                ? new UIElement()
                                : new cn.kycraft.kuayue.driving.client.render.SupersampledPanel(
                                        "lkj-display"))
                        .setId(panel.getId() + "_content");
        content.layout(
                l ->
                        l.positionType(TaffyPosition.ABSOLUTE)
                                .leftPercent(100f * PADDING / WINDOW_WIDTH)
                                .topPercent(100f * (TITLE_HEIGHT + PADDING) / windowHeight)
                                .widthPercent(100f * DEVICE_WIDTH / WINDOW_WIDTH)
                                .heightPercent(100f * contentHeight / windowHeight));
        content.style(
                s ->
                        s.backgroundTexture(
                                (g, mx, my, x, y, w, h, pt) -> {
                                    g.pose().pushPose();
                                    g.pose().translate(x, y, 0);
                                    g.pose().scale(w / DEVICE_WIDTH, h / contentHeight, 1);
                                    if (panel == cir) CirLayout.draw(g, menu.view.cir());
                                    else CabLayout.drawLkj(g, menu.view, menu.displayCurve());
                                    g.pose().popPose();
                                }));
        panel.addChild(content);
        panel.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    if (e.button != 0) return;
                    focus();
                    focused = panel;
                    panel.style(s -> s.zIndex(2 * LAYER_DEPTH));
                    (panel == cir ? lkj : cir).style(s -> s.zIndex(LAYER_DEPTH));
                },
                true);
        panel.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    if (e.button != 0) return;
                    float y = (e.y - panel.getPositionY()) / scale;
                    if (y < TITLE_HEIGHT) {
                        moving = panel;
                        panel.startDrag(panel, IGuiTexture.EMPTY);
                        grabX = e.x - panel.getPositionX();
                        grabY = e.y - panel.getPositionY();
                    }
                    e.stopPropagation();
                });
        content.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    if (e.button != 0) return;
                    float x =
                            (e.x - content.getPositionX()) * DEVICE_WIDTH / content.getSizeWidth();
                    float y =
                            (e.y - content.getPositionY())
                                    * contentHeight
                                    / content.getSizeHeight();
                    if (panel == cir) CirLayout.click(x, y, menu.view.cir(), this::send);
                    else CabLayout.clickLkj(x, y, menu.view, this::send);
                    e.stopPropagation();
                });
    }

    private int windowHeight(UIElement panel) {
        return TITLE_HEIGHT + 2 * PADDING + (panel == cir ? CirLayout.HEIGHT : CabLayout.HEIGHT);
    }

    private void resize(Size size) {
        if (width == size.width && height == size.height) return;
        float oldMaxX = maxX(), oldCirMaxY = maxY(cir), oldLkjMaxY = maxY(lkj);
        float cx = oldMaxX > MARGIN ? (cirX - MARGIN) / (oldMaxX - MARGIN) : 0;
        float lx = oldMaxX > MARGIN ? (lkjX - MARGIN) / (oldMaxX - MARGIN) : 1;
        float cy = oldCirMaxY > MARGIN ? (cirY - MARGIN) / (oldCirMaxY - MARGIN) : 0;
        float ly = oldLkjMaxY > MARGIN ? (lkjY - MARGIN) / (oldLkjMaxY - MARGIN) : 0;
        boolean initial = width == 0;
        width = size.width;
        height = size.height;
        scale =
                Math.max(
                        .01f,
                        Math.min(
                                1.5f,
                                Math.min(
                                        (width - 3 * MARGIN) / (2 * WINDOW_WIDTH),
                                        (height - 2 * MARGIN)
                                                / (Math.max(windowHeight(lkj), windowHeight(cir))
                                                        + CabControlLayout.HEIGHT))));
        moving = null;
        circuit.resize(width, height, scale, CabControlLayout.HEIGHT * scale);
        controls.layout(
                l ->
                        l.left((width - CabControlLayout.WIDTH * scale) / 2)
                                .bottom(0)
                                .width(CabControlLayout.WIDTH * scale)
                                .height(CabControlLayout.HEIGHT * scale));
        for (var panel : List.of(cir, lkj))
            panel.layout(l -> l.width(WINDOW_WIDTH * scale).height(windowHeight(panel) * scale));
        if (initial) {
            float start = (width - 2 * WINDOW_WIDTH * scale - MARGIN) / 2;
            place(cir, start, MARGIN);
            place(lkj, start + WINDOW_WIDTH * scale + MARGIN, MARGIN);
        } else {
            place(cir, MARGIN + cx * (maxX() - MARGIN), MARGIN + cy * (maxY(cir) - MARGIN));
            place(lkj, MARGIN + lx * (maxX() - MARGIN), MARGIN + ly * (maxY(lkj) - MARGIN));
        }
    }

    private float maxX() {
        return Math.max(MARGIN, width - MARGIN - WINDOW_WIDTH * scale);
    }

    private float maxY(UIElement panel) {
        return Math.max(
                MARGIN, height - MARGIN - (CabControlLayout.HEIGHT + windowHeight(panel)) * scale);
    }

    private void place(UIElement panel, float x, float y) {
        float px = Math.clamp(x, MARGIN, maxX()), py = Math.clamp(y, MARGIN, maxY(panel));
        if (panel == cir) {
            cirX = px;
            cirY = py;
        } else {
            lkjX = px;
            lkjY = py;
        }
        panel.layout(l -> l.left(px).top(py));
    }

    private void send(String action, int value) {
        PacketDistributor.sendToServer(
                new CabPackets.Action(
                        player.containerMenu.containerId,
                        action,
                        value,
                        menu.viewEpoch,
                        ++menu.nextRequest));
        if (!action.startsWith("handle") && !action.equals("focus")) sound("beep");
        if (action.equals("focus")
                && menu.view.page() == LkjSession.Page.SETTINGS
                && value >= 0
                && value < 19) {
            String voice =
                    switch (LkjSettings.Field.values()[value]) {
                        case DRIVER, ASSISTANT -> "driver_number";
                        case SECTION -> "sequence_id";
                        case STATION -> "station_number";
                        case TRAIN_NUMBER -> "train_number";
                        case WEIGHT -> "pull_weight";
                        default -> "";
                    };
            if (!voice.isEmpty()) sound("settings/" + voice);
        }
    }

    private static void sound(String path) {
        Minecraft.getInstance()
                .getSoundManager()
                .play(
                        SimpleSoundInstance.forUI(
                                SoundEvent.createVariableRangeEvent(
                                        ResourceLocation.parse("kuayue:lkj2000/" + path)),
                                1));
    }
}
