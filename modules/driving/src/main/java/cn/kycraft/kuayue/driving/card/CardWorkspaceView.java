package cn.kycraft.kuayue.driving.card;

import cn.kycraft.kuayue.driving.editor.LkjWorkspaceClient;

import com.lowdragmc.lowdraglib2.gui.ui.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;

import org.lwjgl.glfw.GLFW;

import java.util.List;

/** Page navigation keeps the same server menu and media bindings. */
public final class CardWorkspaceView {
    private final UIElement root = new UIElement();
    private final IckglSession session;
    private IckglLayout layout;
    private UI page;

    private CardWorkspaceView(LkjWorkspaceClient workspace) {
        session = new IckglSession(workspace);
        if (workspace.view != null) session.update(workspace.view);
        workspace.onChange(() -> session.update(workspace.view));
        root.layout(l -> l.widthPercent(100).heightPercent(100));
        root.setFocusable(true);
        root.addEventListener(UIEvents.TICK, event -> layout.tick());
        root.addEventListener(
                UIEvents.KEY_DOWN,
                event -> {
                    if (event.keyCode == GLFW.GLFW_KEY_ESCAPE) {
                        layout.escape();
                        event.stopPropagation();
                    }
                },
                true);
        show(IckglLayout.Page.MAIN);
    }

    private void show(IckglLayout.Page target) {
        if (root.getModularUI() != null) root.getModularUI().clearFocus();
        layout = new IckglLayout(session, target, this::show);
        page = layout.build();
        root.clearAllChildren();
        root.addChild(page.rootElement);
        var ui = root.getModularUI();
        if (ui != null) {
            page.dynamicSize.apply(
                    com.lowdragmc.lowdraglib2.math.Size.of(
                            ui.getScreenWidth(), ui.getScreenHeight()));
            root.focus();
        }
    }

    public static UI build(LkjWorkspaceClient workspace) {
        var view = new CardWorkspaceView(workspace);
        return UI.of(view.root, List.of(), size -> view.page.dynamicSize.apply(size));
    }
}
