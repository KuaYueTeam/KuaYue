package cn.kycraft.kuayue.interlocking.signal.client;

import cn.kycraft.kuayue.interlocking.signal.semaphore.SemaphoreModel;
import cn.kycraft.kuayue.interlocking.signal.semaphore.SignalInstallationDisplay;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;
import cn.kycraft.kuayue.interlocking.survey.PaperSymbolRenderer;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;

import cn.kycraft.lattice.rendering.models.mc.backend.GuiModelPreview;

import net.minecraft.client.Minecraft;

import java.util.function.Consumer;

/** Both views consume the same unsaved installation. The camera belongs to the editor. */
final class SignalConfigurationPreview extends UIElement {
    private static final Consumer<Runnable> DRAW_IMMEDIATELY = resolveImmediateDraw();

    // LDLib 2.2.50+ records UI draws separately from GuiGraphics. Drain that queue
    // before the preview binds its framebuffer, and keep model draws out of it.
    private static Consumer<Runnable> resolveImmediateDraw() {
        try {
            var draw = Class.forName("com.lowdragmc.lowdraglib2.gui.ui.rendering.batch.UIBatching")
                    .getMethod("drawImmediately", Runnable.class);
            return action -> {
                try {
                    draw.invoke(null, action);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException("Failed to draw signal preview", e);
                }
            };
        } catch (ClassNotFoundException | NoSuchMethodException unavailable) {
            return Runnable::run;
        }
    }

    private SignalConfiguration configuration;
    private int indicatorMask;
    private String number = "";
    private SemaphoreModel assembly;
    private GuiModelPreview camera;
    private float yaw, pitch, zoom;
    private float mouseX, mouseY;
    private boolean dragging;

    SignalConfigurationPreview() {
        resetView();
        addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    dragging = true;
                    mouseX = e.x;
                    mouseY = e.y;
                });
        addEventListener(
                UIEvents.MOUSE_MOVE,
                e -> {
                    if (!dragging) return;
                    yaw += (e.x - mouseX) * .018f;
                    pitch = Math.clamp(pitch + (e.y - mouseY) * .018f, -1.4f, 1.4f);
                    mouseX = e.x;
                    mouseY = e.y;
                });
        addEventListener(UIEvents.MOUSE_UP, e -> dragging = false);
        addEventListener(UIEvents.MOUSE_LEAVE, e -> dragging = false);
        addEventListener(UIEvents.DOUBLE_CLICK, e -> resetView());
        addEventListener(
                UIEvents.MOUSE_WHEEL,
                e -> {
                    zoom = Math.clamp(zoom * (float) Math.exp(.14 * e.deltaY), .45f, 5f);
                    e.stopPropagation();
                });
    }

    private void resetView() {
        yaw = (float) Math.toRadians(159);
        pitch = .17f;
        zoom = 1.18f;
    }

    int indicatorMask() {
        return indicatorMask;
    }

    void show(SignalConfiguration value, int mask) {
        show(value, mask, "");
    }

    void show(SignalConfiguration value, int mask, String signNumber) {
        setDisplay(true);
        String nextNumber = signNumber == null ? "" : signNumber;
        if (value.equals(configuration) && mask == indicatorMask && nextNumber.equals(number))
            return;
        indicatorMask = mask;
        configuration = value;
        number = nextNumber;
        if (assembly != null)
            assembly.update(
                    SignalInstallationDisplay.preview(value, mask).signText(number));
    }

    @Override
    public void drawBackgroundAdditional(GUIContext context) {
        if (configuration == null) return;
        if (assembly == null) {
            assembly = SemaphoreModel.preview(Minecraft.getInstance().level, configuration);
            if (indicatorMask != 0 || !number.isEmpty())
                assembly.update(
                        SignalInstallationDisplay.preview(configuration, indicatorMask)
                                .signText(number));
            camera = new GuiModelPreview(assembly.borrowedSource());
        }
        var g = context.graphics;
        int x = Math.round(getContentX()), y = Math.round(getContentY());
        int w = Math.round(getContentWidth()), h = Math.round(getContentHeight());
        int divider = y + h - 50;
        g.fillGradient(x, y, x + w, divider, 0xff536778, 0xff93a7b3);
        g.fill(x, divider, x + w, y + h, 0xff20252b);
        PaperSymbolRenderer.preview(g, configuration, x + w / 2 + 12, y + h - 9);
        if (assembly.tick()) {
            // Keep the heads in view as the long post moves below the close-up.
            float panY = configuration.highPost() ? Math.max(0, zoom - 1.18f) * .31f : 0;
            camera.setView(yaw, pitch, zoom, 0, panY);
            DRAW_IMMEDIATELY.accept(
                    () -> camera.render(g, x, y, w, divider - y, context.partialTick));
        }
    }

    @Override
    protected void onRemoved() {
        if (camera != null) {
            camera.close();
            assembly.close();
            camera = null;
            assembly = null;
        }
        super.onRemoved();
    }
}
