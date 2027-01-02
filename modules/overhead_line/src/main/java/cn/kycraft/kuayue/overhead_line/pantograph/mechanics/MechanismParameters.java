package cn.kycraft.kuayue.overhead_line.pantograph.mechanics;

import java.util.Objects;

/**
 * Complete, immutable set of inputs that determine the geometry of the
 * pantograph mechanism.
 *
 * <p>This record is also the cache key of {@link PantographMappingCache}: every
 * value that can change a joint position, an angle or the height-to-angle
 * mapping is part of the record, so equal keys always produce identical
 * mappings and any geometry-affecting configuration change produces a new
 * key.</p>
 *
 * @param modelId           contract model id, e.g. {@code kuayue:hxd3d_pantograph}
 * @param partModels        five model resource IDs (used by {@link PantographPose})
 * @param basePivot         base installation point P (block-local absolute)
 * @param pullRodPivot      rotation pivot of the pull rod (must equal basePivot)
 * @param largeArmPivot     rotation pivot B of the large arm
 * @param linkLengths       five link lengths and the small-arm base angle
 * @param minHeight         configured lowest contact reference height (block-local Y)
 * @param maxHeight         configured highest contact reference height (block-local Y)
 * @param pullRodAngleMin   lower bound of the pull-rod angle, radians (raised side)
 * @param pullRodAngleMax   upper bound of the pull-rod angle, radians (lowered side)
 * @param bowHeadOffset     E -> contact reference offset (blocks)
 */
public record MechanismParameters(
        String modelId,
        PantographPartModels partModels,
        Vec3 basePivot,
        Vec3 pullRodPivot,
        Vec3 largeArmPivot,
        LinkLengths linkLengths,
        double minHeight,
        double maxHeight,
        double pullRodAngleMin,
        double pullRodAngleMax,
        Vec3 bowHeadOffset) {

    public MechanismParameters {
        Objects.requireNonNull(modelId, "modelId");
        Objects.requireNonNull(partModels, "partModels");
        Objects.requireNonNull(basePivot, "basePivot");
        Objects.requireNonNull(pullRodPivot, "pullRodPivot");
        Objects.requireNonNull(largeArmPivot, "largeArmPivot");
        Objects.requireNonNull(linkLengths, "linkLengths");
        Objects.requireNonNull(bowHeadOffset, "bowHeadOffset");
        requireFinite(minHeight, "minHeight");
        requireFinite(maxHeight, "maxHeight");
        requireFinite(pullRodAngleMin, "pullRodAngleMin");
        requireFinite(pullRodAngleMax, "pullRodAngleMax");
        if (minHeight >= maxHeight) {
            throw new IllegalArgumentException("minHeight must be < maxHeight");
        }
        if (!(0.0 < pullRodAngleMin && pullRodAngleMin < pullRodAngleMax && pullRodAngleMax < Math.PI)) {
            throw new IllegalArgumentException("pull rod angles must satisfy 0 < min < max < pi");
        }
    }

    private static void requireFinite(double value, String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite, got " + value);
        }
    }
}
