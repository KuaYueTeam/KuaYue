package cn.kycraft.kuayue.overhead_line.pantograph.mechanics;

import java.util.List;
import java.util.Objects;

/**
 * Full render pose of the five-part pantograph for one pull-rod angle.
 *
 * <p>All coordinates are block-local; all angles are radians. The bow head is
 * kept horizontal ({@code bowHead.rotationAngle() == 0}) for every input
 * angle.</p>
 */
public record PantographPose(
        MechanismSolution solution,
        PartPose base,
        PartPose largeArm,
        PartPose pullRod,
        PartPose smallArm,
        PartPose bowHead) {

    public PantographPose {
        Objects.requireNonNull(solution, "solution");
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(largeArm, "largeArm");
        Objects.requireNonNull(pullRod, "pullRod");
        Objects.requireNonNull(smallArm, "smallArm");
        Objects.requireNonNull(bowHead, "bowHead");
    }

    /** The five parts in assembly order: base, large_arm, pull_rod, small_arm, bow_head. */
    public List<PartPose> parts() {
        return List.of(base, largeArm, pullRod, smallArm, bowHead);
    }

    public PartPose part(String partKey) {
        return switch (partKey) {
            case "base" -> base;
            case "large_arm" -> largeArm;
            case "pull_rod" -> pullRod;
            case "small_arm" -> smallArm;
            case "bow_head" -> bowHead;
            default -> throw new IllegalArgumentException("Unknown part key: " + partKey);
        };
    }
}
