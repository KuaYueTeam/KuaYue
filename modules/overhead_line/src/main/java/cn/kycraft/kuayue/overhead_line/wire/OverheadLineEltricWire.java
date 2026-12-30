package cn.kycraft.kuayue.overhead_line.wire;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

public final class OverheadLineEltricWire extends Allwires {
    public static final TagKey<Item> STRAIGHT_WIRES = TagKey.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath("kuayue", "straight_electronic_wire"));

    private final ResourceLocation lineType;
    private final boolean contactOnly;

    public OverheadLineEltricWire(Properties properties) {
        this(properties, WireDiameter.DEFAULT);
    }

    public OverheadLineEltricWire(Properties properties, double wireDia) {
        this(properties, OverheadLineWireKind.ELECTRONIC_WIRE, wireDia);
    }

    protected OverheadLineEltricWire(Properties properties, OverheadLineWireKind kind, double wireDia) {
        super(properties, kind, wireDia);
        this.lineType = ContactLines.TRACTION;
        this.contactOnly = false;
    }

    /** Creates a contact-only item with a fixed conductor type. Diameter is in world blocks. */
    public OverheadLineEltricWire(Properties properties, double wireDia, ResourceLocation lineType) {
        super(properties, OverheadLineWireKind.ELECTRONIC_WIRE, wireDia);
        this.lineType = java.util.Objects.requireNonNull(lineType);
        this.contactOnly = true;
    }

    /** The registered type of the conductor installed inside a contact carrier. */
    public ResourceLocation lineType() {
        return lineType;
    }

    @Override
    public boolean acceptsAnchor(OverheadLineEndpoint endpoint) {
        return !contactOnly || WirePairs.contactAnchor(endpoint);
    }

    @Override
    protected boolean straight(ItemStack stack) {
        return stack.is(STRAIGHT_WIRES);
    }
}
