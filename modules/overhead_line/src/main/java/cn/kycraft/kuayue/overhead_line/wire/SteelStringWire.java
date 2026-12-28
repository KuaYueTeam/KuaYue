package cn.kycraft.kuayue.overhead_line.wire;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Steel string can attach to either a contact-line or a messenger-line anchor. */
public final class SteelStringWire extends Allwires {
    public SteelStringWire(Properties properties, double wireDia) {
        super(properties, OverheadLineWireKind.STEEL_STRING, wireDia);
    }

    @Override
    protected boolean straight(ItemStack stack) {
        return false;
    }
}
