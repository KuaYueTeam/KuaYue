package cn.kycraft.kuayue.content.booking;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;

/** A site with its own interaction and rendering, registered by a feature module. */
interface KuaYueBrowserSite {
    List<BiFunction<KuaYueOsSession, Consumer<String>, KuaYueBrowserSite>> FACTORIES = new ArrayList<>();

    static void register(BiFunction<KuaYueOsSession, Consumer<String>, KuaYueBrowserSite> factory) {
        FACTORIES.add(factory);
    }

    static List<KuaYueBrowserSite> create(KuaYueOsSession session, Consumer<String> navigate) {
        return FACTORIES.stream().map(factory -> factory.apply(session, navigate)).toList();
    }

    boolean handles(String address);
    String title(String address);
    void openPage(String address);
    void paint(GuiGraphics graphics, Font font);
    void click(Font font, float x, float y);
    boolean key(Minecraft minecraft, int key, int modifiers, boolean enter);
    void type(char character);
}
