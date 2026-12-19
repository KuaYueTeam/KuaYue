package cn.kycraft.kuayue.driving.card;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.UUID;

public final class LkjCardItem extends Item implements cn.kycraft.kuayue.storage.Workstation.Card {
    public UUID initialize(ItemStack stack) { return identity(stack, true); }
    public LkjCardItem(Properties properties) {
        super(properties.stacksTo(1));
    }

    public static UUID identity(ItemStack stack, boolean create) {
        if (!(stack.getItem() instanceof LkjCardItem))
            throw new cn.kycraft.kuayue.driving.data.LkjWorkspace.Failure(
                    net.minecraft.network.chat.Component.translatable(
                            "workspace.kuayue.error.card_required"));
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (tag.hasUUID("LkjCardId")) return tag.getUUID("LkjCardId");
        if (!create) throw new cn.kycraft.kuayue.driving.data.LkjWorkspace.Failure(
                    net.minecraft.network.chat.Component.translatable(
                            "workspace.kuayue.error.card_identity_invalid"));
        var id = UUID.randomUUID();
        tag.putUUID("LkjCardId", id);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return id;
    }
}
