package cn.kycraft.kuayue.interlocking.survey;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.UUID;

/** Item-component serialization for issued and pending line cards. */
final class LineCardCodec {
    private LineCardCodec() {}

    static LineApproval.Card read(ItemStack item) {
        var t = item.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return new LineApproval.Card(
                t.hasUUID("LineId") ? t.getUUID("LineId") : null, t.getString("LineName"));
    }

    static void name(ItemStack item, String name) {
        CustomData.update(DataComponents.CUSTOM_DATA, item, t -> t.putString("LineName", name));
    }

    static void issue(ItemStack item, UUID id) {
        CustomData.update(DataComponents.CUSTOM_DATA, item, t -> t.putUUID("LineId", id));
    }
}
