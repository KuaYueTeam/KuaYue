package cn.kycraft.kuayue.overhead_line.pantograph.mechanics;

/**
 * One closed solution of the single-arm pantograph mechanism for a fixed
 * pull-rod angle. All coordinates are block-local and all angles are radians.
 *
 * <p>{@code largeArmAngle} is beta, {@code connectingRodAngle} is gamma and
 * {@code smallArmAngle} is theta from the contract. The listed angles are the
 * physical angles measured from +Z towards +Y. The render angles are their
 * negatives because a right-handed rotation about +X turns +Z towards -Y.</p>
 *
 * @param pullRodAngle       alpha (input)
 * @param largeArmAngle      beta
 * @param connectingRodAngle gamma
 * @param smallArmAngle      theta
 * @param pullRodTip         C = pullRodPivot + pullRodLength * (0, sin alpha, cos alpha)
 * @param largeArmTip        D = largeArmPivot + largeArmLength * (0, sin beta, cos beta)
 * @param bowHeadPivot       E = D + smallArmLength * (0, sin theta, cos theta)
 * @param contactPoint       E + bowHeadOffset
 * @param contactHeight      contactPoint.y (block-local absolute Y)
 * @param closureError       abs(|D - C| - connectingRodLength), blocks
 */
public record MechanismSolution(
        double pullRodAngle,
        double largeArmAngle,
        double connectingRodAngle,
        double smallArmAngle,
        Vec3 pullRodTip,
        Vec3 largeArmTip,
        Vec3 bowHeadPivot,
        Vec3 contactPoint,
        double contactHeight,
        double closureError) {
}
