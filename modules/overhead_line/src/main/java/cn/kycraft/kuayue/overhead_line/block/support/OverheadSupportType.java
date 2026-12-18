package cn.kycraft.kuayue.overhead_line.block.support;

import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;

/** Shared UI and authoritative validation specification. Distances are blocks, yaw is degrees. */
public enum OverheadSupportType {
    A1("a1", new float[]{-.4f, -.1f, -.2f, -.1f, -1, -1, -1, -180},
            new float[]{.3f, .5f, .1f, .1f, 1, 1, 1, 180}),
    // Longer A2 contact arm: conservative trial envelope, checked against the actual seven-chain rig.
    A2("a2", new float[]{-.3f, -.1f, -.15f, -.08f, -1, -1, -1, -180},
            new float[]{.2f, .3f, .08f, .08f, 1, 1, 1, 180});

    private static final String[] KEYS = {"messenger_x", "messenger_y", "contact_x", "contact_y",
            "offset_x", "offset_y", "offset_z", "rotation_y"};
    private final ResourceLocation blockId;
    private final ResourceLocation model;
    private final float[] min, max;

    OverheadSupportType(String suffix, float[] min, float[] max) {
        blockId = ResourceLocation.fromNamespaceAndPath("kuayue", "overhead_line_support_" + suffix);
        model = ResourceLocation.fromNamespaceAndPath("kuayue",
                "models/block/overhead_line/overhead_line_support_" + suffix + ".bbmodel");
        this.min = min; this.max = max;
    }
    public ResourceLocation blockId() { return blockId; }
    public ResourceLocation model() { return model; }
    public float min(int index) { return min[index]; }
    public float max(int index) { return max[index]; }
    public float step(int index) { return index == 7 ? .5f : .01f; }
    public String key(int index) { return KEYS[index]; }
    public boolean accepts(ResourceLocation declaredType, OverheadSupportAdjustment value) {
        if (!blockId.equals(declaredType) || value == null) return false;
        var values = value.values();
        for (int i = 0; i < 8; i++)
            if (!Float.isFinite(values[i]) || values[i] < min[i] || values[i] > max[i]) return false;
        return true;
    }
    public static OverheadSupportType fromId(ResourceLocation id) {
        for (var type : values()) if (type.blockId.equals(id)) return type;
        return null;
    }
    public static OverheadSupportType fromModel(ResourceLocation model) {
        for (var type : values()) if (type.model.equals(model)) return type;
        return null;
    }
    public static OverheadSupportType find(BlockState state) {
        return state.getBlock() instanceof ModelledOverheadSupportBlock block ? fromModel(block.model()) : null;
    }
}
