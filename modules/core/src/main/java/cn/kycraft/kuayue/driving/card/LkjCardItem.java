package cn.kycraft.kuayue.driving.card;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.UUID;

public final class LkjCardItem extends Item {
    public LkjCardItem(Properties properties) {
        super(properties.stacksTo(1));
    }

    public static UUID identity(ItemStack stack, boolean create) {
        if (!(stack.getItem() instanceof LkjCardItem))
            throw new IllegalArgumentException("请在主手持有 LKJ IC 卡");
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (tag.hasUUID("LkjCardId")) return tag.getUUID("LkjCardId");
        if (!create) throw new IllegalArgumentException("卡片身份无效");
        var id = UUID.randomUUID();
        tag.putUUID("LkjCardId", id);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return id;
    }
}
