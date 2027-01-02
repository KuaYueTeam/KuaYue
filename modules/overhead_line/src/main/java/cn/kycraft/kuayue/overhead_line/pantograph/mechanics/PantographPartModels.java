package cn.kycraft.kuayue.overhead_line.pantograph.mechanics;

import java.util.Objects;

/**
 * Model resource IDs of the five render parts. They travel with the pose so
 * that renderers do not need to hard-code legacy model paths.
 */
public record PantographPartModels(String base, String largeArm, String pullRod, String smallArm, String bowHead) {
    public PantographPartModels {
        Objects.requireNonNull(base, "base model id");
        Objects.requireNonNull(largeArm, "large_arm model id");
        Objects.requireNonNull(pullRod, "pull_rod model id");
        Objects.requireNonNull(smallArm, "small_arm model id");
        Objects.requireNonNull(bowHead, "bow_head model id");
    }
}
