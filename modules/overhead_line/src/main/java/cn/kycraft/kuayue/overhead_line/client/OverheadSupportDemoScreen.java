package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.lattice.rendering.models.mc.backend.GuiModelPreview;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIScreen;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Scroller;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.Locale;

import static com.lowdragmc.lowdraglib2.gui.ui.style.StyleOrigin.INLINE;

/** Client-only, session-local preferences; this demo never edits a world block. */
public final class OverheadSupportDemoScreen extends ModularUIScreen {
    // Positive pitch in ModelPreviewCamera looks down; only yaw can change via dragging.
    private static final float PITCH = .55f;
    private static float[] savedPreferences = new float[8];
    private final Editor editor;
    private boolean initialized;
    private boolean resizing;
    private boolean released;
    private int dragButton = -1;

    public OverheadSupportDemoScreen() { this(new Editor()); }

    private OverheadSupportDemoScreen(Editor editor) {
        super(editor.ui, Component.literal("接触网架调整"));
        this.editor = editor;
        editor.screen = this;
    }

    public static void open() { Minecraft.getInstance().setScreen(new OverheadSupportDemoScreen()); }

    @Override public void init() {
        detachUi();
        editor.root.lss("width", Math.max(1, width - 8), INLINE).lss("height", Math.max(1, height - 8), INLINE);
        // Compact text keeps the fixed 2:1 split usable even at vanilla's minimum GUI width.
        int fontSize = width < 420 ? 7 : 9;
        for (var caption : editor.captions) caption.lss("font-size", fontSize, INLINE);
        for (var button : editor.buttons) button.text.lss("font-size", width < 420 ? 6 : 9, INLINE);
        super.init();
        initialized = true;
    }

    @Override public void resize(Minecraft client, int width, int height) {
        resizing = true;
        dragButton = -1;
        try { super.resize(client, width, height); } finally { resizing = false; }
    }

    @Override public void tick() { super.tick(); modularUI.tick(); }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if ((button == GLFW.GLFW_MOUSE_BUTTON_LEFT || button == GLFW.GLFW_MOUSE_BUTTON_RIGHT)
                && editor.viewport.contains(x, y)) {
            dragButton = button;
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (dragButton >= 0 && button == dragButton) {
            if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) editor.yaw += (float) dx * .012f;
            else {
                editor.panX += (float) dx / Math.max(1, editor.viewport.getContentWidth());
                editor.panY += (float) dy / Math.max(1, editor.viewport.getContentHeight());
            }
            return true;
        }
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (dragButton >= 0 && button == dragButton) { dragButton = -1; return true; }
        boolean handled = super.mouseReleased(x, y, button);
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && modularUI.getDragHandler().isDragging())
            modularUI.getDragHandler().stopDrag();
        return handled;
    }

    private void detachUi() {
        dragButton = -1;
        if (!initialized) return;
        initialized = false;
        try {
            modularUI.getDragHandler().stopDrag();
            modularUI.clearFocus();
            modularUI.onRemoved();
        } finally { modularUI.setScreen(null); }
    }

    @Override public void removed() {
        if (resizing) { detachUi(); return; }
        if (released) return;
        released = true;
        try { detachUi(); }
        finally { try { editor.preview.close(); } finally { super.removed(); } }
    }

    private static TextElement label(String value) { return new Label().setText(value, false); }

    private static final class Editor {
        private static final String[] NAMES = {
                "承力索连接点 x", "承力索连接点 y", "接触线连接点 x", "接触线连接点 y",
                "整体偏移 x", "整体偏移 y", "整体偏移 z", "整体旋转 y"};
        private final SteppedScroller[] sliders = new SteppedScroller[8];
        private final TextElement[] captions = new TextElement[8];
        private final TextElement[] numbers = new TextElement[8];
        private final TextElement status = label("默认值 · 单位：方块");
        private final OverheadSupportPreviewSource source = new OverheadSupportPreviewSource();
        private final GuiModelPreview preview = new GuiModelPreview(source);
        private final PreviewElement viewport = new PreviewElement(this);
        private final Button[] buttons = new Button[3];
        private final UIElement root;
        private final ModularUI ui;
        private OverheadSupportDemoScreen screen;
        private float yaw = 1.0f;
        private float panX;
        private float panY;

        private Editor() {
            var controls = new UIElement().lss("gap", 1, INLINE);
            controls.layout(layout -> layout.flex(1));
            for (int i = 0; i < sliders.length; i++) {
                float range = i < 4 ? .5f : i == 7 ? 180 : 1;
                sliders[i] = new SteppedScroller(-range, range, i == 7 ? .5f : .01f);
                sliders[i].setOnValueChanged(value -> changed());
                sliders[i].lss("height", 8, INLINE).lss("flex-shrink", 0, INLINE);
                sliders[i].setScrollBarSize(8);
                sliders[i].setFocusable(true);
                captions[i] = label(NAMES[i]);
                captions[i].layout(layout -> layout.flex(1));
                numbers[i] = label("");
                numbers[i].lss("font-size", 7, INLINE).lss("width", 31, INLINE);
                var caption = new UIElement().lss("flex-direction", "row", INLINE)
                        .addChildren(captions[i], numbers[i]);
                var row = new UIElement().lss("gap", 1, INLINE).addChildren(caption, sliders[i]);
                row.layout(layout -> layout.flex(1));
                controls.addChild(row);
            }
            buttons[0] = new Button().setText("保存", false).setOnClick(event -> {
                stopSliderDrag();
                savedPreferences = values();
                status.setText("已保存本次客户端偏好", false);
            });
            buttons[1] = new Button().setText("取消", false).setOnClick(event -> screen.onClose());
            buttons[2] = new Button().setText("应用偏好", false).setOnClick(event -> {
                stopSliderDrag();
                for (int i = 0; i < sliders.length; i++) sliders[i].setValue(savedPreferences[i], false);
                changed();
                status.setText("已应用保存的偏好", false);
            });
            for (var button : buttons) {
                button.layout(layout -> layout.flex(1));
                button.lss("padding", 1, INLINE).lss("height", 16, INLINE).lss("min-width", 0, INLINE);
                button.setFocusable(true);
            }
            var actions = new UIElement().lss("flex-direction", "row", INLINE).lss("gap", 2, INLINE)
                    .lss("flex-shrink", 0, INLINE).addChildren(buttons);
            status.lss("font-size", 7, INLINE).lss("height", 10, INLINE).lss("flex-shrink", 0, INLINE);
            var parameters = new UIElement().addClass("panel_bg").lss("padding", 3, INLINE)
                    .lss("gap", 2, INLINE).lss("min-width", 0, INLINE)
                    .addChildren(label("接触网架调整"), controls, status, actions);
            parameters.lss("width", "33.333333%", INLINE).lss("height", "100%", INLINE);
            viewport.layout(layout -> layout.flex(1));
            var hint = label("左键：水平旋转 · 右键：平移");
            hint.lss("font-size", 8, INLINE).lss("flex-shrink", 0, INLINE);
            var previewPanel = new UIElement().addClass("preview_bg").lss("gap", 2, INLINE)
                    .lss("min-width", 0, INLINE).addChildren(label("接触网挂架 a1 · IK 已启用"), viewport, hint);
            previewPanel.lss("width", "66.666667%", INLINE).lss("height", "100%", INLINE);
            root = new UIElement().addClass("panel_bg").lss("padding", 3, INLINE).lss("gap", 0, INLINE)
                    .lss("flex-direction", "row", INLINE).addChildren(previewPanel, parameters);
            // GDP is applied to the entire tree; 2.2.1's buttons/scrollers also default to GDP sprites.
            ui = ModularUI.of(UI.of(root, StylesheetManager.GDP));
            refreshNumbers();
        }

        private float[] values() {
            var values = new float[sliders.length];
            for (int i = 0; i < values.length; i++) values[i] = sliders[i].getValue();
            return values;
        }

        private void stopSliderDrag() {
            if (screen != null && screen.modularUI.getDragHandler().isDragging())
                screen.modularUI.getDragHandler().stopDrag();
        }

        private void changed() {
            source.setValues(values());
            refreshNumbers();
            status.setText("未保存 · 单位：方块 / 度", false);
        }

        private void refreshNumbers() {
            for (int i = 0; i < sliders.length; i++) numbers[i].setText(String.format(Locale.ROOT,
                    i == 7 ? "%.1f°" : "%.2f", sliders[i].getValue()), false);
        }
    }

    private static final class SteppedScroller extends Scroller.Horizontal {
        private final float step;
        private SteppedScroller(float min, float max, float step) {
            this.step = step;
            setRange(min, max);
            setValue(0f, false);
            scrollerStyle(style -> style.scrollDelta(step / (max - min)));
        }
        @Override public Scroller setValue(Float value, boolean notifyChange) {
            if (value != null && notifyChange && step > 0) {
                value = getMinValue() + Math.round((value - getMinValue()) / step) * step;
                if (Math.abs(value) < step * .001f) value = 0f;
            }
            return super.setValue(value, notifyChange);
        }
    }

    private static final class PreviewElement extends UIElement {
        private final Editor editor;
        private PreviewElement(Editor editor) { this.editor = editor; }
        private boolean contains(double x, double y) {
            return UIElement.isMouseOverRect(getContentX(), getContentY(), getContentWidth(), getContentHeight(), x, y);
        }
        @Override public void drawBackgroundAdditional(GUIContext context) {
            int x = Math.round(getContentX()), y = Math.round(getContentY());
            int width = Math.round(getContentWidth()), height = Math.round(getContentHeight());
            if (width <= 0 || height <= 0) return;
            var graphics = context.graphics;
            graphics.enableScissor(x, y, x + width, y + height);
            try {
                graphics.fillGradient(x, y, x + width, y + height, 0xFF78B9EE, 0xFFFFFFFF);
                // GuiModelPreview composites its transparent FBO with premultiplied alpha.
                editor.preview.setView(editor.yaw, PITCH, 2.5f, editor.panX, editor.panY);
                if (!editor.preview.render(graphics, x, y, width, height, context.partialTick)) {
                    String failure = editor.preview.failure();
                    String text = failure == null || failure.contains("empty or unavailable")
                            ? "正在加载 a1 模型…" : "预览错误：" + failure;
                    graphics.drawString(Minecraft.getInstance().font,
                            Minecraft.getInstance().font.plainSubstrByWidth(text, Math.max(1, width - 12)),
                            x + 6, y + 6, 0xFF25384B, false);
                }
            } finally { graphics.disableScissor(); }
        }
    }
}
