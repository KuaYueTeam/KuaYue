package cn.kycraft.kuayue.overhead_line.block.support;

import cn.kycraft.lattice.rendering.models.mc.typo.bbmodel.KsgBbModelLoader;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4d;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class WeightGeometryTest {
    @Test void packagedGeometryMatchesLocalEnvelopes() throws Exception {
        var errors = new StringBuilder();
        for (var entry : WeightGeometry.LOCAL.entrySet()) {
            String file = entry.getKey();
            var id = ResourceLocation.parse("kuayue:models/block/overhead_line/neo_weight/" + file);
            var lo = new Vector3d(Double.POSITIVE_INFINITY);
            var hi = new Vector3d(Double.NEGATIVE_INFINITY);
            try (var stream = getClass().getResourceAsStream("/assets/kuayue/" + id.getPath())) {
                assertNotNull(stream, file);
                var text = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                if (file.endsWith(".bbmodel")) {
                    for (var vertex : KsgBbModelLoader.loadGeometry(id, text).getVertices()) {
                        var point = new Vector3d(vertex.getPosition()).mul(16);
                        lo.min(point);
                        hi.max(point);
                    }
                } else {
                    var bones = JsonParser.parseString(text).getAsJsonObject().getAsJsonArray("minecraft:geometry")
                            .get(0).getAsJsonObject().getAsJsonArray("bones");
                    Map<String, JsonObject> byName = new HashMap<>();
                    for (var item : bones) {
                        var bone = item.getAsJsonObject();
                        byName.put(bone.get("name").getAsString(), bone);
                    }
                    for (var bone : byName.values()) {
                        if (!bone.has("cubes")) continue;
                        for (var item : bone.getAsJsonArray("cubes")) {
                            var cube = item.getAsJsonObject();
                            var matrix = transform(byName, bone).mul(transform(byName, cube));
                            var origin = vector(cube, "origin");
                            var size = vector(cube, "size");
                            double inflate = cube.has("inflate") ? cube.get("inflate").getAsDouble() : 0;
                            for (int i = 0; i < 8; i++) {
                                var point = new Vector3d(origin);
                                for (int axis = 0; axis < 3; axis++) {
                                    double offset = (i & (1 << axis)) == 0 ? -inflate : size.get(axis) + inflate;
                                    point.setComponent(axis, point.get(axis) + offset);
                                }
                                matrix.transformPosition(point);
                                point.x = -point.x;
                                lo.min(point);
                                hi.max(point);
                            }
                        }
                    }
                }
            }
            var box = entry.getValue();
            if (lo.distance(box.minX*16, box.minY*16, box.minZ*16) > .001
                    || hi.distance(box.maxX*16, box.maxY*16, box.maxZ*16) > .001)
                errors.append(file).append(" ").append(lo.toString(new java.text.DecimalFormat("0.#####")))
                        .append(" ").append(hi.toString(new java.text.DecimalFormat("0.#####"))).append("; ");
        }
        assertTrue(errors.isEmpty(), errors.toString());
    }

    private static Matrix4d transform(Map<String, JsonObject> bones, JsonObject part) {
        var matrix = part.has("parent") ? transform(bones, bones.get(part.get("parent").getAsString())) : new Matrix4d();
        if (!part.has("rotation")) return matrix;
        var p = vector(part, "pivot");
        var r = vector(part, "rotation").mul(Math.PI / 180);
        // Lattice mirrors X before RotHelper applies (Z, -Y, -X). Here X is mirrored last.
        return matrix.translate(p).rotateZYX(-r.z, r.y, -r.x).translate(-p.x, -p.y, -p.z);
    }

    private static Vector3d vector(JsonObject part, String key) {
        var a = part.getAsJsonArray(key);
        return new Vector3d(a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble());
    }
}
