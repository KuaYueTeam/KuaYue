package cn.kycraft.kuayue.parts.locomotives.dfh;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4fc;

/** Tracks which end leads using the captured panel's world pose on logical client ticks. */
final class DFH2LampDirection {
    // Create can interpolate backwards for several ticks while correcting carriage position.
    // Decay signed and absolute travel together so a correction cannot gain weight during a stop.
    private static final float DECAY = 0.9f;
    // Require more than three times as much travel in one direction as in the other.
    private static final float MIN_NET_FRACTION = 0.5f;
    private static final float MIN_TRAVEL = 0.01f;
    private boolean leading;
    private boolean sampled;
    private float x;
    private float z;
    private float net;
    private float total;

    DFH2LampDirection(boolean initialLeading) {
        leading = initialLeading;
    }

    boolean sample(@Nullable Matrix4fc host, int facingX, int facingZ) {
        if (host == null) {
            sampled = false;
            net = total = 0f;
            return leading;
        }
        if (sampled) {
            // Project displacement onto the rotated panel axis. The two ends see opposite signs
            // regardless of how the locomotive was assembled or which way the track curves.
            float forwardX = host.m00() * facingX + host.m20() * facingZ;
            float forwardZ = host.m02() * facingX + host.m22() * facingZ;
            float step = (host.m30() - x) * forwardX + (host.m32() - z) * forwardZ;
            net = net * DECAY + step;
            total = total * DECAY + Math.abs(step);
            if (Math.abs(net) > Math.max(MIN_TRAVEL, total * MIN_NET_FRACTION)) {
                leading = net > 0;
            }
        }
        x = host.m30();
        z = host.m32();
        sampled = true;
        return leading;
    }
}
