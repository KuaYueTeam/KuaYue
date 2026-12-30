package cn.kycraft.kuayue.driving.editor;

import static cn.kycraft.kuayue.driving.editor.CompilerPaint.*;
import static cn.kycraft.kuayue.driving.editor.CompilerWidgets.*;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;

import net.minecraft.client.resources.language.I18n;

/** Result dialogs belong to the shared application. Local prompts retain their own callbacks. */
final class CompilerDialogs {
    private static final int WIDTH = CompilerLayout.WIDTH, HEIGHT = CompilerLayout.HEIGHT;
    private final UIElement dialog = new UIElement();
    private boolean visible;
    private Runnable closeResult;

    void shareResult(Runnable onClose) {
        if (visible) closeResult = onClose;
    }

    void hideResult() {
        if (closeResult == null) return;
        closeResult = null;
        dismiss();
    }
    private long generation;

    void mount(UIElement parent) {
        at(parent, dialog, 0, 0, WIDTH, HEIGHT);
        dialog.style(s -> s.zIndex(100));
        dialog.setDisplay(false);
        dialog.addEventListener(UIEvents.MOUSE_DOWN, event -> event.stopPropagation());
    }

    boolean dismiss() {
        if (!visible) return false;
        visible = false;
        var callback = closeResult;
        closeResult = null;
        if (callback != null) callback.run();
        generation++;
        dialog.setDisplay(false);
        return true;
    }

    UIElement open(String title, int width, int height) {
        dialog.clearAllChildren();
        dialog.setDisplay(true);
        generation++;
        visible = true;
        var panel = new UIElement();
        at(dialog, panel, (WIDTH - width) / 2, (HEIGHT - height) / 2, width, height);
        paint(
                panel,
                p -> {
                    p.frame(0, 0, width, height, false);
                    p.titleBar(3, 3, width - 6, 24);
                    p.text(title, 12, 7, WHITE);
                });
        return panel;
    }

    void confirm(String title, String text, Runnable accept) {
        var panel = open(title, 800, 200);
        long opened = generation;
        label(panel, text, 20, 58, BLACK);
        button(
                panel,
                "confirm_cancel",
                I18n.get("screen.kuayue.compiler.cancel"),
                530,
                145,
                110,
                30,
                this::dismiss);
        button(
                panel,
                "confirm_ok",
                I18n.get("screen.kuayue.compiler.ok"),
                660,
                145,
                110,
                30,
                () -> {
                    if (!visible || generation != opened) return;
                    dismiss();
                    accept.run();
                });
    }

    void message(String title, String text) {
        var panel = open(title, 1100, 580);
        String[] lines = text.split("\n");
        for (int i = 0; i < Math.min(lines.length, 24); i++) {
            String line = lines[i];
            while (textWidth(line) > 1055 && line.length() > 1)
                line = line.substring(0, line.length() - 1);
            label(panel, line, 20, 42 + i * 20, BLACK);
        }
        button(
                panel,
                "message_ok",
                I18n.get("screen.kuayue.compiler.ok"),
                950,
                530,
                120,
                30,
                this::dismiss);
    }
}
