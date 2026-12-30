package cn.kycraft.kuayue.client.ui;

import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.player.Player;

import java.util.function.BiConsumer;

/** Client-only LDLib application surface. The physical monitor can mirror this widget in isolation. */
public final class ComputerWorkspace extends ModularUI {
    private final boolean dockable;
    private float scale = 1;
    private ModularUIWidget widget;
    private BiConsumer<GuiGraphics, Runnable> presenter;

    /** Use the application's existing sizing for software with its own coordinate system. */
    public ComputerWorkspace(UI ui, Player player) {
        this(ui, player, false);
    }

    /** Dockable editors share a logical resolution with the survey workspace. */
    public ComputerWorkspace(UI ui, Player player, boolean dockable) {
        super(ui, player);
        this.dockable = dockable;
    }

    /** The attached workstation controls presentation only for this menu's lifetime. */
    public void presentWith(BiConsumer<GuiGraphics, Runnable> presenter) {
        this.presenter = presenter;
    }

    @Override public void init(int width, int height) {
        if (!dockable) {
            super.init(width, height);
            return;
        }
        var view = WorkspaceViewport.fit(width, height, Minecraft.getInstance().getWindow().getGuiScale());
        scale = view.scale();
        super.init(view.extent(width), view.extent(height));
    }

    @Override public ModularUIWidget getWidget() {
        if (widget == null) widget = new ModularUIWidget() {
            @Override public void render(GuiGraphics g, int x, int y, float tick) {
                if (presenter == null) paint(g, x, y, tick);
                else presenter.accept(g, () -> paint(g, x, y, tick));
            }

            private void paint(GuiGraphics g, int x, int y, float tick) {
                g.pose().pushPose();
                try {
                    // LDLib derives local pointer positions and clipping from the same pose.
                    g.pose().scale(scale, scale, 1);
                    super.render(g, x, y, tick);
                } finally {
                    g.pose().popPose();
                }
            }
        };
        return widget;
    }
}
