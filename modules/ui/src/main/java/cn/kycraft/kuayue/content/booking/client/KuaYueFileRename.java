package cn.kycraft.kuayue.content.booking.client;

import cn.kycraft.kuayue.content.booking.KuaYueFiles;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

final class KuaYueFileRename {
    private final KuaYueFiles.Entry entry;
    final KuaYueTextField field;
    String error = "";

    KuaYueFileRename(KuaYueFiles.Entry entry) {
        this.entry = entry;
        field = new KuaYueTextField(Math.max(entry.name().length(), 70 + entry.kind().extension.length()));
        field.set(entry.name());
        int suffix = entry.kind() == KuaYueFiles.Kind.DIRECTORY ? -1 : entry.name().lastIndexOf('.');
        field.selectPrefix(suffix > 0 ? suffix : entry.name().length());
    }

    String id() { return entry.id(); }

    boolean commit(KuaYueFiles files) {
        try {
            if (!entry.name().equals(field.value())) files.rename(entry.id(), field.value());
            return true;
        } catch (java.io.IOException | IllegalArgumentException e) {
            error = e.getMessage() == null ? "无法重命名。" : e.getMessage();
            KuaYueOsSound.CHORD.play();
            return false;
        }
    }

    void paint(GuiGraphics g, Font font, int x, int y, int width, int height, boolean active) {
        field.paint(g, font, x, y, width, height, active);
    }
}
