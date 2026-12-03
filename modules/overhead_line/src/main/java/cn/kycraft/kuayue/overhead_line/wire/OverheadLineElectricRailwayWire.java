package cn.kycraft.kuayue.overhead_line.wire;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

public final class OverheadLineElectricRailwayWire extends Allwires {
    public static final TagKey<Item> OVERHEAD_LINE_WIRES = TagKey.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath("kuayue", "overheadlinewire"));

    public OverheadLineElectricRailwayWire(Properties properties) {
        this(properties, WireDiameter.DEFAULT);
    }

    public OverheadLineElectricRailwayWire(Properties properties, double wireDia) {
        super(properties, OverheadLineWireKind.OVERHEAD_LINE_WIRE, wireDia);
    }

    @Override
    protected boolean canInstall(ItemStack stack) {
        return stack.is(OVERHEAD_LINE_WIRES);
    }
}