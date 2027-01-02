package cn.kycraft.kuayue.overhead_line.wire;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

public final class OverheadLineEltricWire extends Allwires {
    public static final TagKey<Item> STRAIGHT_WIRES = TagKey.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath("kuayue", "straight_electronic_wire"));

    public OverheadLineEltricWire(Properties properties) {
        this(properties, WireDiameter.DEFAULT);
    }

    public OverheadLineEltricWire(Properties properties, double wireDia) {
        super(properties, OverheadLineWireKind.ELECTRONIC_WIRE, wireDia);
    }

    protected OverheadLineEltricWire(Properties properties, OverheadLineWireKind kind, double wireDia) {
        super(properties, kind, wireDia);
    }

    @Override
    protected boolean straight(ItemStack stack) {
        return stack.is(STRAIGHT_WIRES);
    }
}
