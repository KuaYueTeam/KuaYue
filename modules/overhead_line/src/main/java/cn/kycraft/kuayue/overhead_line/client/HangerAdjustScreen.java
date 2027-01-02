package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.overhead_line.block.support.HangerAdjustment;
import cn.kycraft.kuayue.overhead_line.block.support.HangerCatalog;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelPose;
import cn.kycraft.kuayue.overhead_line.network.HangerEditNetwork;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIScreen;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Scroller;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import cn.kycraft.lattice.rendering.models.mc.backend.GuiModelPreview;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

import cn.kycraft.kuayue.overhead_line.block.support.HangerRig;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;

import static com.lowdragmc.lowdraglib2.gui.ui.style.StyleOrigin.INLINE;

/** A client-side draft with an acknowledged, revisioned server session. */
public final class HangerAdjustScreen extends ModularUIScreen {
    // The preview camera's +PI/2 yaw looks toward world +X (East).
    private static final float DEFAULT_PREVIEW_YAW = (float) (Math.PI / 2);
    private final Editor editor;
    private boolean uiInitialized;
    private boolean resizing;
    private boolean released;
    private boolean editMouseHeld;
    private int previewDragButton = -1;

    public HangerAdjustScreen(HangerEditNetwork.Open data) {
        this(new Editor(data));
    }

    private HangerAdjustScreen(Editor editor) {
        super(editor.ui, Component.literal("挂架调节"));
        this.editor = editor;
        editor.screen = this;
    }

    @Override
    public void init() {
        // ModularUIScreen reuses its UI on resize. Release only UI-owned transient layers;
        // the preview is owned by this Screen and survives this detach/reinitialization.
        detachUi();
        editor.root.lss("width", Math.max(280, Math.min(520, width - 12)), INLINE);
        editor.previewElement.lss("height", Math.max(110, Math.min(200, height - 92)), INLINE);
        super.init();
        uiInitialized = true;
        editor.focusControl();
    }

    @Override
    public void resize(Minecraft client, int width, int height) {
        resizing = true;
        try {
            editMouseHeld = false;
            previewDragButton = -1;
            super.resize(client, width, height);
        } finally {
            resizing = false;
        }
    }

    @Override
    public void tick() {
        super.tick();
        modularUI.tick();
        if (editor.draft.saving() && ++editor.waitTicks >= 200) {
            editor.draft.sendFailed();
            editor.showSaveStatus();
            editor.status.setText(Component.literal("保存响应超时，请重新打开确认").withStyle(ChatFormatting.RED));
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if ((button == GLFW.GLFW_MOUSE_BUTTON_LEFT || button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE)
                && editor.previewElement.contains(mouseX, mouseY)) {
            previewDragButton = button;
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            editMouseHeld = true;
            for (int i = 0; i < editor.controls.length; i++) {
                if (editor.controls[i].isMouseOver((float) mouseX, (float) mouseY)) {
                    editor.selectedControl = i;
                    editor.refreshLabels();
                    break;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button == previewDragButton) {
            if (button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
                editor.panX += (float) dragX / Math.max(1, editor.previewElement.getContentWidth());
                editor.panY += (float) dragY / Math.max(1, editor.previewElement.getContentHeight());
            } else {
                editor.yaw += (float) dragX * .012f;
                editor.pitch = Math.clamp(editor.pitch + (float) dragY * .012f, -1.5f, 1.5f);
            }
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == previewDragButton) {
            previewDragButton = -1;
            return true;
        }
        boolean handled = super.mouseReleased(mouseX, mouseY, button);
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            editMouseHeld = false;
            // A release outside the widget can bypass its handler in vanilla's dispatch.
            // End the preview drag only. A released slider never applies changes to the world.
            if (modularUI.getDragHandler().isDragging()) modularUI.getDragHandler().stopDrag();
        }
        return handled;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (editor.previewElement.contains(mouseX, mouseY)) {
            editor.zoom = Math.clamp(editor.zoom * (float) Math.exp(scrollY * .12), .25f, 6f);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        for (int i = 0; i < editor.fields.length; i++) {
            if (!editor.fields[i].isFocused()) continue;
            editor.selectedControl = i;
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                editor.focusControl();
                return true;
            }
            if (keyCode != GLFW.GLFW_KEY_TAB) return super.keyPressed(keyCode, scanCode, modifiers);
        }
        if (keyCode == GLFW.GLFW_KEY_TAB) {
            editor.selectedControl = Math.floorMod(editor.selectedControl + (hasShiftDown() ? -1 : 1),
                    editor.controls.length);
            editor.focusControl();
            return true;
        }
        if (editor.selectedControl < editor.sliders.length) {
            var slider = editor.sliders[editor.selectedControl];
            int direction = switch (keyCode) {
                case GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_DOWN -> -1;
                case GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_UP -> 1;
                default -> 0;
            };
            if (direction != 0) {
                if (slider.isActive()) slider.setValue(slider.getValue()
                        + direction * slider.increment * (hasShiftDown() ? 10 : 1), true);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_HOME || keyCode == GLFW.GLFW_KEY_END) {
                if (slider.isActive()) slider.setValue(keyCode == GLFW.GLFW_KEY_HOME
                        ? slider.getMinValue() : slider.getMaxValue(), true);
                return true;
            }
        } else if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER
                || keyCode == GLFW.GLFW_KEY_SPACE) {
            if (editor.selectedControl == editor.sliders.length) editor.save();
            else if (editor.selectedControl == editor.sliders.length + 1) editor.reset();
            else onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    public void acceptState(HangerEditNetwork.State data) {
        editor.accept(data);
    }

    @Override
    public void onClose() {
        try {
            editor.cancel();
        } finally {
            super.onClose();
        }
    }

    private void detachUi() {
        if (!uiInitialized) return;
        uiInitialized = false;
        try {
            modularUI.getDragHandler().stopDrag();
            modularUI.clearFocus();
            modularUI.onRemoved();
        } finally {
            modularUI.setScreen(null);
        }
    }

    @Override
    public void removed() {
        if (resizing) {
            detachUi();
            return;
        }
        if (released) return;
        released = true;
        try {
            editor.cancel();
        } finally {
            try {
                detachUi();
            } finally {
                try {
                    editor.preview.close();
                } finally {
                    super.removed();
                }
            }
        }
    }

    /** Copies by property name and value, including cardinal facing and diagonal orientation. */
    private static TextElement label(String text) {
        return new Label().setText(text, false);
    }

    private static final class Editor {
        private final BlockPos pos;
        private final long token;
        private final java.util.List<HangerRig.Control> specs;
        private final TextField[] fields;
        private final TextElement[] captions;
        private final SteppedScroller[] sliders;
        private final UIElement[] controls;
        private final TextElement status = label("已保存");
        private final HangerPreviewSource source;
        private final GuiModelPreview preview;
        private final PreviewElement previewElement;
        private final UIElement root;
        private final ModularUI ui;
        private HangerAdjustScreen screen;
        private HangerCatalog.Variant variant;
        private HangerAdjustment adjustment;
        private BlockState serverState;
        private OverheadModelPose.Adjustment rootAdjustment;
        private int selectedControl = 0;
        private final HangerEditDraft draft;
        private final Button saveButton;
        private float yaw = DEFAULT_PREVIEW_YAW;
        private float pitch = .35f;
        private float zoom = 1f;
        private float panX;
        private float panY;

        private Editor(HangerEditNetwork.Open data) {
            pos = data.pos().immutable();
            token = data.token();
            variant = HangerCatalog.find(data.variant());
            if (variant == null) throw new IllegalArgumentException("Unknown hanger variant: " + data.variant());
            specs = HangerRig.forModel(variant.support().model()).controls();
            adjustment = data.adjustment();
            draft = new HangerEditDraft(data.variant(), data.adjustment());
            serverState = data.state();
            rootAdjustment = data.rootAdjustment();
            int n = specs.size();
            sliders = new SteppedScroller[n];
            fields = new TextField[n];
            captions = new TextElement[n];
            controls = new UIElement[n + 3];
            UIElement[] rows = new UIElement[n * 2 + 1];
            for (int i = 0; i < n; i++) {
                var spec = specs.get(i);
                var slider = sliders[i] = new SteppedScroller(spec.min(), spec.max(), spec.value(adjustment), spec.step());
                controls[i] = slider;
                rows[2 * i] = row(i, captions[i] = label(""));
                rows[2 * i + 1] = slider;
                slider.setOnValueChanged(value -> parametersChanged());
                slider.setFocusable(true);
                slider.lss("height", 8, INLINE);
                slider.lss("flex-shrink", 0, INLINE);
            }
            source = new HangerPreviewSource(serverState, rootAdjustment, adjustment);
            preview = new GuiModelPreview(source);
            previewElement = new PreviewElement(this);
            previewElement.lss("flex-shrink", 0, INLINE);
            saveButton = new Button().setText("保存", false).setOnClick(event -> save());
            Button reset = new Button().setText("重置", false).setOnClick(event -> reset());
            Button close = new Button().setText("关闭", false).setOnClick(event -> screen.onClose());
            saveButton.setFocusable(true);
            reset.setFocusable(true);
            close.setFocusable(true);
            saveButton.layout(layout -> layout.flex(1));
            reset.layout(layout -> layout.flex(1));
            close.layout(layout -> layout.flex(1));
            controls[n] = saveButton;
            controls[n + 1] = reset;
            controls[n + 2] = close;
            UIElement actions = new UIElement().lss("flex-direction", "row", INLINE)
                    .lss("gap", 5, INLINE).addChildren(saveButton, reset, close);
            rows[2 * n] = actions;
            UIElement parameters = new UIElement().lss("width", 150, INLINE)
                    .lss("flex-shrink", 0, INLINE).lss("gap", 3, INLINE)
                    .addChildren(rows);
            previewElement.layout(layout -> layout.flex(1));
            UIElement body = new UIElement().lss("flex-direction", "row", INLINE)
                    .lss("gap", 8, INLINE).addChildren(previewElement, parameters);
            root = new UIElement().lss("width", 520, INLINE)
                    .lss("flex-direction", "column", INLINE).lss("padding", 8, INLINE)
                    .lss("gap", 4, INLINE)
                    .addChildren(label("挂架调节 · " + variant.code()), body,
                            label("拖动仅预览 · 点击保存后更新挂架和线路"), status,
                            label("Tab 切换 · 方向键调整 · Shift 加速 · Home / End"));
            ui = ModularUI.of(UI.of(root));
            refreshLabels();
            showSaveStatus();
        }

        private void parametersChanged() {
            var next = adjustment;
            for (int i = 0; i < sliders.length; i++) next = specs.get(i).set(next, sliders[i].getValue());
            if (next.equals(adjustment)) return;
            adjustment = next;
            changed();
        }

        private void changed() {
            draft.change(variant.blockId(), adjustment);
            source.setDraft(serverState, rootAdjustment, adjustment);
            refreshLabels();
            showSaveStatus();
        }

        private void showSaveStatus() {
            String text = draft.saving() ? "保存中…" : draft.dirty() ? "未保存 · 世界与线路保持原状" : "已保存";
            status.setText(Component.literal(text).withStyle(draft.saving() || draft.dirty()
                    ? ChatFormatting.YELLOW : ChatFormatting.GREEN));
            saveButton.setActive(!draft.closed() && draft.dirty() && !draft.saving());
        }

        private void reset() {
            for (int i = 0; i < sliders.length; i++) sliders[i].setValue(specs.get(i).reset(), false);
            yaw = DEFAULT_PREVIEW_YAW;
            pitch = .35f;
            zoom = 1f;
            panX = panY = 0;
            parametersChanged();
            refreshLabels();
        }

        private void focusControl() {
            controls[selectedControl].focus();
            refreshLabels();
        }

        private String selected(int control, String text) {
            return (selectedControl == control ? "› " : "  ") + text;
        }

        private void refreshLabels() {
            for (int i = 0; i < fields.length; i++) {
                captions[i].setText(selected(i, specs.get(i).label()), false);
                if (!fields[i].isFocused()) syncField(i);
            }
        }

        private void syncField(int i) {
            fields[i].setText(Float.toString(sliders[i].getValue()), false);
        }

        private UIElement row(int i, TextElement title) {
            var slider = sliders[i];
            var input = fields[i] = new TextField();
            input.lss("width", 72, INLINE).lss("height", 14, INLINE);
            title.layout(layout -> layout.flex(1));
            input.setTextResponder(text -> {
                try {
                    float value = Float.parseFloat(text);
                    if (value >= slider.getMinValue() && value <= slider.getMaxValue()) {
                        // Preserve typed precision independently of the pointer step.
                        slider.setValue(value, false);
                        parametersChanged();
                    }
                } catch (NumberFormatException incomplete) {
                    // Allow intermediate input such as "-" and "." until focus leaves.
                }
            });
            input.addEventListener(com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents.BLUR, event -> syncField(i));
            return new UIElement().lss("flex-direction", "row", INLINE).addChildren(title, input);
        }

        /** The only apply path: called by the Save button or its keyboard activation. */
        private int waitTicks;

        private void save() {
            if (screen != null && screen.modularUI.getDragHandler().isDragging()) {
                screen.modularUI.getDragHandler().stopDrag();
            }
            if (Minecraft.getInstance().getConnection() == null) {
                status.setText(Component.literal("错误：连接已断开").withStyle(ChatFormatting.RED));
                return;
            }
            waitTicks = 0;
            var request = draft.beginSave();
            if (request == null) return;
            try {
                PacketDistributor.sendToServer(new HangerEditNetwork.Edit(pos, request.value().variant(),
                        request.value().adjustment(), token, request.revision(), false));
                showSaveStatus();
            } catch (RuntimeException failure) {
                draft.sendFailed();
                showSaveStatus();
                status.setText(Component.literal("错误：保存失败，请重试").withStyle(ChatFormatting.RED));
            }
        }

        /** End the session without ever serializing the unsaved draft as an apply request. */
        private void cancel() {
            int revision = draft.close();
            if (revision < 0 || Minecraft.getInstance().getConnection() == null) return;
            var saved = draft.confirmed();
            PacketDistributor.sendToServer(new HangerEditNetwork.Edit(pos, saved.variant(), saved.adjustment(),
                    token, revision, true));
        }

        private void accept(HangerEditNetwork.State data) {
            if (!pos.equals(data.pos()) || token != data.token()
                    || !draft.acknowledge(data.revision(), data.variant(), data.adjustment(), data.accepted())) return;
            serverState = data.state();
            rootAdjustment = data.rootAdjustment();
            var current = draft.current();
            var currentVariant = HangerCatalog.find(current.variant());
            if (currentVariant != null) {
                variant = currentVariant;
                adjustment = current.adjustment();
                // No notification: an acknowledgement must never look like another user edit.
                for (int i = 0; i < sliders.length; i++) sliders[i].setValue(specs.get(i).value(adjustment), false);
            }
            source.setDraft(serverState, rootAdjustment, adjustment);
            refreshLabels();
            showSaveStatus();
            if (!data.accepted()) {
                String message = data.message().isBlank() ? "服务器拒绝本次保存" : data.message();
                status.setText(Component.literal("保存失败：" + message).withStyle(ChatFormatting.RED));
            }
        }
    }

    /** LDLib's Scroller handles pointer input; quantization is shared by all input routes. */
    private static final class SteppedScroller extends Scroller.Horizontal {
        private final float increment;

        private SteppedScroller(float min, float max, float value, float increment) {
            this.increment = increment;
            setRange(min, max);
            setValue(value, false);
            scrollerStyle(style -> style.scrollDelta(increment / (max - min)));
        }

        @Override
        public Scroller setValue(Float value, boolean notifyChange) {
            if (notifyChange && value != null && increment > 0) {
                value = getMinValue() + Math.round((value - getMinValue()) / increment) * increment;
                // Avoid displaying -0.00 and turning a nominal reset into a tiny translation.
                if (Math.abs(value) < increment * .001f) value = 0f;
            }
            return super.setValue(value, notifyChange);
        }
    }

    /** Borrowed renderer: removal/reflow of this element must never close the Screen's preview. */
    private static final class PreviewElement extends UIElement {
        private final Editor editor;

        private PreviewElement(Editor editor) {
            this.editor = editor;
        }

        private boolean contains(double x, double y) {
            return UIElement.isMouseOverRect(getContentX(), getContentY(), getContentWidth(), getContentHeight(), x, y);
        }

        @Override
        public void drawBackgroundAdditional(GUIContext context) {
            GuiGraphics graphics = context.graphics;
            int x = Math.round(getContentX()), y = Math.round(getContentY());
            int width = Math.round(getContentWidth()), height = Math.round(getContentHeight());
            graphics.fill(x, y, x + width, y + height, 0xFF172027);
            for (int gridX = x + 16; gridX < x + width; gridX += 16) {
                graphics.fill(gridX, y, gridX + 1, y + height, 0xFF25313A);
            }
            for (int gridY = y + 16; gridY < y + height; gridY += 16) {
                graphics.fill(x, gridY, x + width, gridY + 1, 0xFF25313A);
            }
            editor.preview.setView(editor.yaw, editor.pitch, editor.zoom, editor.panX, editor.panY);
            if (!editor.preview.render(graphics, x, y, width, height, context.partialTick)) {
                var font = Minecraft.getInstance().font;
                graphics.drawString(font, "正在加载三维预览…", x + 6, y + 6, 0xFFD7E3EA, false);
                String failure = editor.preview.failure();
                if (failure != null && !failure.contains("empty or unavailable")) {
                    graphics.drawString(font, font.plainSubstrByWidth(failure, Math.max(1, width - 12)),
                            x + 6, y + 18, 0xFFFFA09A, false);
                }
            }
            drawNorth(graphics, x + width - 28, y + Math.min(27, height / 2));
        }

        private void drawNorth(GuiGraphics graphics, int centerX, int centerY) {
            // Use the exact camera rotation order; never apply the model's root or bone Z angle.
            Vector3f north = new Matrix4f().rotateX(editor.pitch).rotateY(editor.yaw)
                    .transformDirection(new Vector3f(0, 0, -1));
            float dx = north.x * 18, dy = -north.y * 18;
            int tipX = Math.round(centerX + dx), tipY = Math.round(centerY + dy);
            graphics.fill(centerX - 1, centerY - 1, centerX + 2, centerY + 2, 0xFF8EA5B2);
            float projectedLength = (float) Math.sqrt(dx * dx + dy * dy);
            if (projectedLength > 1) {
                line(graphics, centerX, centerY, tipX, tipY, 0xFFFF6B68);
                float ux = dx / projectedLength, uy = dy / projectedLength;
                float head = Math.min(5, projectedLength * .6f);
                line(graphics, tipX, tipY, Math.round(tipX - ux * head - uy * 3),
                        Math.round(tipY - uy * head + ux * 3), 0xFFFF6B68);
                line(graphics, tipX, tipY, Math.round(tipX - ux * head + uy * 3),
                        Math.round(tipY - uy * head - ux * 3), 0xFFFF6B68);
            } else {
                // Looking along North: a cross/dot keeps the depth direction unambiguous.
                graphics.drawString(Minecraft.getInstance().font, north.z < 0 ? "×" : "•",
                        centerX - 2, centerY - 4, 0xFFFF6B68, false);
            }
            graphics.drawString(Minecraft.getInstance().font, "北 N", tipX + 3, tipY - 7, 0xFFFF9A97, false);
        }

        private static void line(GuiGraphics graphics, int x1, int y1, int x2, int y2, int color) {
            int steps = Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1));
            for (int step = 0; step <= steps; step++) {
                float fraction = steps == 0 ? 0 : (float) step / steps;
                int x = Math.round(x1 + (x2 - x1) * fraction);
                int y = Math.round(y1 + (y2 - y1) * fraction);
                graphics.fill(x, y, x + 1, y + 1, color);
            }
        }
    }
}
