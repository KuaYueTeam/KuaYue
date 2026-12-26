package cn.kycraft.kuayue.interlocking.design;

import com.lowdragmc.lowdraglib2.gui.ui.*;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import java.util.*;

final class PlanPicker extends UIElement {
    private CompoundTag previous;
    private int ticks;

    static ModularUI build(Player player) {
        return ModularUI.of(UI.of(new PlanPicker(player), List.of(), s -> s), player);
    }

    private PlanPicker(Player player) {
        layout(l -> l.widthPercent(100).heightPercent(100));
        var status = new Label().setText(Component.literal("装载 CBI 联锁计划"));
        addChild(status);
        addChild(new Button().setText("重新选择", false).setOnClick(e -> CbiPlanMenu.request(player, "")));
        addChild(new Button().setText("关闭", false).setOnClick(e -> player.closeContainer()));
        addEventListener(UIEvents.TICK, e -> {
            if (++ticks == 2) CbiPlanMenu.request(player, "");
            var tag = CbiPlanMenu.VIEW.get(CbiPlanMenu.KEY);
            if (CbiPlanMenu.VIEW.failed(CbiPlanMenu.KEY)) {
                status.setText(Component.literal("读取失败，请重新选择"));
                return;
            }
            if (tag == null || tag == previous) return;
            previous = tag;
            if (tag.contains("Error")) {
                status.setText(Component.literal(tag.getString("Error")));
            } else if (tag.contains("Preview")) {
                var dialog = new SelectorDialog("确认装载联锁计划");
                dialog.addContent(new Label().setText(Component.literal(tag.getString("Preview"))));
                dialog.addButton(new Button().setText("装载", false).setOnClick(click -> {
                    dialog.close();
                    CbiPlanMenu.request(player, "install");
                }));
                dialog.addButton(new Button().setText("取消", false).setOnClick(click -> dialog.close()));
                dialog.show(this);
            } else {
                status.setText(Component.literal("装载 CBI 联锁计划"));
                var index = tag.getList("Files", Tag.TAG_STRING).stream().map(Tag::getAsString).toList();
                DiskPicker.open(this, "装载联锁计划", index, file -> CbiPlanMenu.request(player, file.token()));
            }
        });
    }
}
