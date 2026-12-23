package cn.kycraft.kuayue.client.ui;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;

/** Leaves LDLib layout, focus and hit-testing unchanged, resolving only this subtree's pixels. */
public final class SupersampledPanel extends UIElement {
    private final PanelSurface surface;

    public SupersampledPanel(String label) {
        surface = new PanelSurface(label);
    }

    @Override
    public void drawBackgroundTexture(GUIContext context) {}

    @Override
    public void drawBackgroundOverlay(GUIContext context) {}

    @Override
    public void drawContents(GUIContext context) {
        if (!surface.draw(
                context,
                getPositionX(),
                getPositionY(),
                getSizeWidth(),
                getSizeHeight(),
                this::paint)) paint(context);
    }

    private void paint(GUIContext context) {
        super.drawBackgroundTexture(context);
        super.drawContents(context);
        super.drawBackgroundOverlay(context);
    }

    @Override
    protected void onRemoved() {
        surface.close();
        super.onRemoved();
    }
}
