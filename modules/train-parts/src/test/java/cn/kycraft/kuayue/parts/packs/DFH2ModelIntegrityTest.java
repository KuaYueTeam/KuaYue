package cn.kycraft.kuayue.parts.packs;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import cn.kycraft.lattice.registration.data_driven.json.DataJson;
import cn.kycraft.lattice.rendering.models.mc.typo.bbmodel.KsgBbModelLoader;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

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
    void headlightsAndChimneyAttachLatticeModelComponents() throws IOException {
        var cab = KsgBbModelLoader.loadGeometry(
                ResourceLocation.fromNamespaceAndPath("kuayue", "models/block/dfh2/dfh2_cab.bbmodel"),
                Files.readString(MODELS.resolve("dfh2/dfh2_cab.bbmodel")));
        var cabComponents = (cn.kycraft.lattice.rendering.models.mc.component.ModelComponentsData) cab.getModelData();
        assertTrue(cabComponents != null
                && cabComponents.components().lights().size() == 10
                && cabComponents.components().emitters().isEmpty());

        var head2 = KsgBbModelLoader.loadGeometry(
                ResourceLocation.fromNamespaceAndPath("kuayue", "models/block/dfh2/dfh2_head_end2.bbmodel"),
                Files.readString(MODELS.resolve("dfh2/dfh2_head_end2.bbmodel")));
        var head2Components = (cn.kycraft.lattice.rendering.models.mc.component.ModelComponentsData) head2.getModelData();
        assertTrue(head2Components != null
                && head2Components.components().lights().size() == 10
                && head2Components.components().emitters().isEmpty());

        var chimney = KsgBbModelLoader.loadGeometry(
                ResourceLocation.fromNamespaceAndPath("kuayue", "models/block/dfh2/dfh2_chimney.bbmodel"),
                Files.readString(MODELS.resolve("dfh2/dfh2_chimney.bbmodel")));
        var chimneyComponents = (cn.kycraft.lattice.rendering.models.mc.component.ModelComponentsData) chimney.getModelData();
        assertTrue(chimneyComponents != null && chimneyComponents.components().emitters().size() == 1);
    }
}
