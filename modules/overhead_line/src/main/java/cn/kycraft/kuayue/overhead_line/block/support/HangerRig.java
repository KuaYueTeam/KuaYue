package cn.kycraft.kuayue.overhead_line.block.support;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Model-space articulation for the four OBJ hangers. All OBJ groups have identity bind poses and
 * are siblings, so the returned matrices are complete local deltas, ready for skeleton.transform.
 * No client model, resource manager, level or root/world transform is needed by this calculation.
 * Lift belongs exclusively to OverheadModelPose and is deliberately ignored here.
 */
public final class HangerRig {
    private static final Map<ResourceLocation, HangerRig> MODELS = Map.of(
            model("a1"), new HangerRig(true, 0, -2.146875, partsA1()),
            model("a2"), new HangerRig(true, 0.015625, -0.915625, partsA2()),
            model("c"), new HangerRig(false, 0, -2.146875, partsC()),
            model("c2"), new HangerRig(false, 0.046875, -0.915625, partsC2()));

    private final boolean aType;
    private final double z;
    private final double registerX;
    private final List<Part> parts;
    private final AABB bindBounds;

    private HangerRig(boolean aType, double z, double registerX, List<Part> parts) {
        this.aType = aType;
        this.z = z;
        this.registerX = registerX;
        this.parts = List.copyOf(parts);
        AABB bounds = null;
        for (Part part : parts) bounds = bounds == null ? part.bounds : bounds.minmax(part.bounds);
        this.bindBounds = bounds;
    }

    /** Only the exact kuayue model IDs are supported; other models retain their existing poses. */
    public static @Nullable HangerRig forModel(ResourceLocation model) {
        return model == null ? null : MODELS.get(model);
    }

    /**
     * Every invocation returns the same set of group names for this rig, including neutral edits.
     * Matrices are newly allocated and may be passed directly to Next's Transform.set(Matrix4f).
     * Positive Z is the model's right-handed Rz, composed before the existing model/world pose.
     */
    public Map<String, Matrix4f> transforms(HangerAdjustment adjustment) {
        Objects.requireNonNull(adjustment, "adjustment");
        Map<String, Matrix4f> result = new LinkedHashMap<>();
        // Avoid rotate/unrotate round-off, including for a lift-only change.
        if (adjustment.lengthScale() == 1 && adjustment.zDegrees() == 0) {
            for (Part part : parts) result.put(part.name, new Matrix4f());
        } else {
            Frames frames = frames(adjustment);
            for (Part part : parts) result.put(part.name, frames.forPart(part));
        }
        return Map.copyOf(result);
    }

    /**
     * Apply exactly the rigid matrix used by the corresponding visible OBJ marker. Bind origins
     * are already in OBJ/model blocks (the anchors sidecar's pixel conversion happens upstream).
     * Unknown names are unchanged. This never manufactures an anchor absent from the sidecar.
     */
    public Vec3 anchor(String boneName, Vec3 bindOrigin, HangerAdjustment adjustment) {
        Objects.requireNonNull(bindOrigin, "bindOrigin");
        Objects.requireNonNull(adjustment, "adjustment");
        String marker = switch (boneName == null ? "" : boneName) {
            case "overheadlinewirepoint" -> aType ? "hanger_messenger" : null;
            case "contactwirepoint" -> aType ? "hanger_wire" : null;
            case "electronicwire" -> "hanger_wire";
            default -> null;
        };
        if (marker == null || adjustment.lengthScale() == 1 && adjustment.zDegrees() == 0) return bindOrigin;
        Matrix4f matrix = transforms(adjustment).get(marker);
        return matrix == null ? bindOrigin : apply(matrix, bindOrigin);
    }

    /** Original OBJ bounds, in model blocks; no lift, registry offset, facing or world position. */
    public AABB bounds() {
        return bindBounds;
    }

    /** Encloses the articulated part bounds, before the caller applies OverheadModelPose. */
    public AABB bounds(HangerAdjustment adjustment) {
        Objects.requireNonNull(adjustment, "adjustment");
        if (adjustment.lengthScale() == 1 && adjustment.zDegrees() == 0) return bindBounds;
        Map<String, Matrix4f> transforms = transforms(adjustment);
        AABB result = null;
        for (Part part : parts) {
            AABB bounds = transformBounds(part.bounds, transforms.get(part.name));
            result = result == null ? bounds : result.minmax(bounds);
        }
        return result;
    }

    private Frames frames(HangerAdjustment adjustment) {
        double scale = adjustment.lengthScale();
        double angle = Math.toRadians(adjustment.zDegrees());
        // Fixed-seat centres measured from the +X end caps. Both seats stay in the fixed groups.
        Vec3 primaryPivot = point(0.446875, aType ? 1.078125 : 0.078125);
        Vec3 secondaryPivot = point(0.446875, aType ? 0.078125 : 1.1875);
        Matrix4f primaryRotation = rotateAround(primaryPivot, angle);
        // Metal/insulator seam x=0, not the outside of the fixed cap. Insulators remain rigid.
        Matrix4f primaryRod = new Matrix4f(primaryRotation).scale((float) scale, 1, 1);
        double primaryJointX = aType ? -1.65625 : -2.34375;
        Matrix4f primaryJoint = primaryRigid(primaryRotation, scale, primaryJointX);

        // Exact face centres of the contiguous diagonal metal rods in the source OBJ.
        Vec3 diagonalStart = aType ? point(-0.06252306680682612, 0.2754098291672367)
                : point(-0.08214723149622578, 1.002498708358839);
        Vec3 diagonalEnd = aType ? point(-1.679312248701578, 0.9451058358061437)
                : point(-2.328599903062538, 0.1848568032209123);
        Vec3 newDiagonalEnd = apply(primaryJoint, diagonalEnd);
        Linkage diagonal = linkage(secondaryPivot, diagonalStart, diagonalEnd, newDiagonalEnd);

        Matrix4f carrier = new Matrix4f();
        Matrix4f carrierRod = new Matrix4f();
        Matrix4f register;
        Matrix4f brace = new Matrix4f();
        Matrix4f dropper = new Matrix4f();
        if (aType) {
            Vec3 carrierRoot = point(-0.571875, 0.375);
            carrier = rigidOn(diagonal.rod, diagonal.angle, carrierRoot);
            carrierRod = new Matrix4f(carrier)
                    .translate((float) carrierRoot.x, (float) carrierRoot.y, (float) carrierRoot.z)
                    .scale((float) scale, 1, 1)
                    .translate((float) -carrierRoot.x, (float) -carrierRoot.y, (float) -carrierRoot.z);
            register = new Matrix4f(carrier).translate((float) ((scale - 1) * (registerX - carrierRoot.x)), 0, 0);

            // Short brace joins the top-beam clamp to the diagonal; thickness stays unchanged.
            Vec3 braceTop = point(-0.1430311117973746, 0.9548101978319879);
            Vec3 braceBottom = point(-0.3355687137060604, 0.4899833080372467);
            brace = segment(braceBottom, braceTop, apply(diagonal.rod, braceBottom),
                    apply(primaryRigid(primaryRotation, scale, -0.15625), braceTop));
            // The thin dropper links the top marker clamp to the lower horizontal member.
            Vec3 dropperTop = point(-1.6020515555378218, 0.9035800025356172);
            Vec3 dropperBottom = point(-1.8185068719693257, 0.3810106419589205);
            Vec3 newBottom = apply(new Matrix4f(carrier)
                    .translate((float) ((scale - 1) * (dropperBottom.x - carrierRoot.x)), 0, 0), dropperBottom);
            dropper = segment(dropperBottom, dropperTop, newBottom, apply(primaryJoint, dropperTop));
        } else {
            register = primaryRigid(primaryRotation, scale, registerX);
        }
        // The registration arm and its marker are rigid; its return link must still meet the
        // other beam station after extension. A2/C2 mirror this small linkage in the bind mesh.
        boolean reversedRegister = registerX > -1;
        Vec3 linkRoot = point(reversedRegister ? -2.2500579602419206 : -0.8124420397580795,
                aType ? 0.3631210306586815 : 0.06624603065868148);
        Vec3 linkTip = point(reversedRegister ? -1.757506011839521 : -1.304993988160479,
                aType ? 0.07874603065868149 : -0.2181289693413185);
        Matrix4f registerLink = segment(linkRoot, linkTip,
                apply(aType ? carrierRod : primaryRod, linkRoot), apply(register, linkTip));
        return new Frames(scale, primaryRotation, primaryRod, diagonal.mount, diagonal.rod,
                carrier, carrierRod, register, registerLink, brace, dropper);
    }

    /** Move a rigid attachment by its beam station; only the beam itself receives scale. */
    private static Matrix4f primaryRigid(Matrix4f rotation, double scale, double stationX) {
        return new Matrix4f(rotation).translate((float) ((scale - 1) * stationX), 0, 0);
    }

    /**
     * A rigid insulator pivots on the fixed seat. Its attached metal rod changes only length.
     * Keep the original small perpendicular offset of the rod axis from the cap centre, solving
     * the new length and rotation so the free rod end lands exactly on the moving primary joint.
     */
    private static Linkage linkage(Vec3 pivot, Vec3 start, Vec3 end, Vec3 newEnd) {
        Vec3 axis = end.subtract(start);
        double length = Math.hypot(axis.x, axis.y);
        double ux = axis.x / length, uy = axis.y / length;
        Vec3 offset = start.subtract(pivot);
        double along = offset.x * ux + offset.y * uy;
        double perpendicular = -offset.x * uy + offset.y * ux;
        Vec3 target = newEnd.subtract(pivot);
        double endAlong = Math.sqrt(Math.max(0, target.x * target.x + target.y * target.y
                - perpendicular * perpendicular));
        double nativeAngle = Math.atan2(uy * endAlong + ux * perpendicular,
                ux * endAlong - uy * perpendicular);
        double difference = Math.atan2(target.y, target.x) - nativeAngle;
        double angle = Math.atan2(Math.sin(difference), Math.cos(difference));
        Matrix4f mount = rotateAround(pivot, angle);
        Vec3 newStart = apply(mount, start);
        Matrix4f rod = axial(start, newStart, Math.atan2(uy, ux), angle, (endAlong - along) / length);
        return new Linkage(mount, rod, angle);
    }

    /** A rod between two independently moving joints: stretch only along its native axis. */
    private static Matrix4f segment(Vec3 start, Vec3 end, Vec3 newStart, Vec3 newEnd) {
        Vec3 oldAxis = end.subtract(start), newAxis = newEnd.subtract(newStart);
        double oldAngle = Math.atan2(oldAxis.y, oldAxis.x);
        double newAngle = Math.atan2(newAxis.y, newAxis.x);
        return axial(start, newStart, oldAngle, newAngle - oldAngle,
                Math.hypot(newAxis.x, newAxis.y) / Math.hypot(oldAxis.x, oldAxis.y));
    }

    private static Matrix4f axial(Vec3 start, Vec3 newStart, double axisAngle, double rotation, double scale) {
        return new Matrix4f().translation((float) newStart.x, (float) newStart.y, (float) newStart.z)
                .rotateZ((float) (axisAngle + rotation)).scale((float) scale, 1, 1)
                .rotateZ((float) -axisAngle)
                .translate((float) -start.x, (float) -start.y, (float) -start.z);
    }

    /** The attachment follows a stretched rod station but keeps its own dimensions. */
    private static Matrix4f rigidOn(Matrix4f rod, double rotation, Vec3 station) {
        Vec3 target = apply(rod, station);
        return new Matrix4f().translation((float) target.x, (float) target.y, (float) target.z)
                .rotateZ((float) rotation).translate((float) -station.x, (float) -station.y, (float) -station.z);
    }

    private static Matrix4f rotateAround(Vec3 pivot, double angle) {
        return new Matrix4f().translation((float) pivot.x, (float) pivot.y, (float) pivot.z)
                .rotateZ((float) angle).translate((float) -pivot.x, (float) -pivot.y, (float) -pivot.z);
    }

    private static Vec3 apply(Matrix4f matrix, Vec3 point) {
        Vector3f result = matrix.transformPosition((float) point.x, (float) point.y, (float) point.z, new Vector3f());
        return new Vec3(result.x, result.y, result.z);
    }

    private static AABB transformBounds(AABB bounds, Matrix4f transform) {
        double minX = Double.POSITIVE_INFINITY, minY = minX, minZ = minX;
        double maxX = Double.NEGATIVE_INFINITY, maxY = maxX, maxZ = maxX;
        Vector3f corner = new Vector3f();
        for (int i = 0; i < 8; i++) {
            transform.transformPosition((float) ((i & 1) == 0 ? bounds.minX : bounds.maxX),
                    (float) ((i & 2) == 0 ? bounds.minY : bounds.maxY),
                    (float) ((i & 4) == 0 ? bounds.minZ : bounds.maxZ), corner);
            minX = Math.min(minX, corner.x); minY = Math.min(minY, corner.y); minZ = Math.min(minZ, corner.z);
            maxX = Math.max(maxX, corner.x); maxY = Math.max(maxY, corner.y); maxZ = Math.max(maxZ, corner.z);
        }
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
    }

    private Vec3 point(double x, double y) {
        return new Vec3(x, y, z);
    }

    private static ResourceLocation model(String variant) {
        return ResourceLocation.fromNamespaceAndPath("kuayue",
                "models/block/overhead_line/overhead_line_grid_" + variant + ".geo.obj");
    }

    private record Linkage(Matrix4f mount, Matrix4f rod, double angle) {}
    private record Part(String name, Motion motion, double stationX, AABB bounds) {}
    private enum Motion {
        FIXED, PRIMARY_ROD, PRIMARY_MOUNT, PRIMARY_RIGID, SECONDARY_ROD, SECONDARY_MOUNT, SECONDARY_RIGID,
        CARRIER_ROD, CARRIER_RIGID, REGISTER, REGISTER_LINK, BRACE, DROPPER
    }

    private record Frames(double scale, Matrix4f primaryRotation, Matrix4f primaryRod,
                          Matrix4f secondaryMount, Matrix4f secondaryRod, Matrix4f carrier,
                          Matrix4f carrierRod, Matrix4f register, Matrix4f registerLink,
                          Matrix4f brace, Matrix4f dropper) {
        private Matrix4f forPart(Part part) {
            return switch (part.motion) {
                case FIXED -> new Matrix4f();
                case PRIMARY_ROD -> new Matrix4f(primaryRod);
                case PRIMARY_MOUNT -> new Matrix4f(primaryRotation);
                case PRIMARY_RIGID -> primaryRigid(primaryRotation, scale, part.stationX);
                case SECONDARY_ROD -> new Matrix4f(secondaryRod);
                case SECONDARY_MOUNT -> new Matrix4f(secondaryMount);
                case SECONDARY_RIGID -> rigidOn(secondaryRod,
                        Math.atan2(secondaryMount.m01(), secondaryMount.m00()), part.bounds.getCenter());
                case CARRIER_ROD -> new Matrix4f(carrierRod);
                case CARRIER_RIGID -> new Matrix4f(carrier)
                        .translate((float) ((scale - 1) * (part.stationX + 0.571875)), 0, 0);
                case REGISTER -> new Matrix4f(register);
                case REGISTER_LINK -> new Matrix4f(registerLink);
                case BRACE -> new Matrix4f(brace);
                case DROPPER -> new Matrix4f(dropper);
            };
        }
    }

    private static Part part(String name, Motion motion, double stationX,
                             double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        return new Part(name, motion, stationX, new AABB(minX, minY, minZ, maxX, maxY, maxZ));
    }

    // Geometry tables are the unchanged source OBJ object bounds, in their original object order.
    // Each object gets a distinct g name because Next creates a bone for every g declaration.
    private static List<Part> partsA1() {
        return List.of(
                part("hanger_messenger", Motion.PRIMARY_RIGID, -1.65625,
                        -1.721875, 0.875, -0.0625, -1.596875, 1, 0.0625),
                part("hanger_wire", Motion.REGISTER, 0,
                        -1.3125, 0, -0.0625, -1.1875, 0.125, 0.0625),
                part("hanger_upper_arm", Motion.PRIMARY_ROD, 0,
                        -1.9375, 1.015625, -0.0625, 0, 1.140625, 0.0625),
                part("hanger_upper_outer_clip", Motion.PRIMARY_RIGID, -1.65625,
                        -1.69375, 0.91875, 0, -1.61875, 1.140625, 0),
                part("hanger_upper_inner_clip", Motion.PRIMARY_RIGID, -0.15625,
                        -0.19375, 0.91875, 0, -0.11875, 1.140625, 0),
                part("hanger_register_clip", Motion.REGISTER, 0,
                        -2.23125, 0.16875, 0, -2.103125, 0.359375, 0),
                part("hanger_carrier_inner_clip", Motion.CARRIER_RIGID, -0.325,
                        -0.3625, 0.35625, 0, -0.2875, 0.515625, 0),
                part("hanger_carrier_joint_clip", Motion.CARRIER_RIGID, -0.575,
                        -0.64014056848577, 0.33546522103932, 0, -0.50985943151423, 0.51140977896068, 0),
                part("hanger_carrier_arm_0", Motion.CARRIER_ROD, 0,
                        -1.034375, 0.328125, -0.025, -0.571875, 0.421875, 0.025),
                part("hanger_carrier_arm_1", Motion.CARRIER_ROD, 0,
                        -2.471875, 0.328125, -0.025, -1.759375, 0.421875, 0.025),
                part("hanger_carrier_collar", Motion.CARRIER_RIGID, -1.709375,
                        -1.759375, 0.328125, -0.025, -1.659375, 0.421875, 0.025),
                part("hanger_carrier_sleeve", Motion.CARRIER_ROD, 0,
                        -1.659375, 0.328125, -0.025, -1.346875, 0.421875, 0.025),
                part("hanger_carrier_ring_0", Motion.CARRIER_RIGID, -1.315625,
                        -1.346875, 0.328125, -0.025, -1.284375, 0.421875, 0.025),
                part("hanger_carrier_ring_1", Motion.CARRIER_RIGID, -1.253125,
                        -1.284375, 0.328125, -0.025, -1.221875, 0.421875, 0.025),
                part("hanger_carrier_spacer", Motion.CARRIER_ROD, 0,
                        -1.221875, 0.328125, -0.025, -1.034375, 0.421875, 0.025),
                part("hanger_diagonal_arm_0", Motion.SECONDARY_ROD, 0,
                        -0.65788606051849, 0.30385611964922, -0.046875, -0.21781219326058, 0.55789382748188, 0.046875),
                part("hanger_diagonal_arm_1", Motion.SECONDARY_ROD, 0,
                        -0.25368876504481, 0.23210297608077, -0.046875, -0.044584780914713, 0.39046982582216, 0.046875),
                part("hanger_diagonal_arm_2", Motion.SECONDARY_ROD, 0,
                        -1.6972505345937, 0.6626218374915, -0.046875, -1.0839492549899, 0.98841268889261, 0.046875),
                part("hanger_diagonal_ring", Motion.SECONDARY_RIGID, 0,
                        -1.0043408852102, 0.59086869392304, -0.046875, -0.91072184264404, 0.70140011461879, 0.046875),
                part("hanger_diagonal_sleeve", Motion.SECONDARY_ROD, 0,
                        -0.94659841442827, 0.47128012130895, -0.046875, -0.62200948873427, 0.67748240009597, 0.046875),
                part("hanger_diagonal_collar", Motion.SECONDARY_RIGID, 0,
                        -1.1198258267741, 0.61478640844586, -0.046875, -0.968464313426, 0.74923554366443, 0.046875),
                part("hanger_short_brace", Motion.BRACE, 0,
                        -0.36732707263614, 0.4768285650497, -0.028125, -0.1112727528673, 0.96796494081954, 0.028125),
                part("hanger_register_arm", Motion.REGISTER, 0,
                        -2.1405302191169, 0.038296391545341, -0.021875, -1.2378308141839, 0.3022415159598, 0.021875),
                part("hanger_upper_end_cap", Motion.PRIMARY_RIGID, -1.9375,
                        -2.04375, 0.984375, -0.09375, -1.9375, 1.171875, 0.09375),
                part("hanger_upper_root_cap", Motion.PRIMARY_MOUNT, 0,
                        -0.04375, 0.996875, -0.08125, 0.0625, 1.159375, 0.08125),
                part("hanger_register_joint", Motion.REGISTER, 0,
                        -2.2, 0.309375, -0.04375, -2.09375, 0.434375, 0.04375),
                part("hanger_fixed_upper", Motion.FIXED, 0,
                        0.39375, 0.996875, -0.08125, 0.5, 1.159375, 0.08125),
                part("hanger_fixed_lower", Motion.FIXED, 0,
                        0.39375, -0.003125, -0.08125, 0.5, 0.159375, 0.08125),
                part("hanger_diagonal_root_cap", Motion.SECONDARY_MOUNT, 0,
                        -0.13452102845699, 0.17971182746639, -0.08125, 0.025827229631666, 0.37050236618827, 0.08125),
                part("hanger_register_link", Motion.REGISTER_LINK, 0,
                        -1.3206189881605, 0.051682736790418, 0, -0.79681703975808, 0.39018432452695, 0),
                part("hanger_dropper", Motion.DROPPER, 0,
                        -1.8401602985126, 0.37204149901286, -0.0015625, -1.5803981289946, 0.91254914548167, -0.0015625),
                part("hanger_upper_insulator_core", Motion.PRIMARY_MOUNT, 0,
                        0, 1.046875, -0.03125, 0.375, 1.109375, 0.03125),
                part("hanger_upper_insulator", Motion.PRIMARY_MOUNT, 0,
                        -0.03125, 1.0207175, -0.0624775, 0.375, 1.1457175, 0.0625225),
                part("hanger_lower_insulator_core", Motion.SECONDARY_MOUNT, 0,
                        -0.036948530798333, 0.040227404389671, -0.03125, 0.43447333228464, 0.28333216272347, 0.03125),
                part("hanger_lower_insulator", Motion.SECONDARY_MOUNT, 0,
                        -0.075829808071401, 0.010081596887303, -0.0624775, 0.46281662262086, 0.32886711189517, 0.0625225));
    }

    private static List<Part> partsA2() {
        return List.of(
                part("hanger_wire", Motion.REGISTER, 0,
                        -1.875, 0, -0.0625, -1.75, 0.125, 0.0625),
                part("hanger_messenger", Motion.PRIMARY_RIGID, -1.65625,
                        -1.75, 0.875, -0.0625, -1.625, 1, 0.0625),
                part("hanger_upper_arm", Motion.PRIMARY_ROD, 0,
                        -1.9375, 1.015625, -0.046875, 0, 1.140625, 0.078125),
                part("hanger_upper_outer_clip", Motion.PRIMARY_RIGID, -1.65625,
                        -1.69375, 0.91875, 0.015625, -1.61875, 1.140625, 0.015625),
                part("hanger_upper_inner_clip", Motion.PRIMARY_RIGID, -0.15625,
                        -0.19375, 0.91875, 0.015625, -0.11875, 1.140625, 0.015625),
                part("hanger_register_clip", Motion.REGISTER, 0,
                        -0.959375, 0.16875, 0.015625, -0.83125, 0.359375, 0.015625),
                part("hanger_carrier_inner_clip", Motion.CARRIER_RIGID, -0.325,
                        -0.3625, 0.35625, 0.015625, -0.2875, 0.515625, 0.015625),
                part("hanger_carrier_joint_clip", Motion.CARRIER_RIGID, -0.575,
                        -0.64014056848577, 0.33546522103932, 0.015625, -0.50985943151423, 0.51140977896068, 0.015625),
                part("hanger_carrier_arm_0", Motion.CARRIER_ROD, 0,
                        -1.034375, 0.328125, -0.009375, -0.571875, 0.421875, 0.040625),
                part("hanger_carrier_arm_1", Motion.CARRIER_ROD, 0,
                        -2.471875, 0.328125, -0.009375, -1.759375, 0.421875, 0.040625),
                part("hanger_carrier_collar", Motion.CARRIER_RIGID, -1.709375,
                        -1.759375, 0.328125, -0.009375, -1.659375, 0.421875, 0.040625),
                part("hanger_carrier_sleeve", Motion.CARRIER_ROD, 0,
                        -1.659375, 0.328125, -0.009375, -1.346875, 0.421875, 0.040625),
                part("hanger_carrier_ring_0", Motion.CARRIER_RIGID, -1.315625,
                        -1.346875, 0.328125, -0.009375, -1.284375, 0.421875, 0.040625),
                part("hanger_carrier_ring_1", Motion.CARRIER_RIGID, -1.253125,
                        -1.284375, 0.328125, -0.009375, -1.221875, 0.421875, 0.040625),
                part("hanger_carrier_spacer", Motion.CARRIER_ROD, 0,
                        -1.221875, 0.328125, -0.009375, -1.034375, 0.421875, 0.040625),
                part("hanger_diagonal_arm_0", Motion.SECONDARY_ROD, 0,
                        -0.65788606051849, 0.30385611964922, -0.03125, -0.21781219326058, 0.55789382748188, 0.0625),
                part("hanger_diagonal_arm_1", Motion.SECONDARY_ROD, 0,
                        -0.25368876504481, 0.23210297608077, -0.03125, -0.044584780914713, 0.39046982582216, 0.0625),
                part("hanger_diagonal_arm_2", Motion.SECONDARY_ROD, 0,
                        -1.6972505345937, 0.6626218374915, -0.03125, -1.0839492549899, 0.98841268889261, 0.0625),
                part("hanger_diagonal_ring", Motion.SECONDARY_RIGID, 0,
                        -1.0043408852102, 0.59086869392304, -0.03125, -0.91072184264404, 0.70140011461879, 0.0625),
                part("hanger_diagonal_sleeve", Motion.SECONDARY_ROD, 0,
                        -0.94659841442827, 0.47128012130895, -0.03125, -0.62200948873427, 0.67748240009597, 0.0625),
                part("hanger_diagonal_collar", Motion.SECONDARY_RIGID, 0,
                        -1.1198258267741, 0.61478640844586, -0.03125, -0.968464313426, 0.74923554366443, 0.0625),
                part("hanger_short_brace", Motion.BRACE, 0,
                        -0.36732707263614, 0.4768285650497, -0.0125, -0.1112727528673, 0.96796494081954, 0.04375),
                part("hanger_register_arm", Motion.REGISTER, 0,
                        -1.8246691561861, 0.038296120995823, -0.00625, -0.92196975125313, 0.30224124541028, 0.0375),
                part("hanger_upper_end_cap", Motion.PRIMARY_RIGID, -1.9375,
                        -2.04375, 0.984375, -0.078125, -1.9375, 1.171875, 0.109375),
                part("hanger_upper_root_cap", Motion.PRIMARY_MOUNT, 0,
                        -0.04375, 0.996875, -0.065625, 0.0625, 1.159375, 0.096875),
                part("hanger_register_joint", Motion.REGISTER, 0,
                        -0.96875, 0.309375, -0.028125, -0.8625, 0.434375, 0.059375),
                part("hanger_fixed_upper", Motion.FIXED, 0,
                        0.39375, 0.996875, -0.065625, 0.5, 1.159375, 0.096875),
                part("hanger_fixed_lower", Motion.FIXED, 0,
                        0.39375, -0.003125, -0.065625, 0.5, 0.159375, 0.096875),
                part("hanger_diagonal_root_cap", Motion.SECONDARY_MOUNT, 0,
                        -0.13452102845699, 0.17971182746639, -0.065625, 0.025827229631666, 0.37050236618827, 0.096875),
                part("hanger_register_link", Motion.REGISTER_LINK, 0,
                        -2.2656829602419, 0.051682736790418, 0.015625, -1.7418810118395, 0.39018432452695, 0.015625),
                part("hanger_dropper", Motion.DROPPER, 0,
                        -1.8401602985126, 0.37204149901286, 0.0140625, -1.5803981289946, 0.91254914548167, 0.0140625),
                part("hanger_upper_insulator_core", Motion.PRIMARY_MOUNT, 0,
                        0.0625, 1.046875, -0.015625, 0.4375, 1.109375, 0.046875),
                part("hanger_upper_insulator", Motion.PRIMARY_MOUNT, 0,
                        0.03125, 1.0207175, -0.0468525, 0.4375, 1.1457175, 0.0781475),
                part("hanger_lower_insulator_core", Motion.SECONDARY_MOUNT, 0,
                        -0.036948530798333, 0.040227404389671, -0.015625, 0.43447333228464, 0.28333216272347, 0.046875),
                part("hanger_lower_insulator", Motion.SECONDARY_MOUNT, 0,
                        -0.075829808071401, 0.010081596887303, -0.0468525, 0.46281662262086, 0.32886711189517, 0.0781475));
    }

    private static List<Part> partsC() {
        return List.of(
                part("hanger_outer_clip", Motion.PRIMARY_RIGID, -2.34375,
                        -2.38125, 0.121875, 0, -2.30625, 0.21875, 0),
                part("hanger_diagonal_clip", Motion.SECONDARY_MOUNT, 0,
                        -0.14511646664947, 0.93395615435091, 0, -0.017744103782484, 1.0669316966941, 0),
                part("hanger_main_arm", Motion.PRIMARY_ROD, 0,
                        -2.5625, 0.0171875, -0.03125, 0, 0.1421875, 0.03125),
                part("hanger_diagonal_arm", Motion.SECONDARY_ROD, 0,
                        -2.3392880325415, 0.15549140882135, -0.015625, -0.071459102017299, 1.0318641027584, 0.015625),
                part("hanger_register_link", Motion.REGISTER_LINK, 0,
                        -1.3206189881605, -0.24519226320958, 0, -0.79681703975808, 0.093309324526945, 0),
                part("hanger_register_arm", Motion.REGISTER, 0,
                        -2.1405302191169, -0.25857860845466, -0.021875, -1.2378308141839, 0.0053665159597986, 0.021875),
                part("hanger_register_clip", Motion.REGISTER, 0,
                        -2.23125, -0.128125, 0, -2.103125, 0.0625, 0),
                part("hanger_register_joint", Motion.REGISTER, 0,
                        -2.2, 0.0125, -0.04375, -2.09375, 0.1375, 0.04375),
                part("hanger_lower_insulator", Motion.PRIMARY_MOUNT, 0,
                        0.03125, 0.0207175, -0.0624775, 0.4375, 0.1457175, 0.0625225),
                part("hanger_fixed_lower", Motion.FIXED, 0,
                        0.39375, -0.003125, -0.08125, 0.5, 0.159375, 0.08125),
                part("hanger_lower_root_cap", Motion.PRIMARY_MOUNT, 0,
                        -0.04375, -0.003125, -0.08125, 0.0625, 0.159375, 0.08125),
                part("hanger_upper_insulator", Motion.SECONDARY_MOUNT, 0,
                        0.025667532125917, 0.98692689253312, -0.0624775, 0.4501701772359, 1.2433341533574, 0.0625225),
                part("hanger_fixed_upper", Motion.FIXED, 0,
                        0.39375, 1.10625, -0.08125, 0.5, 1.26875, 0.08125),
                part("hanger_upper_root_cap", Motion.SECONDARY_MOUNT, 0,
                        -0.064286816068629, 0.94480368543056, -0.08125, 0.091133798180295, 1.1338433765366, 0.08125),
                part("hanger_wire", Motion.REGISTER, 0,
                        -1.3125, -0.3125, -0.0625, -1.1875, -0.1875, 0.0625));
    }

    private static List<Part> partsC2() {
        return List.of(
                part("hanger_outer_clip", Motion.PRIMARY_RIGID, -2.34375,
                        -2.38125, 0.121875, 0.046875, -2.30625, 0.21875, 0.046875),
                part("hanger_diagonal_clip", Motion.SECONDARY_MOUNT, 0,
                        -0.14511646664947, 0.93395615435091, 0.046875, -0.017744103782484, 1.0669316966941, 0.046875),
                part("hanger_main_arm", Motion.PRIMARY_ROD, 0,
                        -2.5625, 0.0171875, 0.015625, 0, 0.1421875, 0.078125),
                part("hanger_diagonal_arm", Motion.SECONDARY_ROD, 0,
                        -2.3392880325415, 0.15549140882135, 0.03125, -0.071459102017299, 1.0318641027584, 0.0625),
                part("hanger_register_link", Motion.REGISTER_LINK, 0,
                        -2.2656829602419, -0.24519226320958, 0.046875, -1.7418810118395, 0.093309324526945, 0.046875),
                part("hanger_register_arm", Motion.REGISTER, 0,
                        -1.8246691858161, -0.25857860845466, 0.025, -0.92196978088312, 0.0053665159597986, 0.06875),
                part("hanger_register_clip", Motion.REGISTER, 0,
                        -0.959375, -0.128125, 0.046875, -0.83125, 0.0625, 0.046875),
                part("hanger_register_joint", Motion.REGISTER, 0,
                        -0.96875, 0.0125, 0.003125, -0.8625, 0.1375, 0.090625),
                part("hanger_lower_insulator", Motion.PRIMARY_MOUNT, 0,
                        0.03125, 0.0207175, -0.0156025, 0.4375, 0.1457175, 0.1093975),
                part("hanger_fixed_lower", Motion.FIXED, 0,
                        0.39375, -0.003125, -0.034375, 0.5, 0.159375, 0.128125),
                part("hanger_lower_root_cap", Motion.PRIMARY_MOUNT, 0,
                        -0.04375, -0.003125, -0.034375, 0.0625, 0.159375, 0.128125),
                part("hanger_upper_insulator", Motion.SECONDARY_MOUNT, 0,
                        0.025667532125917, 0.98692689253312, -0.0156025, 0.4501701772359, 1.2433341533574, 0.1093975),
                part("hanger_fixed_upper", Motion.FIXED, 0,
                        0.39375, 1.10625, -0.034375, 0.5, 1.26875, 0.128125),
                part("hanger_upper_root_cap", Motion.SECONDARY_MOUNT, 0,
                        -0.064286816068629, 0.94480368543056, -0.034375, 0.091133798180295, 1.1338433765366, 0.128125),
                part("hanger_wire", Motion.REGISTER, 0,
                        -1.875, -0.3125, -0.0625, -1.75, -0.1875, 0.0625));
    }
}
