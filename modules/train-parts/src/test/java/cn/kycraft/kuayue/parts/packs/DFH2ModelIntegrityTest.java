package cn.kycraft.kuayue.parts.packs;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import cn.kycraft.lattice.registration.data_driven.json.DataJson;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import cn.kycraft.lattice.rendering.models.mc.component.ModelComponentsData;
import cn.kycraft.lattice.rendering.models.mc.typo.bbmodel.KsgBbModelLoader;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
            String modelRef = block.getAsJsonObject("block_entity").getAsJsonObject("params")
                    .get("model").getAsString();
            ResourceLocation id = ResourceLocation.parse(modelRef);
            var model = KsgBbModelLoader.loadGeometry(id, Files.readString(
                    PARCEL.resolve("assets/kuayue").resolve(id.getPath())));
            assertTrue(model.getAnimations().contains(clip), () -> id + " lacks clip " + clip);
            checked++;
        }
        assertTrue(checked > 0);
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
        assertEquals(leading, bones.get("low_beam_lenses").isVisible());
        assertEquals(!leading, bones.get("marker_lenses").isVisible());
        var data = (ModelComponentsData) model.getModelData();
        var lights = data.components().lights();
        assertTrue(data.components().emitters().isEmpty());
        assertEquals(4, lights.size());
        assertEquals(Set.of(part + "_headlight_top_beam", part + "_headlight_top_glow",
                        part + "_lowbeam_left_beam", part + "_lowbeam_right_beam"),
                lights.stream().map(light -> light.id()).collect(Collectors.toSet()));
        var main = lights.stream().filter(light -> light.id().endsWith("_top_beam")).findFirst().orElseThrow();
        for (var light : lights) {
            if (light.id().endsWith("_beam")) {
                assertEquals(LightSource.Type.SPOT, light.source().type());
                assertTrue(light.rotation().x() > 0, light.id());
            }
            if (light.id().contains("_lowbeam_")) {
                assertTrue(light.rotation().x() > light.source().outerAngle(), "keep the upper edge below horizontal");
                assertTrue(light.source().range() >= 20 && light.source().range() < main.source().range());
                assertTrue(light.source().intensity() > 0 && light.source().intensity() < main.source().intensity());
            }
        }

        var textures = DataJson.GSON.fromJson(json, JsonObject.class).getAsJsonArray("textures");
        var texture = textures.get(textures.size() - 1).getAsJsonObject();
        assertEquals("dfh2_lenses", texture.get("id").getAsString());
        assertEquals("emissive", texture.get("render_mode").getAsString());
        String source = texture.get("source").getAsString();
        byte[] png = Base64.getDecoder().decode(source.substring(source.indexOf(',') + 1));
        var image = ImageIO.read(new ByteArrayInputStream(png));
        // Two 5x9 faces on one sheet. The leading face lights only the lower lens, the
        // trailing face only the upper lens. Higher nonzero alpha means dimmer emission.
        for (int y = 4; y <= 6; y++) {
            for (int x = 2; x <= 4; x++) {
                int marker = image.getRGB(x + 8, y) >>> 24;
                int lowBeam = image.getRGB(x, y + 4) >>> 24;
                assertTrue(lowBeam > 0 && lowBeam < marker && marker < 255, part);
                assertEquals(255, image.getRGB(x, y) >>> 24);
                assertEquals(255, image.getRGB(x + 8, y + 4) >>> 24);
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
