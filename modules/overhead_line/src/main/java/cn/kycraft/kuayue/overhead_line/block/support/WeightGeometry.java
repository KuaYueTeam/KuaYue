package cn.kycraft.kuayue.overhead_line.block.support;

import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import net.minecraft.world.phys.AABB;

/** Local model envelopes in model pixels, before layer motion and block orientation. */
public final class WeightGeometry {
    private WeightGeometry() {}
    static AABB bounds(OverheadModelBlockEntity be, double time) {
        var state = be.getBlockState();
        var block = (ModelledOverheadSupportBlock) state.getBlock();
        var root = block.modelPose(state, be.effectiveModelAdjustment()).localTransform();
        AABB result = null;
        var lo = new org.joml.Vector3f();
        var hi = new org.joml.Vector3f();
        for (var layer : be.weight().layers(root, time)) {
            String path = layer.model().getPath();
            String name = path.substring(path.lastIndexOf('/') + 1);
            AABB box = LOCAL.get(name);
            if (Double.isNaN(time)) {
                // End at the pulley forks. Use trays only before the first weight is installed.
                switch (name) {
                    case "contact.geo.json", "single.geo.json" ->
                            box = new AABB(-22.0/16, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
                    case "messenger.geo.json" ->
                            box = new AABB(-19.0/16, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
                    case "left.bbmodel", "right.bbmodel" -> {
                        var groups = be.weight().groups;
                        if (groups[0].count > 0 || groups[1].count > 0) continue;
                    }
                    case "frame.bbmodel", "rope_c.geo.json", "rope_m.geo.json", "rope_s.geo.json" -> {
                        continue;
                    }
                }
            }
            layer.transform().transformAab((float)box.minX, (float)box.minY, (float)box.minZ,
                    (float)box.maxX, (float)box.maxY, (float)box.maxZ, lo, hi);
            var next = new AABB(lo.x, lo.y, lo.z, hi.x, hi.y, hi.z);
            result = result == null ? next : result.minmax(next);
        }
        return result == null ? new AABB(be.getBlockPos()) : result.move(be.getBlockPos());
    }

    public static AABB renderBounds(OverheadModelBlockEntity be) {
        return bounds(be, Double.POSITIVE_INFINITY).inflate(.01);
    }

    private static AABB px(double x,double y,double z,double u,double v,double w) {
        return new AABB(x/16,y/16,z/16,u/16,v/16,w/16);
    }

    private static final java.util.Map<String,AABB> LOCAL = java.util.Map.ofEntries(
        java.util.Map.entry("contact.geo.json", px(-33.0, -1.70709, -1.3, -5.25, 3.76294, 1.3)),
        java.util.Map.entry("dark.bbmodel", px(1.27513, 0.0, -1.47487, 6.22487, 1.0625, 3.47487)),
        java.util.Map.entry("empty.geo.json", px(-10.4749, -3.0, -1.5, 8.0, 23.0, 1.5)),
        java.util.Map.entry("frame.bbmodel", px(-10.5, -29.5, -2.5, 8.0, 11.0, 1.75)),
        java.util.Map.entry("ground.geo.json", px(-8.31928, -0.3, -8.72468, 8.72889, 22.0, 8.52222)),
        java.util.Map.entry("left.bbmodel", px(-8.82843, -27.0, -1.82843, -3.17157, -26.0, 3.82843)),
        java.util.Map.entry("light.bbmodel", px(1.27513, 0.0, -1.47487, 6.22487, 1.0625, 3.47487)),
        java.util.Map.entry("messenger.geo.json", px(-33.0, 0.0, -1.3, 4.75, 19.7629, 1.3)),
        java.util.Map.entry("mount.geo.json", px(-8.69035, 0.30965, -1.5, 8.0, 23.0, 1.5)),
        java.util.Map.entry("right.bbmodel", px(0.92157, -27.0, -1.82843, 6.57843, -26.0, 3.82843)),
        java.util.Map.entry("rope_c.geo.json", px(-2.75, 0.0, -0.5, -1.75, 16.0, 0.5)),
        java.util.Map.entry("rope_m.geo.json", px(7.0, 0.0, -0.5, 8.0, 16.0, 0.5)),
        java.util.Map.entry("rope_s.geo.json", px(7.25, 0.0, -0.5, 8.25, 16.0, 0.5)),
        java.util.Map.entry("single.geo.json", px(-33.0, -1.70709, -1.5, 8.0, 15.0, 1.5))
    );
}
