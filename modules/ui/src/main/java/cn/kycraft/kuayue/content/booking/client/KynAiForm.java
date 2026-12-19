package cn.kycraft.kuayue.content.booking.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;

final class KynAiForm {
    private static final int X = 101, Y = 151, ROW = 37, WIDTH = 254, HEIGHT = 17;
    private static final int BUTTON_Y = 273, BUTTON_WIDTH = 64;
    private static final int SAVE_X = 101, CANCEL_X = 172;
    private static final List<String> LABELS = List.of("接口地址（HTTPS 聊天补全）", "模型", "API Key（留空停用）");
    private final List<KuaYueTextField> fields = List.of(new KuaYueTextField(2048),
            new KuaYueTextField(256), new KuaYueTextField(2048, true));
    private final Supplier<Path> path;
    private final Runnable onSave, onCancel;
    private String status = "";
    private boolean failed;
    private int focus = -1;

    KynAiForm(Supplier<Path> path, Runnable onSave, Runnable onCancel) {
        this.path = path;
        this.onSave = onSave;
        this.onCancel = onCancel;
    }

    void open() {
        clear();
        try {
            var config = KynAiSettings.read(path.get());
            fields.get(0).set(config.endpoint());
            fields.get(1).set(config.model());
            fields.get(2).set(config.apiKey());
        } catch (IOException | IllegalArgumentException e) {
            error("无法读取本机 AI 设置。");
        }
    }

    void clear() {
        fields.forEach(field -> field.set(""));
        focus = -1;
        failed = false;
        status = "";
    }

    void paint(GuiGraphics g, Font font, boolean active, boolean grayscale) {
        for (int index = 0; index < fields.size(); index++) {
            int y = Y + index * ROW;
            TrsSkin.text(g, font, LABELS.get(index), X, y, TrsSkin.BLACK);
            fields.get(index).paint(g, font, X, y + 12, WIDTH, HEIGHT, active && focus == index, grayscale);
        }
        TrsSkin.button(g, font, "保存", SAVE_X, BUTTON_Y, BUTTON_WIDTH, HEIGHT, true, false);
        TrsSkin.button(g, font, "取消", CANCEL_X, BUTTON_Y, BUTTON_WIDTH, HEIGHT, true, false);
        TrsSkin.text(g, font, font.plainSubstrByWidth(status, WIDTH), X, 297,
                grayscale ? TrsSkin.BLACK : failed ? 0xFF9F2424 : TrsSkin.NAVY);
    }

    void click(Font font, float x, float y) {
        focus = -1;
        for (int index = 0; index < fields.size(); index++) {
            if (inside(x, y, X, Y + index * ROW + 12, WIDTH, HEIGHT)) {
                focus = index;
                fields.get(index).click(font, x - X - 4, WIDTH - 8);
                return;
            }
        }
        if (inside(x, y, SAVE_X, BUTTON_Y, BUTTON_WIDTH, HEIGHT)) save();
        else if (inside(x, y, CANCEL_X, BUTTON_Y, BUTTON_WIDTH, HEIGHT)) onCancel.run();
    }

    boolean key(Minecraft minecraft, int key, int mods, boolean enter) {
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            onCancel.run();
        } else if (key == GLFW.GLFW_KEY_TAB) {
            int step = (mods & GLFW.GLFW_MOD_SHIFT) == 0 ? 1 : -1;
            focus = focus < 0 ? (step == 1 ? 0 : fields.size() - 1) : Math.floorMod(focus + step, fields.size());
            fields.get(focus).selectAll();
        } else if (enter) save();
        else if (focus >= 0) return fields.get(focus).keyPressed(minecraft, key, mods);
        else return false;
        return true;
    }

    void type(char c) { if (focus >= 0) fields.get(focus).insert(String.valueOf(c)); }

    private void save() {
        var config = new KynAiSettings(fields.get(0).value(), fields.get(1).value(), fields.get(2).value());
        try {
            config.save(path.get());
        } catch (IllegalArgumentException e) {
            error(e.getMessage());
            return;
        } catch (IOException e) {
            error("无法保存本机 AI 设置。");
            return;
        }
        failed = false;
        status = config.apiKey().isEmpty() ? "已保存，AI 播报已停用。" : "已保存，后续新闻会使用此接口。";
        onSave.run();
    }

    private void error(String message) {
        failed = true;
        status = message;
    }

    private static boolean inside(float x, float y, int left, int top, int w, int h) {
        return x >= left && x < left + w && y >= top && y < top + h;
    }
}
