package cn.kycraft.kuayue.overhead_line.pantograph.entity;

import cn.kycraft.kuayue.overhead_line.pantograph.contact.PantographLocalFrame;
import cn.kycraft.kuayue.overhead_line.pantograph.block.PantographBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Pure frame math shared by placed and contraption pantographs.
 *
 * <p>The contract frame is right-handed: +X is the lateral right axis, +Y is up and +Z is the
 * longitudinal forward axis, with the origin at the lower corner of the mounting plane. The block state's
 * {@code FACING} is the longitudinal forward direction, and {@code right = up x forward} keeps
 * {@code up = forward x right} for every horizontal facing.</p>
 */
public final class PantographFrames {
    private static final Vec3 UP = new Vec3(0.0, 1.0, 0.0);

    private PantographFrames() {
    }

    /** Block-space frame relative to the block minimum corner. */
    public record LocalFrame(Vec3 originOffset, Vec3 right, Vec3 up, Vec3 forward) {
    }

    /** Uses the same mounting plane for a rendered bow and its server contact query. */
    public static LocalFrame local(BlockState state) {
        LocalFrame frame = local(state.getValue(PantographBlock.FACING));
        if (!state.getValue(PantographBlock.RECESSED)) return frame;
        return new LocalFrame(frame.originOffset().add(0, -.5, 0), frame.right(), frame.up(), frame.forward());
    }

    public static LocalFrame local(Direction facing) {
        Vec3 forward = new Vec3(facing.getStepX(), facing.getStepY(), facing.getStepZ());
        // HORIZONTAL_FACING never has a vertical component, so the frame is always well defined.
        Vec3 right = UP.cross(forward);
        Vec3 originOffset = new Vec3(0.5, 0.0, 0.5).subtract(right.scale(0.5)).subtract(forward.scale(0.5));
        return new LocalFrame(originOffset, right, UP, forward);
    }

    /** World frame of a placed pantograph block. */
    public static PantographLocalFrame forPlacedBlock(BlockState state, BlockPos pos) {
        LocalFrame local = local(state);
        Vec3 origin = new Vec3(pos.getX(), pos.getY(), pos.getZ()).add(local.originOffset());
        return PantographLocalFrame.of(origin, local.right(), local.up(), local.forward());
    }

    /** World frame of a contraption actor: the local frame rotated and translated by the contraption. */
    public static PantographLocalFrame forContraption(LocalFrame local,
                                                      Vec3 worldOrigin, Vec3 worldRight, Vec3 worldUp,
                                                      Vec3 worldForward) {
        var axes = PantographLocalFrame.of(Vec3.ZERO, worldRight, worldUp, worldForward);
        return PantographLocalFrame.of(worldOrigin.add(axes.toWorld(local.originOffset())),
                axes.toWorld(local.right()), axes.toWorld(local.up()), axes.toWorld(local.forward()));
    }
}
