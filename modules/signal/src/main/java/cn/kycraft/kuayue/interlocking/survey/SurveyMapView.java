package cn.kycraft.kuayue.interlocking.survey;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;

/** Only track geometry is custom drawn. The enclosing LDLib view supplies layout, clipping and input. */
final class SurveyMapView extends UIElement {
    private final SurveyWorkspaceLayout workspace;
    private boolean pressed, dragged, drawing;
    private float startX, startY, lastX, lastY;

    SurveyMapView(SurveyWorkspaceLayout workspace) {
        this.workspace = workspace;
        setId("survey_canvas");
        addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button != 0 || e.target != this) return;
            pressed = true;
            dragged = false;
            startX = lastX = x(e);
            startY = lastY = y(e);
            drawing = workspace.startLine(startX, startY);
        });
        addEventListener(UIEvents.MOUSE_MOVE, e -> {
            if (!pressed) return;
            float x = x(e), y = y(e);
            if (!dragged && Math.hypot(x - startX, y - startY) < 2) return;
            dragged = true;
            if (drawing) workspace.dragLine(lastX, lastY, x, y);
            else workspace.pan(x - lastX, y - lastY);
            lastX = x;
            lastY = y;
        });
        addEventListener(UIEvents.MOUSE_UP, e -> {
            if (e.button != 0 || !pressed) return;
            pressed = false;
            if (drawing) workspace.endLine(x(e), y(e), dragged);
            else if (!dragged) workspace.selectAt(x(e), y(e));
        });
        addEventListener(UIEvents.MOUSE_LEAVE, e -> {
            pressed = false;
        });
        addEventListener(UIEvents.MOUSE_WHEEL, e -> {
            workspace.zoom(e.deltaY, x(e), y(e));
            e.stopPropagation();
        });
    }

    private float x(UIEvent event) {
        return getLocalMouse(event.x, event.y).x - getPositionX();
    }

    private float y(UIEvent event) {
        return getLocalMouse(event.x, event.y).y - getPositionY();
    }

    @Override
    public void drawBackgroundTexture(GUIContext context) {
        var graphics = context.graphics;
        var mouse = getLocalMouse(context.mouseX, context.mouseY);
        float x = getPositionX(), y = getPositionY();
        graphics.flush();
        context.enableScissor(x, y, getSizeWidth(), getSizeHeight());
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(x, y, 0);
            workspace.drawMap(graphics, (int) getSizeWidth(), (int) getSizeHeight(),
                    Math.round(mouse.x - x), Math.round(mouse.y - y));
            graphics.flush();
        } finally {
            graphics.pose().popPose();
            context.disableScissor();
        }
    }
}
