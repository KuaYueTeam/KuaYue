package cn.kycraft.kuayue.overhead_line.block.support;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Independent of the legacy model/hanger edits. Packet values remain raw until server validation. */
public record OverheadSupportAdjustment(float messengerX, float messengerY, float contactX, float contactY,
                                        float offsetX, float offsetY, float offsetZ, float rotationY) {
    public static final OverheadSupportAdjustment ZERO = new OverheadSupportAdjustment(0,0,0,0,0,0,0,0);
    public float[] values() {
        return new float[]{messengerX, messengerY, contactX, contactY, offsetX, offsetY, offsetZ, rotationY};
    }
    public static OverheadSupportAdjustment of(float[] v) {
        if (v.length != 8) throw new IllegalArgumentException("Expected eight controls");
        return new OverheadSupportAdjustment(v[0],v[1],v[2],v[3],v[4],v[5],v[6],v[7]);
    }
    public CompoundTag save() {
        var tag = new CompoundTag();
        var v = values();
        // Storage keys stay identical to A1/A2 for every type, including five-chain B1/B2 UI-only captions.
        for (int i = 0; i < 8; i++) tag.putFloat(OverheadSupportType.A1.key(i), v[i]);
        return tag;
    }
    public static OverheadSupportAdjustment load(CompoundTag tag, OverheadSupportType type) {
        if (type == null) return ZERO;
        var v = new float[8];
        for (int i = 0; i < 8; i++) {
            String key = type.key(i);
            if (tag.contains(key) && !tag.contains(key, Tag.TAG_ANY_NUMERIC)) return ZERO;
            v[i] = tag.getFloat(key);
        }
        var value = of(v);
        return type.accepts(type.blockId(), value) ? value : ZERO;
    }
}
