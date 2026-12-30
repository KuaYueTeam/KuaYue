package cn.kycraft.kuayue.overhead_line.pantograph.config;

import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.LinkLengths;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.MechanismParameters;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.PantographMechanism;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.PantographMotion;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.PantographPartModels;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.Vec3;

import java.util.Set;
import java.util.regex.Pattern;

/**
 * Immutable, validated view of a {@code schemaVersion = 1} pantograph
 * configuration (see {@code docs/pantograph-contract.md}).
 *
 * <p>All lengths are blocks, all angles radians and all heights absolute
 * block-local Y coordinates. Constructing a configuration validates the full
 * contract, including that the linkage closes and that the height mapping is
 * strictly monotonic over the configured limits.</p>
 */
public record PantographConfig(
        int schemaVersion,
        String modelId,
        CoordinateSystem coordinateSystem,
        Parts parts,
        Joints joints,
        LinkLengths linkLengths,
        BowContact bowContact,
        Limits limits,
        PantographMotion motion) {

    public static final int SUPPORTED_SCHEMA_VERSION = 1;
    public static final String CANONICAL_MODEL_ID = "kuayue:hxd3d_pantograph";
    public static final Set<String> PART_KEYS = Set.of("base", "large_arm", "pull_rod", "small_arm", "bow_head");
    private static final Pattern RESOURCE_ID = Pattern.compile("^[a-z0-9_.-]+:[a-z0-9_./-]+$");
    private static final Set<String> ROTATION_ORDERS = Set.of("XYZ", "YXZ", "ZXY", "ZYX", "XZY", "YZX");
    private static final Set<String> PIVOT_REFS = Set.of(
            "mount", "largeArmPivot", "pullRodPivot", "pullRodTip", "bowHeadPivot");
    private static final Set<String> ROTATION_DRIVERS = Set.of(
            "fixedZero", "negativeLargeArmAngle", "negativePullRodAngle", "negativeConnectingRodAngle");

    // HXD3D bow OBJ is anchored at linkage joint E. Use the midpoint of the two carbon strips.
    private static final Vec3 SLIDING_SURFACE = new Vec3(.5, .171756, .0027235);

    /** Fixed geometry and motion shared by placed blocks and train actors. */
    public static final PantographConfig HXD3D = new PantographConfig(
            SUPPORTED_SCHEMA_VERSION, CANONICAL_MODEL_ID,
            new CoordinateSystem("block_min_corner", "lateral", "up", "longitudinal_forward", "right_handed", "block", "radian", "block_per_tick", "block_per_tick_squared", "tick"),
            new Parts(
                    new Part("kuayue:block/hxd3d/pantograph/hxd3d_panto_base", new Vec3(1.0, 0.0, 0.0), "XYZ", "mount", "fixedZero"),
                    new Part("kuayue:block/hxd3d/pantograph/hxd3d_panto_large_arm", new Vec3(1.0, 0.0, 0.0), "XYZ", "largeArmPivot", "negativeLargeArmAngle"),
                    new Part("kuayue:block/hxd3d/pantograph/hxd3d_panto_pull_rod", new Vec3(1.0, 0.0, 0.0), "XYZ", "pullRodPivot", "negativePullRodAngle"),
                    new Part("kuayue:block/hxd3d/pantograph/hxd3d_panto_small_arm", new Vec3(1.0, 0.0, 0.0), "XYZ", "pullRodTip", "negativeConnectingRodAngle"),
                    new Part("kuayue:block/hxd3d/pantograph/hxd3d_panto_bow_head", new Vec3(1.0, 0.0, 0.0), "XYZ", "bowHeadPivot", "fixedZero")),
            new Joints(new Vec3(0.0, 0.25, 0.28125), new Vec3(0.0, 0.25, 0.28125), new Vec3(0.0, 0.25, 0.83125)),
            new LinkLengths(0.55, 1.59, 1.22, 0.195625, 1.58, 2.8099800957),
            new BowContact(1.4375, 1.990848, .234227, SLIDING_SURFACE, 0.05, 0.05),
            new Limits(0.5152936704 + SLIDING_SURFACE.y(), 2.2773869487 + SLIDING_SURFACE.y(),
                    2.0943951024, 2.9670597284),
            new PantographMotion(0.012, 0.012, 0.014, 0.02, 0.004));

    public PantographConfig {
        validateAll(new RawConfig(
                schemaVersion, modelId, coordinateSystem, parts, joints,
                linkLengths, bowContact, limits, motion));
    }

    public MechanismParameters toMechanismParameters() {
        PantographPartModels models = new PantographPartModels(
                parts.base().modelId(), parts.large_arm().modelId(), parts.pull_rod().modelId(),
                parts.small_arm().modelId(), parts.bow_head().modelId());
        return new MechanismParameters(
                modelId, models, joints.basePivot(), joints.pullRodPivot(), joints.largeArmPivot(),
                linkLengths, limits.minHeight(), limits.maxHeight(),
                limits.pullRodAngleMin(), limits.pullRodAngleMax(), bowContact.bowHeadOffset());
    }

    /** Builds the validation table for this geometry. */
    public PantographMechanism buildMechanism() {
        return new PantographMechanism(toMechanismParameters());
    }

    private static void validateAll(RawConfig c) {
        if (c.schemaVersion != SUPPORTED_SCHEMA_VERSION) {
            throw invalid("schemaVersion", "must be the integer " + SUPPORTED_SCHEMA_VERSION
                    + ", got " + c.schemaVersion);
        }
        requireModelId("modelId", c.modelId);

        CoordinateSystem cs = require(c.coordinateSystem, "coordinateSystem", "must be an object");
        requireExact("coordinateSystem.origin", cs.origin(), "block_min_corner");
        requireExact("coordinateSystem.xAxis", cs.xAxis(), "lateral");
        requireExact("coordinateSystem.yAxis", cs.yAxis(), "up");
        requireExact("coordinateSystem.zAxis", cs.zAxis(), "longitudinal_forward");
        requireExact("coordinateSystem.handedness", cs.handedness(), "right_handed");
        requireExact("coordinateSystem.lengthUnit", cs.lengthUnit(), "block");
        requireExact("coordinateSystem.angleUnit", cs.angleUnit(), "radian");
        requireExact("coordinateSystem.speedUnit", cs.speedUnit(), "block_per_tick");
        requireExact("coordinateSystem.accelerationUnit", cs.accelerationUnit(), "block_per_tick_squared");
        requireExact("coordinateSystem.timeUnit", cs.timeUnit(), "tick");

        Parts parts = require(c.parts, "parts", "must be an object");
        validatePart("base", parts.base());
        validatePart("large_arm", parts.large_arm());
        validatePart("pull_rod", parts.pull_rod());
        validatePart("small_arm", parts.small_arm());
        validatePart("bow_head", parts.bow_head());

        Joints joints = require(c.joints, "joints", "must be an object");
        requireVec3("joints.basePivot", joints.basePivot());
        requireVec3("joints.pullRodPivot", joints.pullRodPivot());
        requireVec3("joints.largeArmPivot", joints.largeArmPivot());
        if (joints.pullRodPivot().distanceTo(joints.basePivot()) > 1.0e-6) {
            throw invalid("joints.pullRodPivot", "must equal joints.basePivot within 1e-6");
        }
        if (Math.abs(joints.largeArmPivot().x() - joints.basePivot().x()) > 1.0e-6
                || Math.abs(joints.largeArmPivot().y() - joints.basePivot().y()) > 1.0e-6) {
            throw invalid("joints.largeArmPivot", "x and y must equal joints.basePivot within 1e-6");
        }

        LinkLengths links = require(c.linkLengths, "linkLengths", "must be an object");
        requirePositive("linkLengths.baselineLength", links.baselineLength());
        requirePositive("linkLengths.largeArmLength", links.largeArmLength());
        requirePositive("linkLengths.pullRodLength", links.pullRodLength());
        requirePositive("linkLengths.connectingRodLength", links.connectingRodLength());
        requirePositive("linkLengths.smallArmLength", links.smallArmLength());
        requireFinite("linkLengths.smallArmBaseAngle", links.smallArmBaseAngle());
        if (!(links.smallArmBaseAngle() > 0.0 && links.smallArmBaseAngle() < Math.PI)) {
            throw invalid("linkLengths.smallArmBaseAngle", "must be > 0 and < pi, got "
                    + links.smallArmBaseAngle());
        }
        if (Math.abs(joints.largeArmPivot().z()
                - (joints.basePivot().z() + links.baselineLength())) > 1.0e-6) {
            throw invalid("joints.largeArmPivot", "z must equal joints.basePivot.z + linkLengths.baselineLength"
                    + " within 1e-6 (joints/linkLengths mismatch)");
        }

        BowContact contact = require(c.bowContact, "bowContact", "must be an object");
        requireFinite("bowContact.slidingPlateWidth", contact.slidingPlateWidth());
        if (!(contact.slidingPlateWidth() > 0.0)) {
            throw invalid("bowContact.slidingPlateWidth", "must be > 0, got " + contact.slidingPlateWidth());
        }
        // Explicit finiteness checks before every comparison: NaN makes both
        // `a < b` and `a >= b` false, so a comparison alone cannot reject it.
        requireFinite("bowContact.bowAngleWidth", contact.bowAngleWidth());
        if (!(contact.bowAngleWidth() >= contact.slidingPlateWidth())) {
            throw invalid("bowContact.bowAngleWidth", "must be >= bowContact.slidingPlateWidth");
        }
        requireFinite("bowContact.stripSpacing", contact.stripSpacing());
        if (contact.stripSpacing() < 0) throw invalid("bowContact.stripSpacing", "must be non-negative");
        requireVec3("bowContact.bowHeadOffset", contact.bowHeadOffset());
        if (Math.abs(contact.bowHeadOffset().x()) > 4.0
                || Math.abs(contact.bowHeadOffset().y()) > 4.0
                || Math.abs(contact.bowHeadOffset().z()) > 4.0) {
            throw invalid("bowContact.bowHeadOffset", "each component must be within [-4, 4] blocks");
        }
        requireFinite("bowContact.contactTolerance", contact.contactTolerance());
        if (!(contact.contactTolerance() >= 0.0)) {
            throw invalid("bowContact.contactTolerance", "must be >= 0, got " + contact.contactTolerance());
        }
        requireFinite("bowContact.detachTolerance", contact.detachTolerance());
        if (!(contact.detachTolerance() >= contact.contactTolerance())) {
            throw invalid("bowContact.detachTolerance", "must be >= bowContact.contactTolerance");
        }

        Limits limits = require(c.limits, "limits", "must be an object");
        requireFinite("limits.minHeight", limits.minHeight());
        requireFinite("limits.maxHeight", limits.maxHeight());
        if (!(limits.minHeight() < limits.maxHeight())) {
            throw invalid("limits.minHeight", "must be < limits.maxHeight");
        }
        requireFinite("limits.pullRodAngleMin", limits.pullRodAngleMin());
        requireFinite("limits.pullRodAngleMax", limits.pullRodAngleMax());
        if (!(limits.pullRodAngleMin() > 0.0 && limits.pullRodAngleMin() < limits.pullRodAngleMax()
                && limits.pullRodAngleMax() < Math.PI)) {
            throw invalid("limits.pullRodAngleMin", "pull rod angles must satisfy 0 < min < max < pi");
        }

        PantographMotion motion = require(c.motion, "motion", "must be an object");
        requirePositive("motion.activeRaiseSpeed", motion.activeRaiseSpeed());
        requirePositive("motion.activeLowerSpeed", motion.activeLowerSpeed());
        requirePositive("motion.contactFollowSpeed", motion.contactFollowSpeed());
        requirePositive("motion.maxVerticalSpeed", motion.maxVerticalSpeed());
        requirePositive("motion.acceleration", motion.acceleration());
        if (motion.maxVerticalSpeed() + 1.0e-12 < Math.max(motion.activeRaiseSpeed(),
                Math.max(motion.activeLowerSpeed(), motion.contactFollowSpeed()))) {
            throw invalid("motion.maxVerticalSpeed", "must be >= activeRaiseSpeed, activeLowerSpeed"
                    + " and contactFollowSpeed");
        }

        // Reproduce the complete geometry validation now, with contract field paths.
        MechanismParameters parameters;
        try {
            PantographPartModels models = new PantographPartModels(
                    parts.base().modelId(), parts.large_arm().modelId(), parts.pull_rod().modelId(),
                    parts.small_arm().modelId(), parts.bow_head().modelId());
            parameters = new MechanismParameters(c.modelId, models, joints.basePivot(), joints.pullRodPivot(),
                    joints.largeArmPivot(), links, limits.minHeight(), limits.maxHeight(),
                    limits.pullRodAngleMin(), limits.pullRodAngleMax(), contact.bowHeadOffset());
        } catch (IllegalArgumentException e) {
            throw new PantographConfigException(prefixFor(e.getMessage()) + e.getMessage(), e);
        }
        try {
            new PantographMechanism(parameters);
        } catch (IllegalArgumentException e) {
            String message = e.getMessage() == null ? "invalid mechanism geometry" : e.getMessage();
            String path;
            if (message.startsWith("joints.")) {
                path = "joints";
            } else if (message.startsWith("limits")) {
                path = "limits.minHeight/limits.maxHeight";
            } else {
                path = "linkLengths/limits.pullRodAngleMin/limits.pullRodAngleMax";
            }
            throw new PantographConfigException(path + ": " + message, e);
        }
    }

    private static String prefixFor(String message) {
        if (message == null) {
            return "linkLengths: ";
        }
        if (message.startsWith("joints.")) {
            return "";
        }
        if (message.startsWith("pullRodAngle")) {
            return "limits.";
        }
        return "linkLengths.";
    }

    private static void validatePart(String key, Part part) {
        String path = "parts." + key;
        if (part == null) {
            throw invalid(path, "is required");
        }
        requireModelId(path + ".modelId", part.modelId());
        requireVec3(path + ".rotationAxis", part.rotationAxis());
        double norm = Math.sqrt(part.rotationAxis().x() * part.rotationAxis().x()
                + part.rotationAxis().y() * part.rotationAxis().y()
                + part.rotationAxis().z() * part.rotationAxis().z());
        if (Math.abs(norm - 1.0) > 1.0e-6) {
            throw invalid(path + ".rotationAxis", "must be a unit vector (length within 1e-6 of 1), got "
                    + norm);
        }
        if (part.rotationOrder() == null || !ROTATION_ORDERS.contains(part.rotationOrder())) {
            throw invalid(path + ".rotationOrder", "must be one of " + ROTATION_ORDERS + ", got "
                    + part.rotationOrder());
        }
        if (part.pivotRef() == null || !PIVOT_REFS.contains(part.pivotRef())) {
            throw invalid(path + ".pivotRef", "must be one of " + PIVOT_REFS + ", got "
                    + part.pivotRef());
        }
        if (part.rotationDriver() == null || !ROTATION_DRIVERS.contains(part.rotationDriver())) {
            throw invalid(path + ".rotationDriver", "must be one of " + ROTATION_DRIVERS + ", got "
                    + part.rotationDriver());
        }
        // v1 render assets and PantographMechanism.buildPose implement only the
        // canonical assembly: all parts rotate about +X and follow the fixed
        // pivot/driver pairing from contract section 4. Accepting other values
        // from the general sets above would silently produce a pose that does
        // not match the configuration, so reject them instead. This deliberately
        // conflicts with the future editable per-part rotation-axis requirement
        // (t10): supporting arbitrary axes/orders/pivots needs schemaVersion 2
        // plus a renderer that applies them, not a silently ignored v1 field.
        boolean canonicalAxis = Math.abs(part.rotationAxis().x() - 1.0) <= 1.0e-6
                && Math.abs(part.rotationAxis().y()) <= 1.0e-6
                && Math.abs(part.rotationAxis().z()) <= 1.0e-6;
        if (!canonicalAxis) {
            throw invalid(path + ".rotationAxis", "schemaVersion 1 requires [1, 0, 0]; per-part "
                    + "editable rotation axes require a new schema version");
        }
        if (!"XYZ".equals(part.rotationOrder())) {
            throw invalid(path + ".rotationOrder", "schemaVersion 1 requires 'XYZ'; editable rotation "
                    + "orders require a new schema version");
        }
        String expectedPivotRef;
        String expectedDriver;
        switch (key) {
            case "base" -> {
                expectedPivotRef = "mount";
                expectedDriver = "fixedZero";
            }
            case "large_arm" -> {
                expectedPivotRef = "largeArmPivot";
                expectedDriver = "negativeLargeArmAngle";
            }
            case "pull_rod" -> {
                expectedPivotRef = "pullRodPivot";
                expectedDriver = "negativePullRodAngle";
            }
            case "small_arm" -> {
                expectedPivotRef = "pullRodTip";
                expectedDriver = "negativeConnectingRodAngle";
            }
            case "bow_head" -> {
                expectedPivotRef = "bowHeadPivot";
                expectedDriver = "fixedZero";
            }
            default -> throw new IllegalArgumentException("Unknown part key: " + key);
        }
        if (!expectedPivotRef.equals(part.pivotRef())) {
            throw invalid(path + ".pivotRef", "schemaVersion 1 requires '" + expectedPivotRef
                    + "'; editable per-part pivots require a new schema version");
        }
        if (!expectedDriver.equals(part.rotationDriver())) {
            throw invalid(path + ".rotationDriver", "schemaVersion 1 requires '" + expectedDriver
                    + "'; editable per-part rotation drivers require a new schema version");
        }
    }

    private static void requireModelId(String path, String value) {
        if (value == null) {
            throw invalid(path, "is required");
        }
        if (!RESOURCE_ID.matcher(value).matches()) {
            throw invalid(path, "must match " + RESOURCE_ID + ", got '" + value + "'");
        }
    }

    private static void requireExact(String path, String value, String expected) {
        if (value == null) {
            throw invalid(path, "is required");
        }
        if (!expected.equals(value)) {
            throw invalid(path, "must be '" + expected + "', got '" + value + "'");
        }
    }

    private static void requireText(String path, String value) {
        if (value == null || value.isBlank()) {
            throw invalid(path, "must be a non-blank string");
        }
    }

    private static void requireVec3(String path, Vec3 value) {
        if (value == null) {
            throw invalid(path, "is required");
        }
        requireFinite(path + ".x", value.x());
        requireFinite(path + ".y", value.y());
        requireFinite(path + ".z", value.z());
    }

    private static void requireFinite(String path, double value) {
        if (!Double.isFinite(value)) {
            throw invalid(path, "must be finite, got " + value);
        }
    }

    private static void requirePositive(String path, double value) {
        requireFinite(path, value);
        if (!(value > 0.0)) {
            throw invalid(path, "invalid length: must be > 0, got " + value);
        }
    }

    private static <T> T require(T value, String path, String message) {
        if (value == null) {
            throw invalid(path, message);
        }
        return value;
    }

    private static PantographConfigException invalid(String path, String message) {
        return new PantographConfigException(path + ": " + message);
    }

    /** Carries the record components for validation without re-entering the canonical constructor. */
    private record RawConfig(
            int schemaVersion,
            String modelId,
            CoordinateSystem coordinateSystem,
            Parts parts,
            Joints joints,
            LinkLengths linkLengths,
            BowContact bowContact,
            Limits limits,
            PantographMotion motion) {
    }

    public record CoordinateSystem(
            String origin,
            String xAxis,
            String yAxis,
            String zAxis,
            String handedness,
            String lengthUnit,
            String angleUnit,
            String speedUnit,
            String accelerationUnit,
            String timeUnit) {
    }

    public record Part(
            String modelId,
            Vec3 rotationAxis,
            String rotationOrder,
            String pivotRef,
            String rotationDriver) {
    }

    public record Parts(Part base, Part large_arm, Part pull_rod, Part small_arm, Part bow_head) {
    }

    public record Joints(Vec3 basePivot, Vec3 pullRodPivot, Vec3 largeArmPivot) {
    }

    /** Full lateral widths and centre spacing of the two carbon strips, in blocks. */
    public record BowContact(
            double slidingPlateWidth,
            double bowAngleWidth,
            double stripSpacing,
            Vec3 bowHeadOffset,
            double contactTolerance,
            double detachTolerance) {
    }

    public record Limits(
            double minHeight,
            double maxHeight,
            double pullRodAngleMin,
            double pullRodAngleMax) {
    }
}
