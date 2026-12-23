package cn.kycraft.kuayue.coupling.client;

import cn.kycraft.kuayue.coupling.attachment.CarriagePorts;
import cn.kycraft.kuayue.coupling.attachment.TrainLine;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/** Clearance in block units, evaluated in each car's own frame so bends cannot swap hoses. */
final class HoseGeometry {
    private static final double FREE_DROP = 3.85 / 16;
    private static final double UNDER_HOOK = 5.4 / 16;
    private static final double JOINT_CLEARANCE = 2.75 / 16;

    private HoseGeometry() {}

    static double drop(
            CarriagePorts.Mount a,
            CarriagePorts.Mount hookA,
            Direction axisA,
            CarriagePorts.Mount b,
            CarriagePorts.Mount hookB,
            Direction axisB) {
        if (hookA == null || hookB == null) return FREE_DROP;
        var offsetA = a.outlet(axisA).subtract(hookA.outlet(axisA));
        var offsetB = b.outlet(axisB).subtract(hookB.outlet(axisB));
        // The two outward normals are opposed. Two sockets both on their own right cross the hook.
        double sideA =
                offsetA.dot(
                        Vec3.atLowerCornerOf(a.outward(axisA).getCounterClockWise().getNormal()));
        double sideB =
                offsetB.dot(
                        Vec3.atLowerCornerOf(b.outward(axisB).getCounterClockWise().getNormal()));
        if (sideA * sideB <= 0) return FREE_DROP;
        double below = Math.max(FREE_DROP, (offsetA.y + offsetB.y) / 2 + UNDER_HOOK);
        // Use the same physical end for both paths when a pair has been crossed.
        // Reversing the consist must not exchange their vertical order.
        var datum = hookA.port().id().compareTo(hookB.port().id()) < 0 ? a : b;
        return datum.port().line().equals(TrainLine.RESERVOIR) ? below + JOINT_CLEARANCE : below;
    }
}
