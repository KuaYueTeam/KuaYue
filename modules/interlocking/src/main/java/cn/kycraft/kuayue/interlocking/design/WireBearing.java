package cn.kycraft.kuayue.interlocking.design;

import net.minecraft.util.Mth;

/** Signed Minecraft yaw relative to the camera. A device directly above/below stays centred. */
record WireBearing(int x, int arrow, int elevation, int distance) {
    static WireBearing of(double dx, double dy, double dz, float yaw) {
        double angle =
                dx * dx + dz * dz < .25
                        ? 0
                        : Mth.wrapDegrees(Math.toDegrees(Math.atan2(-dx, dz)) - yaw);
        int x = (int) Math.round(Math.clamp(angle, -90, 90) * 85 / 90);
        return new WireBearing(
                x,
                Math.abs(angle) > 90 ? Integer.signum(x) : 0,
                (int) Math.round(dy),
                (int) Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz)));
    }
}
