package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.interlocking.client.DrawingToolbar;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;

import java.util.ArrayList;
import java.util.List;

/** The map and its tools share the drawing viewport, including after redocking. */
final class SurveyMapView extends UIElement {
    private record Tool(String icon, String title, Runnable action) implements DrawingToolbar.Tool {
        @Override public boolean enabled() { return action != null; }
    }

    private final List<Tool> tools = new ArrayList<>();
    private Tool selected;
    private final SurveyWorkspaceLayout workspace;
    private boolean pressed, dragged, drawing, marking;
    private float startX, startY, lastX, lastY;

    SurveyMapView(SurveyWorkspaceLayout workspace) {
        this.workspace = workspace;
        setId("survey_canvas");
        addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.target != this) return;
            var tool = toolAt(x(e), y(e));
            if (tool != null) {
                e.stopPropagation();
                if (e.button == 0 && tool.enabled()) tool.action().run();
                return;
            }
            if (e.button != 0) return;
            pressed = true;
            dragged = false;
            startX = lastX = x(e);
            startY = lastY = y(e);
            marking = e.isCtrlDown() && workspace.startCentres(startX, startY);
            drawing = !marking && workspace.startLine(startX, startY);
        });
        addEventListener(UIEvents.MOUSE_MOVE, e -> {
            if (!pressed) return;
            float x = x(e), y = y(e);
            if (!dragged && Math.hypot(x - startX, y - startY) < 2) return;
            dragged = true;
            if (marking) workspace.dragCentres(lastX, lastY, x, y);
            else if (!drawing) workspace.pan(x - lastX, y - lastY);
            else if (toolAt(x, y) == null && toolAt(lastX, lastY) == null)
                workspace.dragLine(lastX, lastY, x, y);
            lastX = x;
            lastY = y;
        });
        addEventListener(UIEvents.MOUSE_UP, e -> {
            if (e.button != 0 || !pressed) return;
            pressed = false;
            if (marking) {
                marking = false;
                if (dragged && toolAt(x(e), y(e)) == null) {
                    workspace.dragCentres(lastX, lastY, x(e), y(e));
                    workspace.finishCentres();
                    return;
                }
                workspace.cancelCentres();
            }
            if (toolAt(x(e), y(e)) != null) return;
            if (drawing) workspace.endLine(x(e), y(e), dragged);
            else if (!dragged) workspace.selectAt(x(e), y(e));
        });
        addEventListener(UIEvents.MOUSE_LEAVE, e -> {
            pressed = false;
            cancelMarking();
        });
        addEventListener(UIEvents.MOUSE_WHEEL, e -> {
            if (!marking && toolAt(x(e), y(e)) == null) workspace.zoom(e.deltaY, x(e), y(e));
            e.stopPropagation();
        });
    }

    void cancelMarking() {
        if (!marking) return;
        pressed = marking = false;
        workspace.cancelCentres();
    }

    void clearTools() {
        tools.clear();
        selected = null;
    }

    void tool(String icon, String title, boolean active, Runnable action) {
        var tool = new Tool(icon, title, action);
        tools.add(tool);
        if (active) selected = tool;
    }

    int toolWidth(int height) {
        return DrawingToolbar.width(tools.size(), height);
    }

    private Tool toolAt(float x, float y) {
        return DrawingToolbar.hit(tools, (int) getSizeHeight(), (int) x, (int) y);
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
            int height = (int) getSizeHeight();
            int mx = (int) (mouse.x - x), my = (int) (mouse.y - y);
            boolean covered = toolAt(mx, my) != null;
            workspace.drawMap(graphics, (int) getSizeWidth(), height, covered ? -1 : mx, covered ? -1 : my);
            DrawingToolbar.draw(graphics, tools, selected, height, mx, my);
            graphics.flush();
        } finally {
            graphics.pose().popPose();
            context.disableScissor();
        }
    }
}
