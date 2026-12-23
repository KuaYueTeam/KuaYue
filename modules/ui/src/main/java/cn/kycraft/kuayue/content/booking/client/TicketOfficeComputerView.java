package cn.kycraft.kuayue.content.booking.client;

import net.minecraft.client.gui.screens.Screen;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.lwjgl.glfw.GLFW;

/** Client-side camera controls while KasugaLib's monitor input layer is open. */
final class TicketOfficeComputerView {
    private double zoom = .7;
    private float yaw;
    private float pitch;

    static void register(IEventBus bus) {
        bus.addListener(TicketOfficeComputerView::drag);
        bus.addListener(TicketOfficeComputerView::zoom);
        bus.addListener(TicketOfficeComputerView::angles);
        bus.addListener(TicketOfficeComputerView::fov);
        bus.addListener(TicketOfficeComputerView::highlight);
    }

    private static void drag(ScreenEvent.MouseDragged.Pre event) {
        var view = TicketOfficeComputerPanel.activeView();
        if (view == null || event.getMouseButton() != GLFW.GLFW_MOUSE_BUTTON_MIDDLE) return;
        double sensitivity = .28 * view.zoom;
        view.yaw = (float) Math.clamp(view.yaw - event.getDragX() * sensitivity, -70, 70);
        view.pitch = (float) Math.clamp(view.pitch - event.getDragY() * sensitivity, -55, 55);
        event.setCanceled(true);
    }

    private static void zoom(ScreenEvent.MouseScrolled.Pre event) {
        var view = TicketOfficeComputerPanel.activeView();
        if (view == null || !Screen.hasShiftDown() || event.getScrollDeltaY() == 0) return;
        view.zoom = Math.clamp(view.zoom * Math.pow(.82, event.getScrollDeltaY()), .24, 1.0);
        event.setCanceled(true);
    }

    private static void angles(ViewportEvent.ComputeCameraAngles event) {
        var view = TicketOfficeComputerPanel.activeView();
        if (view == null) return;
        event.setYaw(event.getYaw() + view.yaw);
        event.setPitch(Math.clamp(event.getPitch() + view.pitch, -89.5f, 89.5f));
    }

    private static void fov(ViewportEvent.ComputeFov event) {
        var view = TicketOfficeComputerPanel.activeView();
        if (view == null || !event.usedConfiguredFov()) return;
        // Scale the perspective projection continuously rather than changing the user's FOV setting.
        event.setFOV(Math.toDegrees(2 * Math.atan(Math.tan(Math.toRadians(event.getFOV()) / 2) * view.zoom)));
    }

    private static void highlight(RenderHighlightEvent.Block event) {
        if (TicketOfficeComputerPanel.activeView() != null) event.setCanceled(true);
    }
}
