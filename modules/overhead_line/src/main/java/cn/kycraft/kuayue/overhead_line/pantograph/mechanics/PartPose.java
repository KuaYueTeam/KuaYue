package cn.kycraft.kuayue.overhead_line.pantograph.mechanics;

import java.util.Objects;

/**
 * Pose of one render part, ready to be consumed by a renderer.
 *
 * <p>The legacy renderer placed each OBJ at its pivot and applied a single
 * rotation about the local +X axis. {@code rotationAngle} follows that same
 * convention (radians, right-handed about +X), so the large arm, pull rod and
 * composite small arm use the negative physical angles. The bow head is
 * explicitly horizontal: its {@code rotationAngle} is always zero.</p>
 *
 * @param part          contract part key: base, large_arm, pull_rod, small_arm, bow_head
 * @param modelId       model resource ID of the part
 * @param pivot         render anchor in block-local coordinates
 * @param rotationAxis  unit rotation axis (v1: +X)
 * @param rotationAngle rotation about {@code rotationAxis}, radians
 * @param rotationOrder contract rotation order string (v1: XYZ)
 * @param start         start point of the part's axis
 * @param end           end point of the part's axis
 * @param axialLength   straight-line length from {@code start} to {@code end}, blocks
 *                      (0 for the base and bow head, which are not stretched)
 */
public record PartPose(
        String part,
        String modelId,
        Vec3 pivot,
        Vec3 rotationAxis,
        double rotationAngle,
        String rotationOrder,
        Vec3 start,
        Vec3 end,
        double axialLength) {

    public PartPose {
        Objects.requireNonNull(part, "part");
        Objects.requireNonNull(modelId, "modelId");
        Objects.requireNonNull(pivot, "pivot");
        Objects.requireNonNull(rotationAxis, "rotationAxis");
        Objects.requireNonNull(rotationOrder, "rotationOrder");
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
        if (!Double.isFinite(rotationAngle)) {
            throw new IllegalArgumentException("rotationAngle must be finite");
        }
        if (!Double.isFinite(axialLength) || axialLength < 0.0) {
            throw new IllegalArgumentException("axialLength must be finite and >= 0");
        }
    }
}
