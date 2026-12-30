package cn.kycraft.kuayue.overhead_line.pantograph.mechanics;

import java.util.Objects;

/**
 * Modern, pure-Java implementation of the NeoKuayue single-arm pantograph
 * closed-chain kinematics in blocks and radians.
 *
 * <p>Given a pull-rod angle alpha, the mechanism solves the unique closed
 * configuration (large-arm angle beta, connecting-rod angle gamma, small-arm
 * direction theta), all joint positions and the contact height. The
 * height-to-angle mapping H(alpha) is strictly decreasing over the configured
 * angle interval, so its inverse is obtained by a table bracketing search
 * followed by bisection and linear interpolation.</p>
 *
 * <p>Legacy NeoKuayue modeled everything in pixels and degrees and sampled the
 * map in degrees. Conversion helpers for migration/tests live exclusively in
 * {@link LegacyUnits}.</p>
 */
public final class PantographMechanism {
    /** Minimum number of samples required by the contract. */
    public static final int MIN_SAMPLES = 256;
    /** Maximum sampling step in radians required by the contract. */
    public static final double MAX_SAMPLE_STEP = 0.001;
    private static final double CLOSURE_TOLERANCE = 1.0e-6;
    private static final double ANGLE_EPSILON = 1.0e-9;

    private final MechanismParameters parameters;
    private final double[] sampleAngles;
    private final double[] sampleHeights;

    public PantographMechanism(MechanismParameters parameters) {
        this.parameters = Objects.requireNonNull(parameters, "parameters");
        validateJoints(parameters);

        double range = parameters.pullRodAngleMax() - parameters.pullRodAngleMin();
        if (range > 2 * Math.PI)
            throw new IllegalArgumentException("pullRodAngle range exceeds one revolution");
        int samples = Math.max(MIN_SAMPLES, (int) Math.ceil(range / MAX_SAMPLE_STEP) + 1);
        this.sampleAngles = new double[samples];
        this.sampleHeights = new double[samples];
        for (int i = 0; i < samples; i++) {
            double fraction = i / (double) (samples - 1);
            double alpha = parameters.pullRodAngleMin() + range * fraction;
            MechanismSolution solution = solveRaw(parameters, alpha);
            sampleAngles[i] = alpha;
            sampleHeights[i] = solution.contactHeight();
        }
        for (int i = 0; i + 1 < samples; i++) {
            if (!(sampleHeights[i + 1] < sampleHeights[i])) {
                throw new IllegalArgumentException(
                        "mechanism height mapping is not strictly decreasing at pullRodAngle="
                                + sampleAngles[i] + " -> " + sampleAngles[i + 1]
                                + " (" + sampleHeights[i] + " -> " + sampleHeights[i + 1] + ")");
            }
        }
        double reachableMin = sampleHeights[samples - 1];
        double reachableMax = sampleHeights[0];
        if (parameters.minHeight() < reachableMin - CLOSURE_TOLERANCE
                || parameters.maxHeight() > reachableMax + CLOSURE_TOLERANCE) {
            throw new IllegalArgumentException(
                    "limits height range " + parameters.minHeight() + ".." + parameters.maxHeight()
                            + " is not reachable; mechanism reaches " + reachableMin + ".." + reachableMax);
        }
    }

    private static void validateJoints(MechanismParameters parameters) {
        Vec3 base = parameters.basePivot();
        Vec3 pullRod = parameters.pullRodPivot();
        Vec3 largeArm = parameters.largeArmPivot();
        if (pullRod.distanceTo(base) > CLOSURE_TOLERANCE) {
            throw new IllegalArgumentException("joints.pullRodPivot must equal joints.basePivot");
        }
        if (Math.abs(largeArm.x() - base.x()) > CLOSURE_TOLERANCE
                || Math.abs(largeArm.y() - base.y()) > CLOSURE_TOLERANCE
                || Math.abs(largeArm.z() - (base.z() + parameters.linkLengths().baselineLength()))
                > CLOSURE_TOLERANCE) {
            throw new IllegalArgumentException(
                    "joints.largeArmPivot must equal basePivot + (0, 0, baselineLength)");
        }
    }

    /**
     * Solves the closed chain for an arbitrary finite angle, without the
     * configured angle-range check. Intended for configuration validation and
     * for the mapping table; ordinary callers use {@link #solve(double)}.
     */
    public static MechanismSolution solveRaw(MechanismParameters parameters, double pullRodAngle) {
        Objects.requireNonNull(parameters, "parameters");
        if (!Double.isFinite(pullRodAngle)) {
            throw new IllegalArgumentException("pullRodAngle must be finite");
        }
        LinkLengths links = parameters.linkLengths();
        double pr = links.pullRodLength();
        double la = links.largeArmLength();
        double bl = links.baselineLength();
        double cr = links.connectingRodLength();
        double sl = links.smallArmLength();
        double sa = links.smallArmBaseAngle();

        Vec3 base = parameters.basePivot();
        Vec3 largeArmPivot = parameters.largeArmPivot();

        double cosAlpha = Math.cos(pullRodAngle);
        double sinAlpha = Math.sin(pullRodAngle);

        double cY = parameters.pullRodPivot().y() + pr * sinAlpha;
        double cZ = parameters.pullRodPivot().z() + pr * cosAlpha;

        double k1 = (pr * pr + la * la + bl * bl - cr * cr) / (2.0 * pr * la * bl);
        double k2 = sinAlpha / bl;
        double k3 = cosAlpha / bl - 1.0 / pr;
        double k4 = cosAlpha / la - k1;
        double k2Squared = k2 * k2;
        double k3Squared = k3 * k3;
        double delta = k3Squared * k4 * k4 - (k2Squared + k3Squared) * (k4 * k4 - k2Squared);
        if (delta < -1.0e-12) {
            throw new IllegalArgumentException("mechanism cannot close at pullRodAngle=" + pullRodAngle
                    + ": negative discriminant (delta=" + delta + ")");
        }
        double sqrtDelta = Math.sqrt(Math.max(0.0, delta));
        double denominator = k2Squared + k3Squared;
        if (denominator <= 0.0) {
            throw new IllegalArgumentException("mechanism cannot close at pullRodAngle=" + pullRodAngle
                    + ": degenerate beta equation");
        }
        double cosBeta = (-(k3 * k4) + sqrtDelta) / denominator;
        if (!withinAcosRange(cosBeta)) {
            throw new IllegalArgumentException("mechanism cannot close at pullRodAngle=" + pullRodAngle
                    + ": beta acos argument out of range (" + cosBeta + ")");
        }
        double beta = Math.acos(clampUnit(cosBeta));

        double dY = largeArmPivot.y() + la * Math.sin(beta);
        double dZ = largeArmPivot.z() + la * Math.cos(beta);

        double gammaArgument = (dZ - cZ) / cr;
        if (!withinAcosRange(gammaArgument)) {
            throw new IllegalArgumentException("mechanism cannot close at pullRodAngle=" + pullRodAngle
                    + ": |Dz-Cz| exceeds connectingRodLength (" + gammaArgument + ")");
        }
        double gamma = Math.acos(clampUnit(gammaArgument));

        double theta = sa + gamma - Math.PI;
        double eY = dY + sl * Math.sin(theta);
        double eZ = dZ + sl * Math.cos(theta);

        Vec3 c = new Vec3(parameters.pullRodPivot().x(), cY, cZ);
        Vec3 d = new Vec3(largeArmPivot.x(), dY, dZ);
        Vec3 e = new Vec3(base.x(), eY, eZ);
        Vec3 contactPoint = e.add(parameters.bowHeadOffset());

        double closureError = Math.abs(c.distanceTo(d) - cr);
        if (!(closureError < CLOSURE_TOLERANCE)) {
            throw new IllegalArgumentException("mechanism cannot close at pullRodAngle=" + pullRodAngle
                    + ": connecting rod closure error " + closureError + " exceeds " + CLOSURE_TOLERANCE);
        }

        return new MechanismSolution(pullRodAngle, beta, gamma, theta, c, d, e,
                contactPoint, contactPoint.y(), closureError);
    }

    private static boolean withinAcosRange(double value) {
        return value >= -1.0 - 1.0e-9 && value <= 1.0 + 1.0e-9;
    }

    private static double clampUnit(double value) {
        return Math.max(-1.0, Math.min(1.0, value));
    }

    public MechanismParameters parameters() {
        return parameters;
    }

    /** Solves the mechanism at a pull-rod angle inside the configured limits. */
    public MechanismSolution solve(double pullRodAngle) {
        if (!Double.isFinite(pullRodAngle)) {
            throw new IllegalArgumentException("pullRodAngle must be finite");
        }
        if (pullRodAngle < parameters.pullRodAngleMin() - ANGLE_EPSILON
                || pullRodAngle > parameters.pullRodAngleMax() + ANGLE_EPSILON) {
            throw new IllegalArgumentException("pullRodAngle " + pullRodAngle
                    + " is outside [" + parameters.pullRodAngleMin() + ", "
                    + parameters.pullRodAngleMax() + "]");
        }
        return solveRaw(parameters,
                Math.max(parameters.pullRodAngleMin(), Math.min(parameters.pullRodAngleMax(), pullRodAngle)));
    }

    /** Exact contact reference height H(alpha) for the given pull-rod angle. */
    public double heightAt(double pullRodAngle) {
        return solve(pullRodAngle).contactHeight();
    }

    private double heightRaw(double pullRodAngle) {
        return solveRaw(parameters, pullRodAngle).contactHeight();
    }

    /**
     * Inverse mapping alpha = H^-1(height).
     *
     * <p>The input height is clamped to {@code [limits.minHeight,
     * limits.maxHeight]}. The sampled, precomputed mapping brackets the target,
     * then bisection narrows the bracket to 1e-12 rad and a final linear
     * interpolation yields the angle. The result is always clamped to
     * {@code [limits.pullRodAngleMin, limits.pullRodAngleMax]}.</p>
     */
    public double angleAtHeight(double contactHeight) {
        if (!Double.isFinite(contactHeight)) {
            throw new IllegalArgumentException("contactHeight must be finite");
        }
        double h = Math.max(parameters.minHeight(), Math.min(parameters.maxHeight(), contactHeight));
        double minAngle = parameters.pullRodAngleMin();
        double maxAngle = parameters.pullRodAngleMax();
        double hAtMinAngle = heightRaw(minAngle);
        double hAtMaxAngle = heightRaw(maxAngle);
        if (h >= hAtMinAngle) {
            return minAngle;
        }
        if (h <= hAtMaxAngle) {
            return maxAngle;
        }

        int loIndex = 0;
        int hiIndex = sampleHeights.length - 1;
        if (!(sampleHeights[loIndex] >= h && sampleHeights[hiIndex] <= h)) {
            // The configured limits may lie slightly outside the sampled endpoints within tolerance.
            return h > sampleHeights[0] ? minAngle : maxAngle;
        }
        while (hiIndex - loIndex > 1) {
            int mid = (loIndex + hiIndex) >>> 1;
            if (sampleHeights[mid] >= h) {
                loIndex = mid;
            } else {
                hiIndex = mid;
            }
        }
        double lo = sampleAngles[loIndex];
        double hi = sampleAngles[hiIndex];
        for (int iteration = 0; iteration < 80 && hi - lo > 1.0e-12; iteration++) {
            double mid = 0.5 * (lo + hi);
            if (heightRaw(mid) > h) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        double hLo = heightRaw(lo);
        double hHi = heightRaw(hi);
        double denominator = hLo - hHi;
        double alpha;
        if (Math.abs(denominator) < 1.0e-15) {
            alpha = 0.5 * (lo + hi);
        } else {
            alpha = lo + (hLo - h) / denominator * (hi - lo);
        }
        return Math.max(minAngle, Math.min(maxAngle, alpha));
    }

    /** Full pose for a pull-rod angle inside the configured limits. */
    public PantographPose poseAt(double pullRodAngle) {
        return buildPose(parameters, solve(pullRodAngle));
    }

    /** Full pose for a contact reference height; the height is clamped by the mapping. */
    public PantographPose poseForHeight(double contactHeight) {
        return poseAt(angleAtHeight(contactHeight));
    }

    private static PantographPose buildPose(MechanismParameters parameters, MechanismSolution solution) {
        Vec3 axis = new Vec3(1.0, 0.0, 0.0);
        String order = "XYZ";
        PantographPartModels models = parameters.partModels();

        Vec3 basePivot = parameters.basePivot();
        Vec3 largeArmPivot = parameters.largeArmPivot();
        Vec3 pullRodTip = solution.pullRodTip();
        Vec3 largeArmTip = solution.largeArmTip();
        Vec3 bowHeadPivot = solution.bowHeadPivot();
        Vec3 contactPoint = solution.contactPoint();

        // The static base OBJ is in mounting-plane coordinates. Its hinge is already in the mesh.
        PartPose base = new PartPose("base", models.base(), new Vec3(0, 0, 0), axis, 0.0, order,
                basePivot, basePivot, 0.0);
        PartPose largeArm = new PartPose("large_arm", models.largeArm(), largeArmPivot, axis,
                -solution.largeArmAngle(), order, largeArmPivot, largeArmTip,
                largeArmPivot.distanceTo(largeArmTip));
        PartPose pullRod = new PartPose("pull_rod", models.pullRod(), parameters.pullRodPivot(), axis,
                -solution.pullRodAngle(), order, parameters.pullRodPivot(), pullRodTip,
                parameters.pullRodPivot().distanceTo(pullRodTip));
        // The legacy small_arm OBJ is a composite mesh: it is anchored at the pull-rod
        // tip C and rotated by -gamma, containing both C->D and D->E geometry.
        PartPose smallArm = new PartPose("small_arm", models.smallArm(), pullRodTip, axis,
                -solution.connectingRodAngle(), order, pullRodTip, bowHeadPivot,
                pullRodTip.distanceTo(bowHeadPivot));
        // The bow head is always horizontal: no rotation.
        PartPose bowHead = new PartPose("bow_head", models.bowHead(), bowHeadPivot, axis,
                0.0, order, contactPoint, contactPoint, 0.0);
        return new PantographPose(solution, base, largeArm, pullRod, smallArm, bowHead);
    }

    /** Number of precomputed mapping samples (>= 256, step <= 0.001 rad). */
    public int sampleCount() {
        return sampleAngles.length;
    }

    public double sampleAngle(int index) {
        return sampleAngles[index];
    }

    public double sampleHeight(int index) {
        return sampleHeights[index];
    }

    public double[] copySampleAngles() {
        return sampleAngles.clone();
    }

    public double[] copySampleHeights() {
        return sampleHeights.clone();
    }
}
