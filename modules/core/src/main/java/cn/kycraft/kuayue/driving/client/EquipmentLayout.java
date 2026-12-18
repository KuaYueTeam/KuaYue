package cn.kycraft.kuayue.driving.client;

import static cn.kycraft.kuayue.driving.client.DevicePaint.*;

import cn.kycraft.kuayue.driving.*;

import com.lowdragmc.lowdraglib2.gui.ui.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.math.Size;

import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;

public final class EquipmentLayout {
    public static ModularUI build(EquipmentMenu menu, Player player) {
        var root =
                new cn.kycraft.kuayue.driving.client.render.SupersampledPanel("equipment")
                        .layout(l -> l.width(540).height(330));
        root.setFocusable(true);
        long[] request = {0};
        String[] number = {""};
        java.util.function.Consumer<String> send =
                a ->
                        PacketDistributor.sendToServer(
                                new EquipmentPackets.Action(
                                        player.containerMenu.containerId, a, ++request[0]));
        root.style(
                s ->
                        s.backgroundTexture(
                                (g, mx, my, x, y, w, h, pt) -> {
                                    g.pose().pushPose();
                                    g.pose().translate(x, y, 0);
                                    g.pose().scale(w / 540, h / 330, 1);
                                    window(g, menu.view.getFirst(), 0, 0, 540, 330);
                                    for (int i = 1; i < menu.view.size(); i++)
                                        fit(g, menu.view.get(i), 12, 35 + i * 19, 516, 12, BLACK);
                                    String title = menu.view.getFirst();
                                    if (title.startsWith("机柜"))
                                        for (int i = 0; i < 4; i++)
                                            button(
                                                    g,
                                                    "操作槽 " + (i + 1),
                                                    10 + i * 132,
                                                    250,
                                                    126,
                                                    32,
                                                    false);
                                    else if (title.startsWith("通过"))
                                        input(g, number[0], 20, 220, 490, 30, true);
                                    g.pose().popPose();
                                }));
        root.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    root.focus();
                    if (e.button != 0) return;
                    float x = e.x - root.getPositionX(), y = e.y - root.getPositionY();
                    String title = menu.view.getFirst();
                    if (title.startsWith("机柜")) {
                        for (int i = 0; i < 4; i++)
                            if (inside(x, y, 10 + i * 132, 250, 126, 32)) send.accept("slot:" + i);
                    }
                });
        root.addEventListener(
                UIEvents.KEY_DOWN,
                e -> {
                    if (!menu.view.getFirst().startsWith("通过")) return;
                    if (e.keyCode == 257) send.accept("number:" + number[0]);
                    else if (e.keyCode == 259 && !number[0].isEmpty())
                        number[0] = number[0].substring(0, number[0].length() - 1);
                    else if (number[0].length() < 32
                            && ((e.keyCode >= 48 && e.keyCode <= 57)
                                    || (e.keyCode >= 65 && e.keyCode <= 90)))
                        number[0] += (char) e.keyCode;
                });
        return ModularUI.of(UI.of(root, List.of(), s -> Size.of(540, 330)), player);
    }
}
