package cn.kycraft.kuayue.driving.editor;

import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;

import net.minecraft.client.Minecraft;

import org.lwjgl.glfw.GLFW;

public final class CompilerWorkspaceView {
    public static UI build(LkjWorkspaceClient workspace) {
        var layout = new CompilerLayout(workspace);
        var ui = layout.build();
        workspace.onChange(layout::refresh);
        ui.rootElement.setFocusable(true);
        ui.rootElement.addEventListener(
                UIEvents.KEY_DOWN,
                event -> {
                    if (event.keyCode == GLFW.GLFW_KEY_ESCAPE) {
                        if (!layout.dismissDialog() && Minecraft.getInstance().screen != null)
                            Minecraft.getInstance().screen.onClose();
                        event.stopPropagation();
                    }
                },
                true);
        return ui;
    }

    private CompilerWorkspaceView() {}
}
