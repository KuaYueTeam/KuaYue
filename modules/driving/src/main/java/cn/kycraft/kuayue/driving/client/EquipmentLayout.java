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
                new cn.kycraft.kuayue.client.ui.SupersampledPanel("equipment")
                        .layout(l -> l.width(540).height(330));
        root.setFocusable(true);
        String[] number = {""};
        int[] page = {0};
        java.util.function.BiConsumer<EquipmentPackets.Slot, Boolean> exchange =
                (slot, operate) ->
                        PacketDistributor.sendToServer(
                                new EquipmentPackets.Action(
                                        player.containerMenu.containerId,
                                        operate ? "operate" : "slot",
                                        slot.slot(),
                                        slot.device(),
                                        cn.kycraft.lattice.core.ui.SharedAttachment.requestKey()));
        java.util.function.Consumer<String> send =
                a ->
                        PacketDistributor.sendToServer(
                                new EquipmentPackets.Action(
                                        player.containerMenu.containerId,
                                        a,
                                        -1,
                                        null,
                                        cn.kycraft.lattice.core.ui.SharedAttachment.requestKey()));
        root.style(
                s ->
                        s.backgroundTexture(
                                (g, mx, my, x, y, w, h, pt) -> {
                                    g.pose().pushPose();
                                    g.pose().translate(x, y, 0);
                                    g.pose().scale(w / 540, h / 330, 1);
                                    window(
                                            g,
                                            menu.view.rows().isEmpty()
                                                    ? ""
                                                    : menu.view.rows().getFirst(),
                                            0,
                                            0,
                                            540,
                                            330);
                                    if (!menu.view.slots().isEmpty()) {
                                        page[0] =
                                                Math.min(
                                                        page[0],
                                                        (menu.view.slots().size() - 1) / 4);
                                        for (int n = 0; n < 4; n++) {
                                            int index = page[0] * 4 + n;
                                            if (index >= menu.view.slots().size()) break;
                                            var slot = menu.view.slots().get(index);
                                            int sx = 12 + (n % 2) * 262, sy = 48 + (n / 2) * 86;
                                            button(g, "", sx, sy, 254, 76, false);
                                            var lamp = slot.status().lamp();
                                            int color =
                                                    switch (lamp) {
                                                        case OFF -> 0xff555555;
                                                        case FAULT -> 0xffdd3333;
                                                        case READY -> 0xff25ad62;
                                                        case ACTIVE ->
                                                                System.currentTimeMillis() / 250 % 2
                                                                                == 0
                                                                        ? 0xff54ff72
                                                                        : 0xff176732;
                                                    };
                                            g.fill(sx + 10, sy + 12, sx + 19, sy + 21, color);
                                            fit(
                                                    g,
                                                    "槽 " + (slot.slot() + 1) + "  " + slot.title(),
                                                    sx + 25,
                                                    sy + 10,
                                                    220,
                                                    12,
                                                    BLACK);
                                            fit(
                                                    g,
                                                    slot.device() == null
                                                            ? "手持设备点击安装"
                                                            : slot.device()
                                                                            .toString()
                                                                            .substring(0, 8)
                                                                    + (slot.fixed()
                                                                            ? ""
                                                                            : "  点击卸载"),
                                                    sx + 10,
                                                    sy + 32,
                                                    234,
                                                    10,
                                                    BLACK);
                                            fit(
                                                    g,
                                                    slot.device() == null
                                                            ? ""
                                                            : slot.status().message(),
                                                    sx + 10,
                                                    sy + 52,
                                                    slot.selector().isEmpty() ? 234 : 154,
                                                    10,
                                                    BLACK);
                                            if (!slot.selector().isEmpty())
                                                button(
                                                        g,
                                                        slot.selector(),
                                                        sx + 178,
                                                        sy + 33,
                                                        68,
                                                        32,
                                                        false);
                                        }
                                        button(g, "上一页", 12, 230, 100, 26, false);
                                        button(g, "下一页", 428, 230, 100, 26, false);
                                        fit(
                                                g,
                                                "第 " + (page[0] + 1) + " 页",
                                                222,
                                                236,
                                                100,
                                                10,
                                                BLACK);
                                        for (int i = 1; i < menu.view.rows().size(); i++)
                                            fit(
                                                    g,
                                                    menu.view.rows().get(i),
                                                    12,
                                                    268 + (i - 1) * 18,
                                                    516,
                                                    10,
                                                    BLACK);
                                    } else {
                                        for (int i = 1; i < menu.view.rows().size(); i++)
                                            fit(
                                                    g,
                                                    menu.view.rows().get(i),
                                                    12,
                                                    35 + i * 19,
                                                    516,
                                                    12,
                                                    BLACK);
                                        if (!menu.view.rows().isEmpty()
                                                && menu.view.rows().getFirst().startsWith("通过"))
                                            input(g, number[0], 20, 220, 490, 30, true);
                                    }
                                    g.pose().popPose();
                                }));
        root.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    root.focus();
                    if (e.button != 0) return;
                    float x = e.x - root.getPositionX(), y = e.y - root.getPositionY();
                    if (!menu.view.slots().isEmpty()) {
                        if (inside(x, y, 12, 230, 100, 26)) page[0] = Math.max(0, page[0] - 1);
                        if (inside(x, y, 428, 230, 100, 26))
                            page[0] = Math.min((menu.view.slots().size() - 1) / 4, page[0] + 1);
                        for (int n = 0; n < 4; n++) {
                            int index = page[0] * 4 + n;
                            if (index < menu.view.slots().size()
                                    && inside(
                                            x, y, 12 + (n % 2) * 262, 48 + (n / 2) * 86, 254, 76)) {
                                var slot = menu.view.slots().get(index);
                                boolean operate =
                                        !slot.selector().isEmpty()
                                                && inside(
                                                        x,
                                                        y,
                                                        190 + (n % 2) * 262,
                                                        81 + (n / 2) * 86,
                                                        68,
                                                        32);
                                if (operate || !slot.fixed()) exchange.accept(slot, operate);
                            }
                        }
                    }
                });
        root.addEventListener(
                UIEvents.KEY_DOWN,
                e -> {
                    if (menu.view.rows().isEmpty() || !menu.view.rows().getFirst().startsWith("通过"))
                        return;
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
