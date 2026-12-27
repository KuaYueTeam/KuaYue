package cn.kycraft.kuayue.interlocking.survey;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.TaffyPosition;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;

/** Only track geometry is custom drawn. The enclosing LDLib view supplies layout, clipping and input. */
final class SurveyMapView extends UIElement {
    private final SurveyWorkspaceLayout workspace;
    private final UIElement tools = new UIElement();
    private int toolWidth, lastXPos = -1, lastYPos = -1;
    private boolean pressed, dragged;
    private float startX, startY, lastX, lastY;

    SurveyMapView(SurveyWorkspaceLayout workspace) {
        this.workspace = workspace;
        setId("survey_canvas");
        tools.layout(l -> l.positionType(TaffyPosition.ABSOLUTE).height(19).paddingAll(2)
                .gapAll(1).flexDirection(FlexDirection.ROW));
        tools.style(s -> s.backgroundTexture(new ColorRectTexture(0xff101c25)));
        tools.setDisplay(false);
        addChild(tools);
        addEventListener(UIEvents.TICK, e -> workspace.placeTools());
        addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button != 0 || e.target != this) return;
            pressed = true;
            dragged = false;
            startX = lastX = x(e);
            startY = lastY = y(e);
        });
        addEventListener(UIEvents.MOUSE_MOVE, e -> {
            if (!pressed) return;
            float x = x(e), y = y(e);
            if (!dragged && Math.hypot(x - startX, y - startY) < 2) return;
            dragged = true;
            workspace.pan(x - lastX, y - lastY);
            lastX = x;
            lastY = y;
        });
        addEventListener(UIEvents.MOUSE_UP, e -> {
            if (e.button != 0 || !pressed) return;
            pressed = false;
            if (!dragged) workspace.selectAt(x(e), y(e));
        });
        addEventListener(UIEvents.MOUSE_LEAVE, e -> pressed = false);
        addEventListener(UIEvents.MOUSE_WHEEL, e -> {
            workspace.zoom(e.deltaY, x(e), y(e));
            e.stopPropagation();
        });
    }

    void clearTools() {
        tools.clearAllChildren();
        tools.setDisplay(false);
        toolWidth = 0;
        lastXPos = lastYPos = -1;
    }

    void tool(UIElement control, int width) {
        toolWidth += width + 1;
        tools.addChild(control.layout(l -> l.width(width).height(15).paddingAll(0)));
    }

    void place(int x, int y) {
        if (toolWidth == 0) return;
        int width = toolWidth + 3, w = (int) getSizeWidth(), h = (int) getSizeHeight();
        boolean fits = x >= 0 && y >= 0 && x < w && y < h && w >= width && h > 36;
        if (!fits) {
            tools.setDisplay(false);
            lastXPos = -1;
            return;
        }
        int left = Math.clamp(x - width / 2, 0, w - width);
        int top = y > 28 ? y - 28 : y + 9;
        if (left == lastXPos && top == lastYPos) return;
        lastXPos = left;
        lastYPos = top;
        tools.layout(l -> l.width(width).left(left).top(top));
        tools.setDisplay(true);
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
