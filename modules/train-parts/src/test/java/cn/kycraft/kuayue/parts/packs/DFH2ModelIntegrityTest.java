package cn.kycraft.kuayue.parts.packs;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import cn.kycraft.lattice.registration.data_driven.json.DataJson;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import cn.kycraft.lattice.rendering.models.mc.component.ModelComponents.LightDefinition;
import cn.kycraft.lattice.rendering.models.mc.component.ModelComponentsData;
import cn.kycraft.lattice.rendering.models.mc.typo.bbmodel.KsgBbModelLoader;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DFH2ModelIntegrityTest {
    private static final Path PARCEL = Path.of("resources/packs/kuayue-preset-dfh/parcels/dfh2");
    private static final Path MODELS = PARCEL.resolve("assets/kuayue/models/block");

    @Test
    void everyDfh2BbmodelLoadsWithGeometry() throws IOException {
        List<Path> files;
        try (var paths = Files.walk(MODELS)) {
            files = paths.filter(p -> p.toString().endsWith(".bbmodel")).toList();
        }
        assertFalse(files.isEmpty());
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
                Files.readString(PARCEL.resolve("data/kuayue/locomotives/dfh2/blocks.json")), JsonObject.class);
        int checked = 0;
        for (JsonElement entry : data.getAsJsonArray("blocks")) {
            JsonObject block = entry.getAsJsonObject();
            if (!"train_panel_proxy_clip".equals(block.get("type").getAsString())) continue;
            String clip = block.getAsJsonObject("params").get("clip").getAsString();
            JsonObject beParams = block.getAsJsonObject("block_entity").getAsJsonObject("params");
            List<String> modelRefs = new ArrayList<>();
            if (beParams.has("model")) {
                modelRefs.add(beParams.get("model").getAsString());
            }
            if (beParams.has("model_groups")) {
                for (JsonElement group : beParams.getAsJsonObject("model_groups").asMap().values()) {
                    for (JsonElement part : group.getAsJsonObject().getAsJsonArray("parts")) {
                        modelRefs.add(part.getAsJsonObject().get("model").getAsString());
                    }
                }
            }
            assertFalse(modelRefs.isEmpty(), () -> block.get("id") + " declares no models");
            for (String modelRef : modelRefs) {
                ResourceLocation id = ResourceLocation.parse(modelRef);
                var model = KsgBbModelLoader.loadGeometry(id, Files.readString(
                        PARCEL.resolve("assets/kuayue").resolve(id.getPath())));
                assertTrue(model.getAnimations().contains(clip), () -> id + " lacks clip " + clip);
                checked++;
            }
        }
        assertTrue(checked >= 9, "Expected at least 9 clip model checks, got " + checked);
    }

    @Test
    void multicellSideWallsDoNotClaimBlockingCompanions() throws IOException {
        JsonObject data = DataJson.GSON.fromJson(
                Files.readString(PARCEL.resolve("data/kuayue/locomotives/dfh2/blocks.json")), JsonObject.class);
        Set<String> multicellWalls = Set.of(
                "kuayue:dfh2_engine_room_wall_multicell",
                "kuayue:dfh2_louver_lower_door_multicell"
        );
        int checked = 0;
        for (JsonElement entry : data.getAsJsonArray("blocks")) {
            JsonObject block = entry.getAsJsonObject();
            String id = block.get("id").getAsString();
            if (!multicellWalls.contains(id)) continue;
            JsonObject params = block.getAsJsonObject("params");
            assertFalse(params.has("multi_cell"), () -> id + " must not claim blocking multi_cell companions");
            assertTrue(params.has("hinge") && params.get("hinge").getAsBoolean(),
                    () -> id + " must enable hinge mirroring");
            checked++;
        }
        assertEquals(multicellWalls.size(), checked);
    }

    @Test
    void mirroredSidePartsMatchLeftGeometryAndNormals() throws IOException {
        List<String> mirroredParts = List.of(
                "dfh2_engine_room_wall_transition",
                "dfh2_engine_room_wall_multicell",
                "dfh2_louver_lower_door_multicell",
                "dfh2_radiator_intake_louver",
                "dfh2_side_roof_window_transition",
                "dfh2_side_roof_window_multicell",
                "dfh2_roof_above_louver",
                "dfh2_side_roof_intake_louver",
                "dfh2_walkway_handrail_transition",
                "dfh2_walkway_handrail_standard"
        );
        for (String name : mirroredParts) {
            ResourceLocation leftId = ResourceLocation.fromNamespaceAndPath(
                    "kuayue", "models/block/dfh2/" + name + ".bbmodel");
            ResourceLocation rightId = ResourceLocation.fromNamespaceAndPath(
                    "kuayue", "models/block/dfh2/" + name + "_right.bbmodel");
            var left = KsgBbModelLoader.loadGeometry(leftId, Files.readString(MODELS.resolve("dfh2/" + name + ".bbmodel")));
            var right = KsgBbModelLoader.loadGeometry(rightId, Files.readString(MODELS.resolve("dfh2/" + name + "_right.bbmodel")));

            assertEquals(left.getMeshes().length, right.getMeshes().length, () -> name + " mesh count mismatch");
            assertEquals(left.getAnimations().contains("animation"), right.getAnimations().contains("animation"),
                    () -> name + " animation presence mismatch");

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

    @Test
    void rightCabDoorHasBothClips() throws IOException {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(
                "kuayue", "models/block/dfh2/dfh2_cab_door_right.bbmodel");
        var model = KsgBbModelLoader.loadGeometry(id, Files.readString(
                MODELS.resolve("dfh2/dfh2_cab_door_right.bbmodel")));
        assertTrue(model.getAnimations().contains("侧门"));
        assertTrue(model.getAnimations().contains("走廊门"));
    }

    @Test
    void roofRadiatorLouverHasFanAndLouverClips() throws IOException {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(
                "kuayue", "models/block/dfh2/dfh2_roof_radiator_louver.bbmodel");
        var model = KsgBbModelLoader.loadGeometry(id, Files.readString(
                MODELS.resolve("dfh2/dfh2_roof_radiator_louver.bbmodel")));
        assertTrue(model.getAnimations().contains("animation"));
        assertTrue(model.getAnimations().contains("animation2"));
    }

    @Test
    void underframeFuelTankKeepsTopFloorCubeAndAllMeshFaces() throws IOException {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(
                "kuayue", "models/block/dfh2/dfh2_underframe_fuel_transmission.bbmodel");
        var model = KsgBbModelLoader.loadGeometry(id, Files.readString(
                MODELS.resolve("dfh2/dfh2_underframe_fuel_transmission.bbmodel")));
        assertEquals(53, model.getMeshes().length, "Expected 6 top-floor cube faces + 47 fuel/shaft mesh faces");
    }

    @Test
    void bothEndsUseDirectionalBeamsAndEmissiveLenses() throws IOException {
        checkLampGroup("dfh2_cab", true);
        checkLampGroup("dfh2_head_end2", false);
    }

    private static void checkLampGroup(String part, boolean leading) throws IOException {
        String json = Files.readString(MODELS.resolve("dfh2/" + part + ".bbmodel"));
        var id = ResourceLocation.fromNamespaceAndPath("kuayue", "models/block/dfh2/" + part + ".bbmodel");
        var model = KsgBbModelLoader.loadGeometry(id, json);
        var bones = model.getSkeleton().getBoneMap();
        assertEquals(leading, bones.get("forward_lenses").isVisible());
        assertEquals(!leading, bones.get("marker_lenses").isVisible());
        var data = (ModelComponentsData) model.getModelData();
        var lights = data.components().lights();
        assertTrue(data.components().emitters().isEmpty());
        var byId = lights.stream().collect(Collectors.toMap(light -> light.id(), light -> light));
        assertEquals(11, byId.size());
        var main = byId.get(part + "_headlight_top_beam");
        for (String lamp : List.of("headlight_top", "lowbeam_left", "lowbeam_right")) {
            String prefix = part + "_" + lamp;
            var beam = byId.get(prefix + "_beam");
            var shaft = byId.get(prefix + "_shaft");
            var glow = byId.get(prefix + "_glow");
            assertNotNull(beam, prefix + "_beam");
            assertNotNull(shaft, prefix + "_shaft");
            assertNotNull(glow, prefix + "_glow");
            assertEquals(LightSource.Type.SPOT, beam.source().type());
            assertEquals(LightSource.Type.SPOT, shaft.source().type());
            assertEquals(LightSource.Type.SPOT, glow.source().type());
            assertEquals(beam.position(), shaft.position());
            assertEquals(beam.position(), glow.position());
            boolean top = lamp.equals("headlight_top");
            checkRoadAim(beam, top);
            assertEquals(top ? 1.1f : 2.5f, shaft.rotation().x(), prefix + " shaft pitch");
            assertTrue(beam.rotation().x() > beam.source().outerAngle(), "keep the road beam below horizontal");
            assertEquals(0.0f, shaft.source().innerAngle(), "fade from the shaft axis");
            assertTrue(Math.abs(shaft.rotation().x() - beam.rotation().x()) <= .25f);
            assertEquals("forward_lenses", beam.visibleWhenBone());
            assertEquals("forward_lenses", shaft.visibleWhenBone());
            assertEquals("forward_lenses", glow.visibleWhenBone());
            assertEquals(1f, shaft.daylightFactor(), "daytime dimming applies to the road, not the air column");
            assertTrue(beam.source().surfaceLighting());
            assertFalse(shaft.source().surfaceLighting());
            assertTrue(beam.daylightFactor() * beam.source().intensity() < (top ? 25f : 3f));
            assertEquals(top ? 4.5f : 4.1f, shaft.source().outerAngle());
            assertTrue(beam.source().gaussianBeam(), "direct beam should taper into the distant footprint");
            assertTrue(beam.source().shadows());
            assertEquals(0.0f, beam.source().density(), "the road beam must not scatter in air");
            assertEquals(0.0f, beam.source().rainDensity(), "rain scattering belongs to the air shaft");
            assertTrue(shaft.source().density() > 0 && shaft.source().density() <= 0.002f,
                    "keep the narrow shaft faint in clear weather");
            assertTrue(shaft.source().range() >= (top ? 100 : 45));
            assertTrue(shaft.source().shadows(), prefix + " shaft must stop at the same obstacles as the beam");
            assertEquals(shaft.rotation(), glow.rotation());
            assertTrue(glow.source().range() >= 2 && glow.source().range() <= 3);
            assertEquals(0f, glow.source().innerAngle());
            assertEquals(81f, glow.source().outerAngle(), "162 degree scatter cone");
            assertTrue(glow.rotation().x() + glow.source().outerAngle() < 90f);
            assertFalse(glow.source().shadows());
            assertTrue(glow.source().density() > 0 && glow.source().density() < 0.02f);
            if (lamp.startsWith("lowbeam")) {
                assertTrue(beam.source().range() >= 25 && beam.source().range() < main.source().range());
                assertTrue(beam.source().intensity() > 0 && beam.source().intensity() < main.source().intensity());
            }
        }

        for (String side : List.of("left", "right")) {
            var marker = byId.get(part + "_taillight_" + side + "_glow");
            var front = byId.get(part + "_lowbeam_" + side + "_glow");
            assertNotNull(marker);
            assertEquals("marker_lenses", marker.visibleWhenBone());
            assertEquals(LightSource.Type.SPOT, marker.source().type());
            assertEquals(0f, marker.source().innerAngle());
            assertEquals(front.source().outerAngle(), marker.source().outerAngle());
            assertTrue(marker.source().range() <= front.source().range());
            assertTrue(marker.source().intensity() < front.source().intensity());
            assertTrue(marker.source().color().red() > 10 * marker.source().color().green());
            assertFalse(marker.source().surfaceLighting(), "the rear must not project a road beam");
            assertFalse(marker.source().shadows());
        }

        var definition = DataJson.GSON.fromJson(json, JsonObject.class);
        for (var entry : definition.getAsJsonObject("lattice").getAsJsonArray("lights")) {
            var light = entry.getAsJsonObject();
            String name = light.get("id").getAsString();
            if (name.endsWith("_glow"))
                assertEquals(.08f, light.get("daylight_factor").getAsFloat(), name);
            if (name.endsWith("_beam")) continue;
            float dry = light.get("density").getAsFloat();
            float wet = light.get("rain_density").getAsFloat();
            assertTrue(wet > dry);
            float radius = light.get("base_radius").getAsFloat();
            if (name.endsWith("_shaft")) {
                assertFalse(light.get("surface_lighting").getAsBoolean());
                assertEquals("gaussian", light.get("beam_profile").getAsString());
                assertTrue(radius >= (name.contains("headlight_top") ? 6 : 3));
                assertTrue(wet >= 2 * dry && wet < 0.006f);
            } else {
                assertFalse(light.get("surface_lighting").getAsBoolean());
                assertTrue(radius > 0);
            }
        }
        var textures = definition.getAsJsonArray("textures");
        var texture = textures.get(textures.size() - 1).getAsJsonObject();
        assertEquals("dfh2_lenses", texture.get("id").getAsString());
        assertEquals("emissive", texture.get("render_mode").getAsString());
        String source = texture.get("source").getAsString();
        byte[] png = Base64.getDecoder().decode(source.substring(source.indexOf(',') + 1));
        var image = ImageIO.read(new ByteArrayInputStream(png));
        assertEquals(0x2afcfdff, image.getRGB(23, 7), "white headlamp core");
        // Two 5x9 faces on one sheet. The leading face lights only the lower lens, the
        // trailing face only the upper lens. Higher nonzero alpha means dimmer emission.
        for (int y = 4; y <= 6; y++) {
            for (int x = 2; x <= 4; x++) {
                int marker = image.getRGB(x + 8, y) >>> 24;
                int lowBeam = image.getRGB(x, y + 4) >>> 24;
                assertEquals(x == 3 && y == 5 ? 42 : 80, lowBeam, "soften the low beam lens rim");
                assertEquals(117, marker, "retain the dim red marker");
                assertEquals(255, image.getRGB(x, y) >>> 24);
                assertEquals(255, image.getRGB(x + 8, y + 4) >>> 24);
            }
        }
    }

    private static void checkRoadAim(LightDefinition beam, boolean main) {
        // DFH2 places these model roots two blocks above ballast. Check the local beam axis on both
        // ballast and the raised rail/tie plane; the rendered brightness peak is measured in-game.
        double pitch = Math.toRadians(beam.rotation().x());
        double yaw = Math.toRadians(beam.rotation().y());
        double minimum = main ? 200.0 : 40.0;
        double maximum = main ? 250.0 : 50.0;
        assertTrue(beam.source().range() > maximum, beam.id() + " cutoff must follow the target");
        assertTrue(beam.daylightFactor() > 0 && beam.daylightFactor() <= .0001f);
        for (double surfaceHeight : List.of(0.0, 2.0 / 16.0)) {
            double height = 2.0 + beam.position().y() / 16.0 - surfaceHeight;
            double axis = height / Math.tan(pitch);
            double forward = -axis * Math.cos(yaw);
            assertTrue(forward >= minimum && forward <= maximum,
                    beam.id() + " axis meets the reference plane at " + forward + " blocks");
            double lateral = beam.position().x() / 16.0 + axis * Math.sin(yaw);
            if (main) {
                assertEquals(0, lateral, 1e-6, beam.id());
            } else {
                assertTrue(Math.abs(lateral) > .30 && Math.abs(lateral) < .85,
                        beam.id() + " pool should straddle the corresponding rail: x=" + lateral);
            }
        }
    }

    @Test
    void lampPanelsHaveOppositeDefaultsAndNoBlockLight() throws IOException {
        var blocks = DataJson.GSON.fromJson(Files.readString(
                PARCEL.resolve("data/kuayue/locomotives/dfh2/blocks.json")), JsonObject.class).getAsJsonArray("blocks");
        int checked = 0;
        for (var entry : blocks) {
            var block = entry.getAsJsonObject();
            String id = block.get("id").getAsString();
            if (!Set.of("kuayue:dfh2_cab", "kuayue:dfh2_head_end2").contains(id)) continue;
            assertEquals("dfh2_lamp_panel", block.get("type").getAsString());
            assertEquals(id.endsWith("_cab"), block.getAsJsonObject("params").get("initial_leading").getAsBoolean());
            assertFalse(block.has("properties") && block.getAsJsonObject("properties").has("light_emission"));
            checked++;
        }
        assertEquals(2, checked);
    }

    @Test
    void chimneyAttachesOneEmitter() throws IOException {
        var chimney = KsgBbModelLoader.loadGeometry(
                ResourceLocation.fromNamespaceAndPath("kuayue", "models/block/dfh2/dfh2_chimney.bbmodel"),
                Files.readString(MODELS.resolve("dfh2/dfh2_chimney.bbmodel")));
        var chimneyComponents = (ModelComponentsData) chimney.getModelData();
        assertTrue(chimneyComponents != null && chimneyComponents.components().emitters().size() == 1);
    }
}
