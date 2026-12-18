package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.lattice.rendering.models.mc.backend.GuiModelPreview;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIScreen;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Scroller;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.Locale;

import static com.lowdragmc.lowdraglib2.gui.ui.style.StyleOrigin.INLINE;

/** Client-only, session-local preferences; this demo never edits a world block. */
public final class OverheadSupportDemoScreen extends ModularUIScreen {
    // Add 180° around Y to the former initial view without changing the model's slider zero heading.
    private static final float DEFAULT_YAW = 1f + (float) Math.PI;
    private static final float DEFAULT_PITCH = .55f;
    private static final float DEFAULT_ZOOM = 2.5f;
    private static final float PITCH_LIMIT = (float) (Math.PI / 2);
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
        // Compact text keeps both panels usable even at vanilla's minimum GUI width.
        int fontSize = width < 420 ? 7 : 9;
        for (var caption : editor.captions) caption.lss("font-size", fontSize, INLINE);
        for (var field : editor.fields) {
            field.lss("width", width < 420 ? 34 : 44, INLINE);
            field.lss("font-size", width < 420 ? 7 : 8, INLINE);
        }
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
            if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                editor.yaw += (float) dx * .012f;
                editor.pitch = Math.clamp(editor.pitch + (float) dy * .012f, -PITCH_LIMIT, PITCH_LIMIT);
            } else {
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

    @Override public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (editor.viewport.contains(x, y)) {
            editor.zoom = Math.clamp(editor.zoom * (float) Math.exp(scrollY * .12), .25f, 8f);
            return true;
        }
        return super.mouseScrolled(x, y, scrollX, scrollY);
    }

    @Override public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            for (int i = 0; i < editor.fields.length; i++) {
                if (editor.fields[i].isFocused()) {
                    editor.commitField(i);
                    return true;
                }
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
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

    private static Button resetIcon(String tooltip) {
        var button = new ResetIconButton();
        button.lss("width", 14, INLINE).lss("height", 14, INLINE)
                .lss("padding", 1, INLINE).lss("flex-shrink", 0, INLINE);
        button.style(style -> style.tooltips(Component.literal(tooltip)));
        button.setFocusable(true);
        return button;
    }

    private static final class ResetIconButton extends Button {
        private ResetIconButton() { noText(); }

        @Override public void drawBackgroundAdditional(GUIContext context) {
            super.drawBackgroundAdditional(context);
            // Draw after the preview FBO has been composited and the GUI target restored.
            context.postRendering(post -> {
                float size = Math.min(10, Math.min(getContentWidth(), getContentHeight()));
                post.pose.pushPose();
                try {
                    post.pose.translate(0, 0, 1);
                    post.drawTexture(Icons.REPLAY, getContentX() + (getContentWidth() - size) / 2,
                            getContentY() + (getContentHeight() - size) / 2, size, size);
                } finally { post.pose.popPose(); }
            });
        }
    }

    private static final class Editor {
        private static final String[] NAMES = {
                "承力索连接点 x", "承力索连接点 y", "接触线连接点 x", "接触线连接点 y",
                "整体偏移 x", "整体偏移 y", "整体偏移 z", "整体旋转 y"};
        private static final float[] MIN = {-.4f, -.1f, -.2f, -.1f, -1, -1, -1, -180};
        private static final float[] MAX = {.3f, .5f, .1f, .1f, 1, 1, 1, 180};
        private final SteppedScroller[] sliders = new SteppedScroller[8];
        private final TextElement[] captions = new TextElement[8];
        private final TextField[] fields = new TextField[8];
        private final Button[] resets = new Button[8];
        private final TextElement status = label("");
        private final OverheadSupportPreviewSource source = new OverheadSupportPreviewSource();
        private final GuiModelPreview preview = new GuiModelPreview(source);
        private final PreviewElement viewport = new PreviewElement(this);
        private final Button[] buttons = new Button[3];
        private final Button resetViewButton = resetIcon("重置视角");
        private final UIElement root;
        private final ModularUI ui;
        private OverheadSupportDemoScreen screen;
        private float yaw = DEFAULT_YAW;
        private float pitch = DEFAULT_PITCH;
        private float zoom = DEFAULT_ZOOM;
        private float panX;
        private float panY;

        private Editor() {
            var controls = new UIElement().lss("gap", 1, INLINE);
            controls.layout(layout -> layout.flex(1));
            for (int i = 0; i < sliders.length; i++) {
                final int index = i;
                sliders[i] = new SteppedScroller(MIN[i], MAX[i], i == 7 ? .5f : .01f);
                sliders[i].setOnValueChanged(value -> changed());
                sliders[i].lss("height", 10, INLINE).lss("min-width", 0, INLINE);
                sliders[i].layout(layout -> layout.flex(1));
                sliders[i].setScrollBarSize(8);
                sliders[i].setFocusable(true);
                captions[i] = label(NAMES[i]);
                fields[i] = new TextField();
                // Keep STRING mode: typing, wheel and blur must never apply a numeric value.
                fields[i].lss("height", 12, INLINE).lss("padding", 1, INLINE).lss("flex-shrink", 0, INLINE);
                fields[i].style(style -> style.tooltips(Component.literal("输入后按回车应用")));
                fields[i].addEventListener(UIEvents.BLUR, event -> syncField(index));
                resets[i] = resetIcon("重置" + NAMES[i]).setOnClick(event -> {
                    stopSliderDrag();
                    sliders[index].setValue(0f, false);
                    changed();
                    syncField(index);
                });
                resets[i].lss("width", 12, INLINE).lss("height", 12, INLINE);
                var adjustment = new UIElement().lss("flex-direction", "row", INLINE)
                        .lss("align-items", "center", INLINE).lss("gap", 2, INLINE)
                        .addChildren(sliders[i], fields[i], resets[i]);
                var row = new UIElement().lss("gap", 1, INLINE).addChildren(captions[i], adjustment);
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
            parameters.lss("width", "50%", INLINE).lss("height", "100%", INLINE);
            viewport.layout(layout -> layout.flex(1));
            var hint = label("左键：旋转 · 右键：平移 · 滚轮：缩放");
            hint.lss("font-size", 8, INLINE).lss("flex-shrink", 0, INLINE);
            var title = label("接触网挂架 a1");
            title.layout(layout -> layout.flex(1));
            resetViewButton.setOnClick(event -> resetView());
            var previewHeader = new UIElement().lss("flex-direction", "row", INLINE)
                    .lss("align-items", "center", INLINE).lss("flex-shrink", 0, INLINE)
                    .addChildren(title, resetViewButton);
            var previewPanel = new UIElement().addClass("preview_bg").lss("gap", 2, INLINE)
                    .lss("min-width", 0, INLINE).addChildren(previewHeader, viewport, hint);
            previewPanel.lss("width", "50%", INLINE).lss("height", "100%", INLINE);
            root = new UIElement().addClass("panel_bg").lss("padding", 3, INLINE).lss("gap", 0, INLINE)
                    .lss("flex-direction", "row", INLINE).addChildren(previewPanel, parameters);
            // GDP is applied to the entire tree; 2.2.1's buttons/scrollers also default to GDP sprites.
            ui = ModularUI.of(UI.of(root, StylesheetManager.GDP));
            refreshFields();
        }

        private void resetView() {
            if (screen != null) screen.dragButton = -1;
            yaw = DEFAULT_YAW;
            pitch = DEFAULT_PITCH;
            zoom = DEFAULT_ZOOM;
            panX = panY = 0;
        }

        private void commitField(int index) {
            try {
                double input = Double.parseDouble(fields[index].getText().trim());
                if (Double.isNaN(input)) throw new NumberFormatException("NaN");
                // Clamp to the closest endpoint, preserving typed precision independently of pointer step.
                float value = (float) Math.clamp(input, (double) MIN[index], (double) MAX[index]);
                stopSliderDrag();
                sliders[index].setValue(value, false);
                changed();
                syncField(index);
            } catch (NumberFormatException invalid) {
                status.setText("请输入有效数值", false);
            }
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
            refreshFields();
            status.setText("未保存", false);
        }

        private void refreshFields() {
            for (int i = 0; i < sliders.length; i++) if (!fields[i].isFocused()) syncField(i);
        }

        private void syncField(int index) {
            // Preserve extra manually entered precision instead of displaying a different rounded value.
            float value = sliders[index].getValue();
            int decimals = index == 7 ? 1 : 2;
            String text = String.format(Locale.ROOT, "%." + decimals + "f", value);
            if (Math.abs(Float.parseFloat(text) - value) > .000001f) text = Float.toString(value);
            fields[index].setText(text, false);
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
                editor.preview.setView(editor.yaw, editor.pitch, editor.zoom, editor.panX, editor.panY);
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
