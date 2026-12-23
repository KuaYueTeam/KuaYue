package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType;
import net.minecraft.world.level.block.state.BlockState;

/** Installation policy only. Saved spans still need their original anchors. */
final class WireCompatibility {
    private WireCompatibility() {}

    static boolean accepts(BlockState state, OverheadLineWireKind kind) {
        if (kind != OverheadLineWireKind.OVERHEAD_LINE_WIRE) return true;
        var type = OverheadSupportType.find(state);
        return type != OverheadSupportType.B1 && type != OverheadSupportType.B2;
    }
}
