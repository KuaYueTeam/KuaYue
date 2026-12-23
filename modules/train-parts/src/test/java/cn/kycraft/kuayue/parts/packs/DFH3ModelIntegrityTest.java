package cn.kycraft.kuayue.parts.packs;

import cn.kycraft.lattice.registration.data_driven.json.DataJson;
import cn.kycraft.lattice.rendering.models.mc.component.ModelComponentsData;
import cn.kycraft.lattice.rendering.models.mc.typo.bbmodel.KsgBbModelLoader;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DFH3ModelIntegrityTest {
    private static final Path PARCEL = Path.of("resources/packs/kuayue-preset-dfh/parcels/dfh3");
    private static final Path MODELS = PARCEL.resolve("assets/kuayue/models/block");

    @Test
    void everyDfh3BbmodelLoadsWithGeometry() throws IOException {
        List<Path> files;
        try (var paths = Files.walk(MODELS)) {
            files = paths.filter(p -> p.toString().endsWith(".bbmodel")).toList();
        }
        assertEquals(30, files.size(), "Expected 21 base + 7 mirrored + 2 bogey DFH3 bbmodels");
        for (Path file : files) {
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(
                    "kuayue", "models/" + MODELS.relativize(file).toString().replace('\\', '/'));
            var model = KsgBbModelLoader.loadGeometry(id, Files.readString(file));
            assertTrue(model.getMeshes().length > 0, () -> id + " has no meshes");
        }
    }

    @Test
    void clipBlocksReferenceExistingClips() throws IOException {
        JsonObject data = DataJson.GSON.fromJson(
                Files.readString(PARCEL.resolve("data/kuayue/locomotives/dfh3/blocks.json")), JsonObject.class);
        int checked = 0;
        for (JsonElement entry : data.getAsJsonArray("blocks")) {
            JsonObject block = entry.getAsJsonObject();
            if (!"train_panel_proxy_clip".equals(block.get("type").getAsString())) continue;
            String clip = block.getAsJsonObject("params").get("clip").getAsString();
            JsonObject beParams = block.getAsJsonObject("block_entity").getAsJsonObject("params");
            if (beParams.has("model")) {
                ResourceLocation id = ResourceLocation.parse(beParams.get("model").getAsString());
                var model = KsgBbModelLoader.loadGeometry(id, Files.readString(
                        PARCEL.resolve("assets/kuayue").resolve(id.getPath())));
                assertTrue(model.getAnimations().contains(clip), () -> id + " lacks clip " + clip);
                checked++;
            } else if (beParams.has("model_groups")) {
                for (JsonElement group : beParams.getAsJsonObject("model_groups").asMap().values()) {
                    for (JsonElement part : group.getAsJsonObject().getAsJsonArray("parts")) {
                        ResourceLocation id = ResourceLocation.parse(part.getAsJsonObject().get("model").getAsString());
                        var model = KsgBbModelLoader.loadGeometry(id, Files.readString(
                                PARCEL.resolve("assets/kuayue").resolve(id.getPath())));
                        assertTrue(model.getAnimations().contains(clip), () -> id + " lacks clip " + clip);
                        checked++;
                    }
                }
            }
        }
        assertEquals(2, checked);
    }

    @Test
    void cabRearWallHasLeftAndRightDoorClips() throws IOException {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(
                "kuayue", "models/block/dfh3/dfh3_cab_rear_wall.bbmodel");
        var model = KsgBbModelLoader.loadGeometry(id, Files.readString(
                MODELS.resolve("dfh3/dfh3_cab_rear_wall.bbmodel")));
        assertTrue(model.getAnimations().contains("左门"));
        assertTrue(model.getAnimations().contains("右门"));
    }

    @Test
    void roofRadiatorLouverHasFanAndLouverClips() throws IOException {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(
                "kuayue", "models/block/dfh3/dfh3_roof_radiator_louver.bbmodel");
        var model = KsgBbModelLoader.loadGeometry(id, Files.readString(
                MODELS.resolve("dfh3/dfh3_roof_radiator_louver.bbmodel")));
        assertTrue(model.getAnimations().contains("风扇"));
        assertTrue(model.getAnimations().contains("百叶"));
    }

    @Test
    void chimneyAttachesOneEmitter() throws IOException {
        var chimney = KsgBbModelLoader.loadGeometry(
                ResourceLocation.fromNamespaceAndPath("kuayue", "models/block/dfh3/dfh3_chimney.bbmodel"),
                Files.readString(MODELS.resolve("dfh3/dfh3_chimney.bbmodel")));
        var chimneyComponents = (ModelComponentsData) chimney.getModelData();
        assertTrue(chimneyComponents != null && chimneyComponents.components().emitters().size() == 1);
    }

    @Test
    void headAttachesDirectionalHeadlightsAndCabLight() throws IOException {
        var head = KsgBbModelLoader.loadGeometry(
                ResourceLocation.fromNamespaceAndPath("kuayue", "models/block/dfh3/dfh3_head.bbmodel"),
                Files.readString(MODELS.resolve("dfh3/dfh3_head.bbmodel")));
        var bones = head.getSkeleton().getBoneMap();
        assertTrue(bones.containsKey("forward_lenses"));
        assertTrue(bones.containsKey("marker_lenses"));
        var headComponents = (ModelComponentsData) head.getModelData();
        assertTrue(headComponents != null && headComponents.components().lights().size() == 12);
    }

    @Test
    void mirroredSidePartsMatchLeftGeometryAndNormals() throws IOException {
        List<String> mirroredParts = List.of(
                "dfh3_cab_door",
                "dfh3_lower_wall_transition",
                "dfh3_side_window_transition",
                "dfh3_engine_intake_grille",
                "dfh3_engine_upper_air_filter",
                "dfh3_engine_lower_air_filter",
                "dfh3_radiator_grille_group"
        );
        for (String name : mirroredParts) {
            ResourceLocation leftId = ResourceLocation.fromNamespaceAndPath(
                    "kuayue", "models/block/dfh3/" + name + ".bbmodel");
            ResourceLocation rightId = ResourceLocation.fromNamespaceAndPath(
                    "kuayue", "models/block/dfh3/" + name + "_right.bbmodel");
            var left = KsgBbModelLoader.loadGeometry(leftId, Files.readString(MODELS.resolve("dfh3/" + name + ".bbmodel")));
            var right = KsgBbModelLoader.loadGeometry(rightId, Files.readString(MODELS.resolve("dfh3/" + name + "_right.bbmodel")));

            assertEquals(left.getMeshes().length, right.getMeshes().length, () -> name + " mesh count mismatch");

            float[] lb = boundsOf(left.getMeshes());
            float[] rb = boundsOf(right.getMeshes());
            assertEquals(-lb[3], rb[0], 1e-4f, () -> name + " minX mirror mismatch");
            assertEquals(-lb[0], rb[3], 1e-4f, () -> name + " maxX mirror mismatch");
            assertEquals(lb[1], rb[1], 1e-4f, () -> name + " minY mismatch");
            assertEquals(lb[4], rb[4], 1e-4f, () -> name + " maxY mismatch");
            assertEquals(lb[2], rb[2], 1e-4f, () -> name + " minZ mismatch");
            assertEquals(lb[5], rb[5], 1e-4f, () -> name + " maxZ mismatch");

            boolean[] matched = new boolean[right.getMeshes().length];
            for (Mesh lm : left.getMeshes()) {
                Vector3f ln = lm.getNormal();
                Vector3f lc = centroidOf(lm);
                int found = -1;
                for (int i = 0; i < right.getMeshes().length; i++) {
                    if (matched[i]) continue;
                    Mesh rm = right.getMeshes()[i];
                    Vector3f rn = rm.getNormal();
                    Vector3f rc = centroidOf(rm);
                    if (Math.abs(rn.x + ln.x) < 1e-3f
                            && Math.abs(rn.y - ln.y) < 1e-3f
                            && Math.abs(rn.z - ln.z) < 1e-3f
                            && Math.abs(rc.x + lc.x) < 1e-3f
                            && Math.abs(rc.y - lc.y) < 1e-3f
                            && Math.abs(rc.z - lc.z) < 1e-3f) {
                        found = i;
                        break;
                    }
                }
                assertTrue(found >= 0, () -> name + " missing mirrored outward face for centroid " + lc + " normal " + ln);
                matched[found] = true;
            }
        }
    }

    private static float[] boundsOf(Mesh[] meshes) {
        float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        for (Mesh mesh : meshes) {
            for (Vertex v : mesh.getVertices()) {
                Vector3f p = v.getPosition();
                minX = Math.min(minX, p.x);
                minY = Math.min(minY, p.y);
                minZ = Math.min(minZ, p.z);
                maxX = Math.max(maxX, p.x);
                maxY = Math.max(maxY, p.y);
                maxZ = Math.max(maxZ, p.z);
            }
        }
        return new float[]{minX, minY, minZ, maxX, maxY, maxZ};
    }

    private static Vector3f centroidOf(Mesh mesh) {
        Vector3f sum = new Vector3f();
        for (Vertex v : mesh.getVertices()) {
            sum.add(v.getPosition());
        }
        return sum.div(mesh.getVertices().length);
    }
}
