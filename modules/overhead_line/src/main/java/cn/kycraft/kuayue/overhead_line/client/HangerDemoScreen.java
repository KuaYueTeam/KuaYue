package cn.kycraft.kuayue.overhead_line.client;

import com.lowdragmc.lowdraglib2.gui.holder.ModularUIScreen;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Scroller;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.Locale;

import static com.lowdragmc.lowdraglib2.gui.ui.style.StyleOrigin.INLINE;

public final class HangerDemoScreen extends ModularUIScreen {
    private static final String TITLE = "挂架调节示例";
    private static final int MESSENGER_COLOR = 0xFFFFCC67;
    private static final int CONTACT_COLOR = 0xFF66DBC6;

    public static void open() {
        Minecraft client = Minecraft.getInstance();
        if (client.player != null) client.setScreen(new HangerDemoScreen(client));
    }

    private HangerDemoScreen(Minecraft client) {
        super(createUi(client), Component.literal(TITLE));
    }

    private static ModularUI createUi(Minecraft client) {
        TextElement extensionText = label(amount("拉长", 0));
        TextElement liftText = label(amount("上下平移", 0));
        Scroller extension = blockSlider(-1, 2);
        Scroller lift = blockSlider(-1.5f, 1.5f);
        extension.setOnValueChanged(value -> extensionText.setText(amount("拉长", value), false));
        lift.setOnValueChanged(value -> liftText.setText(amount("上下平移", value), false));

        UIElement preview = new HangerDiagram(extension, lift).lss("height", 96, INLINE);
        Button reset = new Button().setText("重置", false).setOnClick(event -> {
            extension.setValue(0f, true);
            lift.setValue(0f, true);
        });
        Button close = new Button().setText("关闭", false).setOnClick(event -> client.setScreen(null));
        UIElement root = new UIElement()
                .lss("width", 276, INLINE)
                .addChildren(label(TITLE), preview, label("承力索挂点（黄色）  接触线挂点（青色）"),
                        extensionText, extension, liftText, lift, reset, close);
        return ModularUI.of(UI.of(root));
    }

    private static TextElement label(String text) {
        return new Label().setText(text, false);
    }

    private static Scroller blockSlider(float minimum, float maximum) {
        return new Scroller.Horizontal().setRange(minimum, maximum).setValue(0f, false);
    }

    private static String amount(String name, float blocks) {
        return String.format(Locale.ROOT, "%s  %+.2f 格", name, blocks == 0 ? 0f : blocks);
    }

    @Override
    public void tick() {
        super.tick();
        modularUI.tick();
    }

    @Override
    public void removed() {
        modularUI.onRemoved();
        modularUI.setScreen(null);
        super.removed();
    }

    private static final class HangerDiagram extends UIElement {
        private static final int PIXELS_PER_BLOCK = 16;
        private static final int ARM = 0xFFBCC7CE;
        private final Scroller extension;
        private final Scroller lift;

        private HangerDiagram(Scroller extension, Scroller lift) {
            this.extension = extension;
            this.lift = lift;
        }

        @Override
        public void drawBackgroundAdditional(GUIContext context) {
            GuiGraphics graphics = context.graphics;
            int left = Math.round(getContentX());
            int top = Math.round(getContentY());
            int width = Math.round(getContentWidth());
            int height = Math.round(getContentHeight());
            int right = left + width;
            int bottom = top + height;
            graphics.fill(left, top, right, bottom, 0xFF172027);
            for (int x = left + PIXELS_PER_BLOCK; x < right; x += PIXELS_PER_BLOCK) {
                graphics.fill(x, top, x + 1, bottom, 0xFF29343C);
            }
            for (int y = top + PIXELS_PER_BLOCK; y < bottom; y += PIXELS_PER_BLOCK) {
                graphics.fill(left, y, right, y + 1, 0xFF29343C);
            }

            int mount = left + width / 4;
            int tip = mount + Math.round((4 + extension.getValue()) * PIXELS_PER_BLOCK);
            int upper = top + height / 2 - 10 - Math.round(lift.getValue() * PIXELS_PER_BLOCK);
            int lower = upper + 20;
            graphics.fill(mount - 2, top + 8, mount + 2, bottom - 8, 0xFF61727E);
            graphics.fill(mount, upper - 1, tip, upper + 2, ARM);
            graphics.fill(tip - 1, upper, tip + 2, lower, ARM);
            graphics.fill(tip - 3, upper - 3, tip + 4, upper + 4, MESSENGER_COLOR);
            graphics.fill(tip - 3, lower - 3, tip + 4, lower + 4, CONTACT_COLOR);
        }
    }
}
