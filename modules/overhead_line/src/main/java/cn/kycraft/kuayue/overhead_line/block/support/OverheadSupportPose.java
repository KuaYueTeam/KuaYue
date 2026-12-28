package cn.kycraft.kuayue.overhead_line.block.support;

import cn.kycraft.lattice.rendering.models.mc.typo.bbmodel.KsgBbModelLoader;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** GPU-free local IK and placement shared by preview, world rendering and both sides' wire lookup. */
public final class OverheadSupportPose {
    private static final Map<OverheadSupportType, Model> GEOMETRY = new EnumMap<>(OverheadSupportType.class);
    private record Key(OverheadSupportType type, OverheadSupportAdjustment adjustment) {}
    private record Goals(Vec3 messenger, Vec3 contact) {}
    private record ArmBone(int arm, String base) {}
    private static final Map<Key, Goals> GOALS = new LinkedHashMap<>(32, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Key, Goals> eldest) { return size() > 256; }
    };
    /** Shared authored model scale from the 1.0 overhead-line supports (base feet included). */
    public static final float MODEL_SCALE = 1.3f;
    /** Blockbench root group {@code group} origin [7, 0, 0] px; scaling stays on the base footprint. */
    public static final float MODEL_PIVOT_X = 7f / 16f;
    public static final float MODEL_PIVOT_Y = 0f;
    public static final float MODEL_PIVOT_Z = 0f;
    /** Shared model-local +X alignment of the overhead-line supports, in blocks; rotates with facing. */
    public static final float MODEL_BASE_X_OFFSET = 0.23f;
    private OverheadSupportPose() {}

    /** Uniform model scaling around the root-group pivot, before placement translation and heading. */
    public static Matrix4f modelScale() {
        return new Matrix4f()
                .translation(MODEL_PIVOT_X, MODEL_PIVOT_Y, MODEL_PIVOT_Z)
                .scale(MODEL_SCALE)
                .translate(-MODEL_PIVOT_X, -MODEL_PIVOT_Y, -MODEL_PIVOT_Z);
    }

    /** Drop cached shipped geometry and solved goals after a resource reload. */
    public static synchronized void invalidateGeometry() {
        GEOMETRY.clear();
        synchronized (GOALS) {
            GOALS.clear();
        }
    }

    /** Loads shipped geometry only: no texture atlas, Minecraft client or GPU allocation. */
    public static synchronized Model geometry(OverheadSupportType type) {
        if (type == null || type.isComposite())
            throw new IllegalArgumentException("Composite support has one geometry per arm: " + type);
        return GEOMETRY.computeIfAbsent(type, key -> {
            String path = "assets/" + key.model().getNamespace() + "/" + key.model().getPath();
            try (var stream = OverheadSupportPose.class.getClassLoader().getResourceAsStream(path)) {
                if (stream == null) throw new IllegalStateException("Missing support geometry: " + path);
                return KsgBbModelLoader.loadGeometry(key.model(), new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            } catch (IOException e) { throw new IllegalStateException("Cannot load support geometry", e); }
        });
    }

    /** Standalone canonical SOUTH-facing placement at the block origin, without the block center. */
    public static Matrix4f placement(OverheadSupportAdjustment value) {
        return placement(value, 0f);
    }

    public static Matrix4f placement(OverheadSupportAdjustment value, float lateralOffset) {
        return placement(value, lateralOffset, false);
    }

    public static Matrix4f placement(OverheadSupportAdjustment value, float lateralOffset, boolean mirrored) {
        Matrix4f local = OverheadModelLayer.rotateY(new Matrix4f(), value.rotationY())
                .translate(value.offsetX() + MODEL_BASE_X_OFFSET, value.offsetY(), value.offsetZ() + lateralOffset)
                .mul(modelScale());
        if (mirrored) local = new Matrix4f().scale(1f, 1f, -1f).mul(local);
        return OverheadModelLayer.rotateY(new Matrix4f(), -90).mul(local);
    }

    /** Block heading is the legacy state yaw; offsets and the preset base X offset are applied in the
     * model's local frame, so they follow both the block facing and the overall rotation instead of
     * fixed world axes. */
    public static Matrix4f placement(int stateYaw, OverheadSupportAdjustment value) {
        return placement(stateYaw, value, 0f);
    }

    /** Per-arm placement: the fixed lateral mount offset shares the arm's local +Z axis. */
    public static Matrix4f placement(int stateYaw, OverheadSupportAdjustment value, float lateralOffset) {
        return placement(stateYaw, value, lateralOffset, false);
    }

    /** Mirrored composite states apply the local Z reflection before the state heading. */
    public static Matrix4f placement(int stateYaw, OverheadSupportAdjustment value, float lateralOffset,
                                     boolean mirrored) {
        Matrix4f local = OverheadModelLayer.rotateY(new Matrix4f(), value.rotationY())
                .translate(value.offsetX() + MODEL_BASE_X_OFFSET, value.offsetY(), value.offsetZ() + lateralOffset)
                .mul(modelScale());
        if (mirrored) local = new Matrix4f().scale(1f, 1f, -1f).mul(local);
        return OverheadModelLayer.rotateY(new Matrix4f().translation(.5f, 0, .5f), -stateYaw).mul(local);
    }

    /** Solve at the origin, then place once; the second target inherits the solved upstream frame. */
    public static void pose(ModelInstance instance, OverheadSupportType type, OverheadSupportAdjustment value) {
        if (type.isComposite())
            throw new IllegalArgumentException("Composite support needs one pose per arm: " + type);
        var skeleton = instance.getSkeletonInstance();
        var rig = instance.getModel().getSkeleton().getIkRig();
        if (rig == null || rig.chains().size() != type.chainCount())
            throw new IllegalStateException("Incomplete support IK rig for " + type);
        skeleton.resetAll();
        skeleton.resetRoot();
        for (var chain : rig.chains()) {
            if (!skeleton.setIkEnabled(chain.id(), true)) throw new IllegalStateException("Missing chain: " + chain.id());
        }
        // Replace KEEP_LAST_VALID history with the same satisfied default on every edit.
        // A cached server solve and a reused preview/world instance must not depend on edit order.
        instance.updateImmediate();
        String primary = type.primaryGoal(), secondary = type.secondaryGoal();
        skeleton.transform(primary, new Transform().translate(new Vector3f(value.messengerX(), value.messengerY(), 0)));
        skeleton.transform(secondary, new Transform());
        instance.updateImmediate();
        var goal = instance.getModel().getSkeleton().getBoneMap().get(secondary);
        var absolute = goal == null ? null : skeleton.getAbsoluteTransforms().get(goal);
        if (absolute == null) throw new IllegalStateException("Missing " + secondary);
        var delta = new Matrix4f(absolute.transform()).invert()
                .transformDirection(new Vector3f(value.contactX(), value.contactY(), 0));
        skeleton.transform(goal, new Transform().translate(delta));
        instance.updateImmediate();
        if (skeleton.ikResults().size() != type.chainCount()) throw new IllegalStateException("IK was not evaluated");
    }

    public static Vector3f goalPosition(ModelInstance instance, String name) {
        var bone = instance.getModel().getSkeleton().getBoneMap().get(name);
        var absolute = instance.getSkeletonInstance().getAbsoluteTransforms().get(bone);
        if (absolute == null) throw new IllegalStateException("Missing goal: " + name);
        return new Vector3f(absolute.getPosition());
    }

    /** Bake the solved local corrections before scheduling a static model. Automatic render ticks
     * must not keep iterating the IK solver and move the goal targets away from the authoritative one-shot pose. */
    public static void freeze(ModelInstance instance) {
        var skeleton = instance.getSkeletonInstance();
        var local = new java.util.IdentityHashMap<cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone, Transform>();
        skeleton.getEvaluatedTransforms().forEach((bone, transform) -> local.put(bone, transform.copy()));
        for (var chain : instance.getModel().getSkeleton().getIkRig().chains()) skeleton.setIkEnabled(chain.id(), false);
        skeleton.resetAll();
        local.forEach(skeleton::transform);
        instance.updateImmediate();
    }

    public static Optional<Vec3> anchor(OverheadSupportType type, OverheadSupportAdjustment value,
                                        BlockPos pos, int stateYaw, String bone) {
        return anchor(type, value, pos, stateYaw, bone, false);
    }

    public static Optional<Vec3> anchor(OverheadSupportType type, OverheadSupportAdjustment value,
                                        BlockPos pos, int stateYaw, String bone, boolean mirrored) {
        if (type.isComposite())
            return anchor(type, OverheadSupportAdjustments.of(value), pos, stateYaw, bone, mirrored);
        return anchorArm(type, 0f, value, pos, stateYaw, bone, false);
    }

    /** Resolves a named anchor of either C/C2 hanger using that hanger's own adjustment. */
    public static Optional<Vec3> anchor(OverheadSupportType type, OverheadSupportAdjustments values,
                                        BlockPos pos, int stateYaw, String bone) {
        return anchor(type, values, pos, stateYaw, bone, false);
    }

    public static Optional<Vec3> anchor(OverheadSupportType type, OverheadSupportAdjustments values,
                                        BlockPos pos, int stateYaw, String bone, boolean mirrored) {
        if (type == null || values == null || bone == null) return Optional.empty();
        if (!type.isComposite())
            return anchorArm(type, 0f, values.arm(0), pos, stateYaw, bone, false);
        var parsed = parseArmBone(type, bone);
        if (parsed == null) return Optional.empty();
        var arm = type.arm(parsed.arm());
        return anchorArm(arm.rigType(), arm.lateralOffset(), values.arm(parsed.arm()), pos, stateYaw,
                parsed.base(), mirrored);
    }

    private static ArmBone parseArmBone(OverheadSupportType type, String bone) {
        int arm = 0;
        String base = bone;
        if (bone.endsWith(OverheadSupportType.LEFT_SUFFIX)) {
            arm = 0;
            base = bone.substring(0, bone.length() - OverheadSupportType.LEFT_SUFFIX.length());
        } else if (bone.endsWith(OverheadSupportType.RIGHT_SUFFIX)) {
            arm = 1;
            base = bone.substring(0, bone.length() - OverheadSupportType.RIGHT_SUFFIX.length());
        }
        if (arm >= type.armCount() || base.isEmpty()) return null;
        return new ArmBone(arm, base);
    }

    private static Optional<Vec3> anchorArm(OverheadSupportType rigType, float lateralOffset,
                                            OverheadSupportAdjustment value, BlockPos pos, int stateYaw,
                                            String bone, boolean mirrored) {
        if (bone == null) return Optional.empty();
        boolean primary = bone.equals("overheadlinewirepoint") || rigType.isPrimaryGoalBone(bone);
        boolean contact = !primary && (bone.equals("contactwirepoint") || bone.equals("electronicwire")
                || bone.equals("electronicwire1") || bone.equals(rigType.secondaryGoal()));
        if (!primary && !contact) return Optional.empty();
        Goals goals;
        synchronized (GOALS) {
            goals = GOALS.computeIfAbsent(new Key(rigType, value), key -> {
                try (var instance = ModelInstance.forSimulation(geometry(rigType), new Transform())) {
                    pose(instance, rigType, value);
                    return new Goals(vec(goalPosition(instance, rigType.primaryGoal())),
                            vec(goalPosition(instance, rigType.secondaryGoal())));
                }
            });
        }
        Vec3 local = primary ? goals.messenger : goals.contact;
        var point = placement(stateYaw, value, lateralOffset, mirrored)
                .transformPosition((float) local.x, (float) local.y, (float) local.z, new Vector3f());
        return Optional.of(Vec3.atLowerCornerOf(pos).add(point.x, point.y, point.z));
    }

    private static Vec3 vec(Vector3f point) { return new Vec3(point.x, point.y, point.z); }
}
