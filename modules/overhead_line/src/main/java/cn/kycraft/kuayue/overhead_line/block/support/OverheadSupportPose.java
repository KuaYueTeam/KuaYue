package cn.kycraft.kuayue.overhead_line.block.support;

import cn.kycraft.lattice.rendering.models.mc.typo.bbmodel.KsgBbModelLoader;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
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
    private static final Map<Key, Goals> GOALS = new LinkedHashMap<>(32, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Key, Goals> eldest) { return size() > 256; }
    };
    /** Shared authored model scale from the 1.0 overhead-line supports (base feet included). */
    public static final float MODEL_SCALE = 1.3f;
    /** Blockbench root group {@code group} origin [7, 0, 0] px; scaling stays on the base footprint. */
    public static final float MODEL_PIVOT_X = 7f / 16f;
    public static final float MODEL_PIVOT_Y = 0f;
    public static final float MODEL_PIVOT_Z = 0f;
    private OverheadSupportPose() {}

    /** Uniform model scaling around the root-group pivot, before placement translation and heading. */
    public static Matrix4f modelScale() {
        return new Matrix4f()
                .translation(MODEL_PIVOT_X, MODEL_PIVOT_Y, MODEL_PIVOT_Z)
                .scale(MODEL_SCALE)
                .translate(-MODEL_PIVOT_X, -MODEL_PIVOT_Y, -MODEL_PIVOT_Z);
    }

    /** Loads shipped geometry only: no texture atlas, Minecraft client or GPU allocation. */
    public static synchronized Model geometry(OverheadSupportType type) {
        return GEOMETRY.computeIfAbsent(type, key -> {
            String path = "assets/" + key.model().getNamespace() + "/" + key.model().getPath();
            try (var stream = OverheadSupportPose.class.getClassLoader().getResourceAsStream(path)) {
                if (stream == null) throw new IllegalStateException("Missing support geometry: " + path);
                return KsgBbModelLoader.loadGeometry(key.model(), new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            } catch (IOException e) { throw new IllegalStateException("Cannot load support geometry", e); }
        });
    }

    public static Matrix4f placement(OverheadSupportAdjustment value) {
        return new Matrix4f().translation(value.offsetX(), value.offsetY(), value.offsetZ())
                .rotateY((float) Math.toRadians(value.rotationY() - 90))
                .mul(modelScale());
    }

    /** Block heading is the legacy state yaw; edits use right-handed +Y and block/world offset axes. */
    public static Matrix4f placement(int stateYaw, OverheadSupportAdjustment value) {
        return OverheadModelLayer.rotateY(new Matrix4f().translation(.5f + value.offsetX(),
                value.offsetY(), .5f + value.offsetZ()), -stateYaw + value.rotationY())
                .mul(modelScale());
    }

    /** Solve at the origin, then place once; goal3 inherits the solved upstream h_arm2 frame. */
    public static void pose(ModelInstance instance, OverheadSupportAdjustment value) {
        var skeleton = instance.getSkeletonInstance();
        var rig = instance.getModel().getSkeleton().getIkRig();
        if (rig == null || rig.chains().size() != 7) throw new IllegalStateException("Incomplete support IK rig");
        skeleton.resetAll();
        skeleton.resetRoot();
        for (var chain : rig.chains()) {
            if (!skeleton.setIkEnabled(chain.id(), true)) throw new IllegalStateException("Missing chain: " + chain.id());
        }
        // Replace KEEP_LAST_VALID history with the same satisfied default on every edit.
        // A cached server solve and a reused preview/world instance must not depend on edit order.
        instance.updateImmediate();
        // Slider distances stay world-block units; the shared root scale enlarges model-local motion.
        skeleton.transform("goal1", new Transform().translate(new Vector3f(
                value.messengerX() / MODEL_SCALE, value.messengerY() / MODEL_SCALE, 0)));
        skeleton.transform("goal3", new Transform());
        instance.updateImmediate();
        var goal = instance.getModel().getSkeleton().getBoneMap().get("goal3");
        var absolute = skeleton.getAbsoluteTransforms().get(goal);
        if (absolute == null) throw new IllegalStateException("Missing goal3");
        var delta = new Matrix4f(absolute.transform()).invert()
                .transformDirection(new Vector3f(value.contactX() / MODEL_SCALE,
                        value.contactY() / MODEL_SCALE, 0));
        skeleton.transform(goal, new Transform().translate(delta));
        instance.updateImmediate();
        if (skeleton.ikResults().size() != 7) throw new IllegalStateException("IK was not evaluated");
    }

    public static Vector3f goalPosition(ModelInstance instance, String name) {
        var bone = instance.getModel().getSkeleton().getBoneMap().get(name);
        var absolute = instance.getSkeletonInstance().getAbsoluteTransforms().get(bone);
        if (absolute == null) throw new IllegalStateException("Missing goal: " + name);
        return new Vector3f(absolute.getPosition());
    }

    /** Bake the solved local corrections before scheduling a static model. Automatic render ticks
     * must not keep iterating the IK solver and move goal3 away from the authoritative one-shot pose. */
    public static void freeze(ModelInstance instance) {
        var skeleton = instance.getSkeletonInstance();
        var local = new java.util.IdentityHashMap<cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone, Transform>();
        skeleton.getEvaluatedTransforms().forEach((bone, transform) -> local.put(bone, transform.copy()));
        for (var chain : instance.getModel().getSkeleton().getIkRig().chains()) skeleton.setIkEnabled(chain.id(), false);
        skeleton.resetAll();
        local.forEach(skeleton::transform);
        instance.updateImmediate();
    }

    /** Conservative interaction envelope; root placement follows the saved edit exactly. */
    public static AABB bounds(OverheadSupportType type, int stateYaw, OverheadSupportAdjustment edit) {
        double minX = Double.POSITIVE_INFINITY, minY = minX, minZ = minX;
        double maxX = Double.NEGATIVE_INFINITY, maxY = maxX, maxZ = maxX;
        for (var vertex : geometry(type).getVertices()) {
            var v = vertex.getPosition();
            minX = Math.min(minX, v.x); minY = Math.min(minY, v.y); minZ = Math.min(minZ, v.z);
            maxX = Math.max(maxX, v.x); maxY = Math.max(maxY, v.y); maxZ = Math.max(maxZ, v.z);
        }
        var root = placement(stateYaw, edit);
        AABB result = null;
        // IK deformations have bounded control travel; this remains an envelope, not mesh collision.
        for (int i = 0; i < 8; i++) {
            var v = root.transformPosition(new Vector3f((float) ((i & 1) == 0 ? minX : maxX),
                    (float) ((i & 2) == 0 ? minY : maxY), (float) ((i & 4) == 0 ? minZ : maxZ)));
            var point = new AABB(v.x, v.y, v.z, v.x, v.y, v.z);
            result = result == null ? point : result.minmax(point);
        }
        return result.inflate(.15);
    }

    public static Optional<Vec3> anchor(OverheadSupportType type, OverheadSupportAdjustment value,
                                        BlockPos pos, int stateYaw, String bone) {
        String goal = switch (bone) {
            case "overheadlinewirepoint", "goal1" -> "goal1";
            case "contactwirepoint", "electronicwire", "electronicwire1", "goal3" -> "goal3";
            default -> null;
        };
        if (goal == null) return Optional.empty();
        Goals goals;
        synchronized (GOALS) {
            goals = GOALS.computeIfAbsent(new Key(type, value), key -> {
                try (var instance = ModelInstance.forSimulation(geometry(type), new Transform())) {
                    pose(instance, value);
                    return new Goals(vec(goalPosition(instance, "goal1")), vec(goalPosition(instance, "goal3")));
                }
            });
        }
        Vec3 local = goal.equals("goal1") ? goals.messenger : goals.contact;
        var point = placement(stateYaw, value).transformPosition((float) local.x, (float) local.y, (float) local.z, new Vector3f());
        return Optional.of(Vec3.atLowerCornerOf(pos).add(point.x, point.y, point.z));
    }
    private static Vec3 vec(Vector3f point) { return new Vec3(point.x, point.y, point.z); }
}
