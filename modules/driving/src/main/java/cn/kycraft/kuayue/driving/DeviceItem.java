package cn.kycraft.kuayue.driving;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;

import java.util.*;

/** One removable device. Its UUID and durable state travel with the actual item stack. */
public final class DeviceItem extends Item {
    private final DeviceType type;

    public DeviceItem(Properties properties, DeviceType type) {
        super(properties.stacksTo(1));
        this.type = Objects.requireNonNull(type);
    }

    public DeviceType type() {
        return type;
    }

    public static UUID identity(ItemStack stack) {
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (!tag.hasUUID("DeviceId")) {
            tag.putUUID("DeviceId", UUID.randomUUID());
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        }
        return tag.getUUID("DeviceId");
    }

    public static void identity(ItemStack stack, UUID id) {
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        tag.putUUID("DeviceId", Objects.requireNonNull(id));
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    public static CompoundTag state(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                .copyTag()
                .getCompound("State")
                .copy();
    }

    public static void state(ItemStack stack, CompoundTag state) {
        identity(stack);
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        tag.put("State", state.copy());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }
}
