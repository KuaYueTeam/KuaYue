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
 * Model-space articulation for configured OBJ hangers. All OBJ groups have identity bind poses and
 * are siblings, so the returned matrices are complete local deltas, ready for skeleton.transform.
 * No client model, resource manager, level or root/world transform is needed by this calculation.
 * Lift belongs exclusively to OverheadModelPose and is deliberately ignored here.
 */
public final class HangerRig {
    public record Control(String id, String label, float min, float max, float step, float reset) {
        public boolean accepts(float value) { return value >= min && value <= max; }

        public float value(HangerAdjustment edit) {
            return switch (id) {
                case "length" -> edit.lengthScale();
                case "angle" -> edit.zDegrees();
                case "offset" -> edit.offset();
                case "lift" -> edit.lift();
                default -> throw new IllegalArgumentException("Unknown control " + id);
            };
        }

        public HangerAdjustment set(HangerAdjustment edit, float value) {
            return new HangerAdjustment(id.equals("length") ? value : edit.lengthScale(),
                    id.equals("lift") ? value : edit.lift(), id.equals("angle") ? value : edit.zDegrees(),
                    id.equals("offset") ? value : edit.offset());
        }
    }

    private record Rule(String type, String parent, String target, String control,
                        double[] pivot, double[] root, double[] tip, double[] axis) {}
    private record Definition(String code, double z, List<Control> controls, Map<String, String> anchors,
                              Map<String, Rule> frames, Map<String, Rule> bones, Map<String, double[]> bounds) {}
    private record Part(String name, AABB bounds) {}
    private record Pose(Matrix4f matrix, double rotation) {}
    private record Step(String name, Rule rule, Control control) {}

    private static final Map<ResourceLocation, HangerRig> MODELS = loadModels();
    private final Definition definition;
    private final List<Step> steps = new java.util.ArrayList<>();
    private final List<Part> parts = new java.util.ArrayList<>();
    private final AABB bindBounds;

    private static Map<ResourceLocation, HangerRig> loadModels() {
        try (var reader = new java.io.InputStreamReader(Objects.requireNonNull(
                HangerRig.class.getResourceAsStream("/kuayue/hanger_rigs.json"), "Missing generated hanger rigs"),
                java.nio.charset.StandardCharsets.UTF_8)) {
            Map<String, Definition> definitions = new com.google.gson.Gson().fromJson(reader,
                    new com.google.gson.reflect.TypeToken<Map<String, Definition>>() {}.getType());
            var rigs = new LinkedHashMap<ResourceLocation, HangerRig>();
            definitions.forEach((id, definition) -> {
                try {
                    rigs.put(ResourceLocation.parse(id), new HangerRig(definition));
                } catch (RuntimeException error) {
                    throw new IllegalArgumentException("Invalid rig " + id, error);
                }
            });
            return Map.copyOf(rigs);
        } catch (java.io.IOException error) {
            throw new IllegalStateException("Cannot load hanger rigs", error);
        }
    }

    public static @Nullable HangerRig forModel(ResourceLocation model) {
        return model == null ? null : MODELS.get(model);
    }

    public String code() { return definition.code; }
    public List<Control> controls() { return definition.controls; }

    public boolean accepts(HangerAdjustment edit) {
        for (var control : controls()) if (!control.accepts(control.value(edit))) return false;
        return true;
    }

    private HangerRig(Definition data) {
        definition = data;
        if (data.code.isBlank()) throw new IllegalArgumentException("Missing rig code");
        var controls = new LinkedHashMap<String, Control>();
        for (var c : data.controls) {
            if (controls.put(c.id, c) != null || c.label.isBlank() || !(c.min < c.max && c.step > 0)
                    || !c.accepts(c.reset) || !c.accepts(c.value(HangerAdjustment.IDENTITY))) {
                throw new IllegalArgumentException("Invalid slider " + c.id);
            }
            c.set(HangerAdjustment.IDENTITY, c.min);
            c.set(HangerAdjustment.IDENTITY, c.max);
        }
        if (controls.isEmpty() || !data.bones.keySet().containsAll(data.anchors.values()))
            throw new IllegalArgumentException("Missing controls or anchor groups");
        var rules = new LinkedHashMap<>(data.frames);
        data.bones.forEach((name, rule) -> {
            if (rules.put(name, rule) != null) throw new IllegalArgumentException("Duplicate frame " + name);
            double[] v = data.bounds.get(name);
            parts.add(new Part(name, new AABB(v[0], v[1], v[2], v[3], v[4], v[5])));
        });
        bindBounds = parts.stream().map(Part::bounds).reduce(AABB::minmax).orElseThrow();

        // Resolve references once. A rule may refer to any later frame or physical OBJ group.
        var ready = new java.util.HashSet<String>();
        while (!rules.isEmpty()) {
            int remaining = rules.size();
            var iterator = rules.entrySet().iterator();
            while (iterator.hasNext()) {
                var entry = iterator.next();
                Rule r = entry.getValue();
                if (r.parent != null && !ready.contains(r.parent) || r.target != null && !ready.contains(r.target)) continue;
                Control control = r.control == null ? null : Objects.requireNonNull(controls.get(r.control), r.control);
                if (List.of("rotate", "scale", "translate").contains(r.type) && control == null)
                    throw new IllegalArgumentException("Missing control for " + entry.getKey());
                steps.add(new Step(entry.getKey(), r, control));
                ready.add(entry.getKey());
                iterator.remove();
            }
            if (remaining == rules.size()) throw new IllegalArgumentException("Unresolved or cyclic rules " + rules.keySet());
        }
        evaluate(HangerAdjustment.IDENTITY);
    }

    public Map<String, Matrix4f> transforms(HangerAdjustment adjustment) {
        boolean neutral = adjustment.lengthScale() == 1 && adjustment.zDegrees() == 0 && adjustment.offset() == 0;
        var poses = neutral ? null : evaluate(adjustment);
        var result = new LinkedHashMap<String, Matrix4f>();
        for (Part part : parts) result.put(part.name, neutral ? new Matrix4f() : new Matrix4f(poses.get(part.name).matrix));
        return Map.copyOf(result);
    }

    private Map<String, Pose> evaluate(HangerAdjustment edit) {
        var poses = new LinkedHashMap<String, Pose>();
        for (Step step : steps) {
            Rule r = step.rule;
            Pose parent = poses.get(r.parent);
            Pose target = poses.get(r.target);
            Control c = step.control;
            float value = c == null ? 0 : Math.clamp(c.value(edit), c.min, c.max);
            Pose pose = switch (r.type) {
                case "fixed" -> new Pose(new Matrix4f(), 0);
                case "follow" -> Objects.requireNonNull(parent);
                case "rotate" -> {
                    double angle = Math.toRadians(value);
                    yield new Pose(rotateAround(point(r.pivot), angle), angle);
                }
                case "scale" -> {
                    var pivot = point(r.pivot);
                    yield new Pose(new Matrix4f(parent.matrix)
                            .scaleAround(value, 1, 1, (float) pivot.x, (float) pivot.y, (float) pivot.z), parent.rotation);
                }
                case "translate" -> new Pose(new Matrix4f(parent.matrix).translateLocal(
                        (float) (value * r.axis[0]), (float) (value * r.axis[1]), 0), parent.rotation);
                case "rigid_follow" -> new Pose(rigidOn(parent.matrix, parent.rotation, point(r.pivot)), parent.rotation);
                case "linkage" -> {
                    Vec3 end = point(r.tip);
                    yield linkage(point(r.pivot), point(r.root), end, apply(parent.matrix, end));
                }
                case "segment" -> {
                    Vec3 start = point(r.root), end = point(r.tip);
                    Vec3 from = apply(parent.matrix, start), to = apply(target.matrix, end);
                    double angle = Math.atan2(to.y - from.y, to.x - from.x) - Math.atan2(end.y - start.y, end.x - start.x);
                    yield new Pose(segment(start, end, from, to), angle);
                }
                default -> throw new IllegalArgumentException("Unknown motion " + r.type);
            };
            if (!pose.matrix.isFinite()) throw new IllegalArgumentException("Invalid geometry at " + step.name);
            poses.put(step.name, pose);
        }
        return poses;
    }

    private Vec3 point(double[] xy) { return new Vec3(xy[0], xy[1], definition.z); }

    /**
     * Apply exactly the rigid matrix used by the corresponding visible OBJ marker. Bind origins
     * are already in OBJ/model blocks (the anchors sidecar's pixel conversion happens upstream).
     * Unknown names are unchanged. This never manufactures an anchor absent from the sidecar.
     */
    public Vec3 anchor(String boneName, Vec3 bindOrigin, HangerAdjustment adjustment) {
        Objects.requireNonNull(bindOrigin, "bindOrigin");
        Objects.requireNonNull(adjustment, "adjustment");
        String marker = boneName == null ? null : definition.anchors.get(boneName);
        if (marker == null || adjustment.lengthScale() == 1 && adjustment.zDegrees() == 0 && adjustment.offset() == 0) return bindOrigin;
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
        if (adjustment.lengthScale() == 1 && adjustment.zDegrees() == 0 && adjustment.offset() == 0) return bindBounds;
        Map<String, Matrix4f> transforms = transforms(adjustment);
        AABB result = null;
        for (Part part : parts) {
            AABB bounds = transformBounds(part.bounds, transforms.get(part.name));
            result = result == null ? bounds : result.minmax(bounds);
        }
        return result;
    }

    /**
     * A rigid insulator pivots on the fixed seat. Its attached metal rod changes only length.
     * Keep the original small perpendicular offset of the rod axis from the cap centre, solving
     * the new length and rotation so the free rod end lands exactly on the moving primary joint.
     */
    private static Pose linkage(Vec3 pivot, Vec3 start, Vec3 end, Vec3 newEnd) {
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
        return new Pose(rod, angle);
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

}
