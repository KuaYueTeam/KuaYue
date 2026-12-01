package cn.kycraft.kuayue.content.scheduling.semaphore;

import com.lowdragmc.lowdraglib2.gui.holder.ModularUIScreen;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.ScrollDisplay;
import com.lowdragmc.lowdraglib2.gui.ui.data.ScrollerMode;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Scroller;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Switch;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import lib.kasuga.rendering.models.mc.backend.GuiModelPreview;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import org.appliedenergistics.yoga.YogaEdge;
import org.appliedenergistics.yoga.YogaFlexDirection;
import org.appliedenergistics.yoga.YogaJustify;
import org.appliedenergistics.yoga.YogaPositionType;

import java.util.ArrayList;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/**
 * LDLib2 control UI over one mounted {@link SemaphoreModel}: a live-rendered model view on the
 * left, and controls for the pole layout, per-light colours and the three control boxes on the
 * right.
 *
 * <p>All state is runtime state: light colours and the per-pole counts live in the model's display
 * instances and are mutated in place, so changing one control never resets the others. Box offsets
 * are edited in Blockbench pixels (16 px = 1 block), relative to the attachment origin behind the
 * base (see {@link CtrlboxDisplayModel}).</p>
 */
public final class SemaphorePreviewScreen extends ModularUIScreen {

    private static final int WIDTH = 470;
    private static final int HEIGHT = 262;
    private static final float PREVIEW_X = 8f, PREVIEW_Y = 8f, PREVIEW_W = 220f, PREVIEW_H = 240f;
    private static final float PANEL_X = 236f, PANEL_Y = 8f, PANEL_W = 226f, PANEL_H = 240f;
    private static final int MAX_LIGHTS = 8;
    /** Editable offset range in pixels (±4 blocks). */
    private static final int MAX_OFFSET_PX = 64;
    /** Translation key prefix for every user-facing string of this screen. */
    private static final String KEY = "semaphore_preview.kuayue.";

    private final SemaphoreModel model;
    private final Runnable onRemove;
    private LowerSemaphoreDisplayModel display;
    private CtrlboxDisplayModel boxes;

    private ModelPreview modelView;

    public SemaphorePreviewScreen(SemaphoreModel model, Runnable onRemove) {
        super(ModularUI.of(UI.of(new UIElement())), Component.translatable(KEY + "title"));
        this.model = model;
        this.onRemove = onRemove;
    }

    @Override
    public void init() {
        if (model.isClosed()) {
            Minecraft.getInstance().setScreen(null);
            return;
        }
        // Live instances: controls mutate them directly, updates never reset sibling controls.
        display = model.display();
        boxes = model.boxes();

        if (modelView != null) {
            modelView.closePreview();
            modelView = null;
        }

        // ModularUI centres itself from the root element size; it must be final before super.init().
        UIElement root = this.modularUI.ui.rootElement;
        root.layout(l -> l.setWidth(WIDTH).setHeight(HEIGHT));
        super.init();
        this.modularUI.setScreenAndInit(this);
        for (UIElement child : new ArrayList<>(root.getChildren())) root.removeChild(child);

        modelView = new ModelPreview();
        root.addChildren(modelView, panel());
    }

    @Override
    public void removed() {
        if (modelView != null) {
            modelView.closePreview();
            modelView = null;
        }
        super.removed();
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xEE10151C);
    }

    // --- right-hand controls ----------------------------------------------------------------

    private UIElement panel() {
        UIElement panel = new UIElement();
        panel.layout(l -> l.setPositionType(YogaPositionType.ABSOLUTE)
                .setWidth(PANEL_W).setHeight(PANEL_H)
                .setPosition(YogaEdge.LEFT, PANEL_X).setPosition(YogaEdge.TOP, PANEL_Y));

        ScrollerView scroller = new ScrollerView();
        scroller.scrollerStyle(st -> st
                .mode(ScrollerMode.VERTICAL)
                .horizontalScrollDisplay(ScrollDisplay.NEVER)
                .verticalScrollDisplay(ScrollDisplay.NEVER));

        UIElement column = new UIElement();
        column.layout(l -> l.setWidth(PANEL_W - 18)
                .setFlexDirection(YogaFlexDirection.COLUMN)
                .setJustifyContent(YogaJustify.FLEX_START));
        column.addChildren(yawRow(), row().addChildren(label(KEY + "dual", 44), dualSwitch()));
        if (display.isDual()) {
            column.addChild(countRow(KEY + "left_count", () -> display.getLeftCount(), n -> display.setLeftLightCount(n)));
            column.addChild(countRow(KEY + "right_count", () -> display.getRightCount(), n -> display.setRightLightCount(n)));
        } else {
            column.addChild(countRow(KEY + "count", () -> display.getLeftCount(), n -> display.setLeftLightCount(n)));
        }
        column.addChildren(
                boxSection(KEY + "box_large", boxes.getCtrlBox()),
                boxSection(KEY + "box_small", boxes.getSmallCtrlBox()),
                boxSection(KEY + "box_relay", boxes.getCtrlBox3()),
                removeButton());
        scroller.addChild(column);
        panel.addChild(scroller);
        return panel;
    }

    private UIElement row() {
        UIElement row = new UIElement();
        row.layout(l -> l.setWidth(PANEL_W - 18).setHeight(16)
                .setFlexDirection(YogaFlexDirection.ROW)
                .setJustifyContent(YogaJustify.FLEX_START)
                .setMargin(YogaEdge.BOTTOM, 4f));
        return row;
    }

    private Label label(String key, float width) {
        Label label = new Label();
        label.setText(Component.translatable(key));
        label.textStyle(t -> t.textColor(0xE6EDF7).adaptiveHeight(true));
        label.layout(l -> l.setWidth(width).setHeight(14).setMargin(YogaEdge.RIGHT, 4f));
        return label;
    }

    /** Yaw of the whole assembly, 0-359 degrees; only the rounded step change mutates the model. */
    private UIElement yawRow() {
        Label value = countValueLabel(display.getYaw());
        Scroller.Horizontal slider = new Scroller.Horizontal();
        slider.layout(l -> l.setWidth(118).setHeight(14).setMargin(YogaEdge.RIGHT, 4f));
        slider.setValue(display.getYaw() / 359f);
        slider.setOnValueChanged(v -> {
            int next = Math.round(v * 359);
            if (next != display.getYaw()) {
                display.setYaw(next);
                value.setText(Component.translatable(KEY + "yaw_value", next));
                model.update(display);
            }
        });
        return row().addChildren(label(KEY + "yaw", 44), slider, value);
    }

    private Switch dualSwitch() {
        Switch toggle = new Switch();
        toggle.layout(l -> l.setWidth(26).setHeight(14).setMargin(YogaEdge.RIGHT, 4f));
        toggle.setOn(display.isDual());
        toggle.registerValueListener(on -> {
            display.setDual(on);
            model.update(display);
            // The layout changes: one count row becomes two (or vice versa) and the light rows change.
            init();
        });
        return toggle;
    }

    /** One pole's light-count slider, range 1..MAX_LIGHTS; only the rounded step change mutates the model. */
    private UIElement countRow(String title, IntSupplier getter, IntConsumer setter) {
        Label value = countValueLabel(getter.getAsInt());
        Scroller.Horizontal slider = new Scroller.Horizontal();
        slider.layout(l -> l.setWidth(118).setHeight(14).setMargin(YogaEdge.RIGHT, 4f));
        slider.setValue((getter.getAsInt() - 1) / (float) (MAX_LIGHTS - 1));
        slider.setOnValueChanged(v -> {
            int next = 1 + Math.round(v * (MAX_LIGHTS - 1));
            if (next != getter.getAsInt()) {
                setter.accept(next);
                value.setText(Component.literal(String.valueOf(next)));
                model.update(display);
            }
        });
        return row().addChildren(label(title, 56), slider, value);
    }

    private Label countValueLabel(int value) {
        Label label = new Label();
        label.setText(Component.literal(String.valueOf(value)));
        label.textStyle(t -> t.textColor(0xFFFFFF).adaptiveHeight(true));
        label.layout(l -> l.setWidth(20).setHeight(14));
        return label;
    }

    /** One control box: a render toggle and its x/y/z offset fields in pixels. */
    private UIElement boxSection(String title, CtrlboxDisplayModel.CtrlBox state) {
        UIElement section = new UIElement();
        section.layout(l -> l.setWidth(PANEL_W - 18)
                .setFlexDirection(YogaFlexDirection.COLUMN)
                .setJustifyContent(YogaJustify.FLEX_START)
                .setMargin(YogaEdge.BOTTOM, 6f));
        UIElement header = row();
        header.addChildren(label(title, 76), boxSwitch(state));
        section.addChild(header);
        section.addChild(row().addChildren(
                label("x", 12), offsetField(state, 0),
                label("y", 12), offsetField(state, 1),
                label("z", 12), offsetField(state, 2)));
        return section;
    }

    private Switch boxSwitch(CtrlboxDisplayModel.CtrlBox state) {
        Switch toggle = new Switch();
        toggle.layout(l -> l.setWidth(26).setHeight(14).setMargin(YogaEdge.RIGHT, 4f));
        toggle.setOn(state.isRendered());
        toggle.registerValueListener(on -> {
            state.setRendered(on);
            model.boxes(boxes);
        });
        return toggle;
    }

    /** Edits one offset axis in pixels; invalid input is ignored, valid input applies immediately. */
    private TextField offsetField(CtrlboxDisplayModel.CtrlBox state, int axis) {
        TextField field = new TextField();
        field.layout(l -> l.setWidth(40).setHeight(14).setMargin(YogaEdge.RIGHT, 8f));
        field.setText(String.valueOf(offsetPx(state, axis)));
        field.setTextResponder(value -> {
            try {
                setOffsetPx(state, axis, Integer.parseInt(value.trim()));
                model.boxes(boxes);
            } catch (NumberFormatException ignored) {
                // Keep the previous position while the field holds a partial value.
            }
        });
        return field;
    }

    private static int offsetPx(CtrlboxDisplayModel.CtrlBox state, int axis) {
        return Math.round((float) (switch (axis) {
            case 0 -> state.getPosition().x;
            case 1 -> state.getPosition().y;
            default -> state.getPosition().z;
        }) * 16f);
    }

    private static void setOffsetPx(CtrlboxDisplayModel.CtrlBox state, int axis, int px) {
        px = Math.max(-MAX_OFFSET_PX, Math.min(MAX_OFFSET_PX, px));
        Vec3 position = state.getPosition();
        Vec3 next = switch (axis) {
            case 0 -> new Vec3(px / 16d, position.y, position.z);
            case 1 -> new Vec3(position.x, px / 16d, position.z);
            default -> new Vec3(position.x, position.y, px / 16d);
        };
        state.setPosition(next);
    }

    private Button removeButton() {
        Button button = new Button();
        button.setText(Component.translatable(KEY + "remove"));
        button.layout(l -> l.setWidth(88).setHeight(16).setMargin(YogaEdge.TOP, 6f));
        button.setOnClick(event -> {
            onRemove.run();
            Minecraft.getInstance().setScreen(null);
        });
        return button;
    }

    // --- model view ---------------------------------------------------------------------------

    /** Renders the mounted assembly into a Kasuga GUI preview; drag orbits, wheel zooms. */
    private final class ModelPreview extends UIElement {

        /** Shows the back of the model (yaw 180°) so the front turns 45° toward the viewer. */
        private static final float DEFAULT_YAW = (float) Math.toRadians(135.0);
        private static final float DEFAULT_PITCH = 0.42f;
        private static final float DEFAULT_ZOOM = 1.05f;
        private static final float MIN_ZOOM = 0.4f;
        private static final float MAX_ZOOM = 6.0f;

        private final GuiModelPreview preview;
        private float yaw = DEFAULT_YAW;
        private float pitch = DEFAULT_PITCH;
        private float zoom = DEFAULT_ZOOM;
        private int dragButton = -1;
        private double dragX;
        private double dragY;
        private boolean dragging;

        private ModelPreview() {
            preview = new GuiModelPreview(model.borrowedSource());
            preview.setView(yaw, pitch, zoom);
            layout(l -> l.setPositionType(YogaPositionType.ABSOLUTE)
                    .setWidth(PREVIEW_W).setHeight(PREVIEW_H)
                    .setPosition(YogaEdge.LEFT, PREVIEW_X).setPosition(YogaEdge.TOP, PREVIEW_Y));
            addEventListener(UIEvents.MOUSE_DOWN, this::onMouseDown);
            addEventListener(UIEvents.MOUSE_MOVE, this::onMouseMove);
            addEventListener(UIEvents.MOUSE_UP, this::onMouseUp);
            addEventListener(UIEvents.DOUBLE_CLICK, this::onDoubleClick);
            addEventListener(UIEvents.MOUSE_WHEEL, this::onWheel);
        }

        @Override
        public void drawBackgroundAdditional(GUIContext context) {
            preview.render(context.graphics, getContentX(), getContentY(),
                    Math.round(getContentWidth()), Math.round(getContentHeight()), context.partialTick);
        }

        @Override
        protected void onRemoved() {
            closePreview();
            super.onRemoved();
        }

        void closePreview() {
            preview.close();
        }

        private void onMouseDown(UIEvent event) {
            if (dragButton != -1) return;
            dragButton = event.button;
            dragX = event.x;
            dragY = event.y;
            dragging = false;
            event.stopPropagation();
        }

        private void onMouseMove(UIEvent event) {
            if (dragButton == -1) return;
            double dx = event.x - dragX;
            double dy = event.y - dragY;
            dragX = event.x;
            dragY = event.y;
            if (Math.abs(dx) < 0.5 && Math.abs(dy) < 0.5 && !dragging) return;
            dragging = true;
            yaw += (float) (dx * 0.01f);
            pitch = Math.max(-1.4f, Math.min(1.4f, pitch + (float) (dy * 0.01f)));
            preview.setView(yaw, pitch, zoom);
            event.stopPropagation();
        }

        private void onMouseUp(UIEvent event) {
            if (dragButton == -1) return;
            dragButton = -1;
            dragging = false;
            event.stopPropagation();
        }

        private void onDoubleClick(UIEvent event) {
            yaw = DEFAULT_YAW;
            pitch = DEFAULT_PITCH;
            zoom = DEFAULT_ZOOM;
            preview.setView(yaw, pitch, zoom);
            event.stopPropagation();
        }

        private void onWheel(UIEvent event) {
            zoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom * (float) Math.exp(event.deltaY * 0.15f)));
            preview.setView(yaw, pitch, zoom);
            event.stopPropagation();
        }
    }
}
