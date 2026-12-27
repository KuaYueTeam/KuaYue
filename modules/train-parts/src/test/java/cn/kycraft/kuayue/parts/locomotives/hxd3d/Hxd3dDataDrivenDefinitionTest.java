package cn.kycraft.kuayue.parts.locomotives.hxd3d;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import cn.kycraft.lattice.registration.data_driven.json.DataJson;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Hxd3dDataDrivenDefinitionTest {
    private static final Path ROOT = Path.of(
            "resources/packs/kuayue-preset-hxd/parcels/hxd3d"
    );
    private static final Path INDEX = ROOT.resolve(
            "data/kuayue/lattice/data_driven/hxd3d.json"
    );
    private static final Path GROUPS = ROOT.resolve(
            "data/kuayue/locomotives/hxd3d/groups.json"
    );
    private static final Path BLOCKS = ROOT.resolve(
            "data/kuayue/locomotives/hxd3d/blocks.json"
    );
    private static final Map<String, String> EXPECTED_TYPES = Map.ofEntries(
            Map.entry("door_cabin_hxd3d", "train_panel_clip_door"),
            Map.entry("floor_hxd3d", "height_slab"),
            Map.entry("head_hxd3d", "full_shape_directional"),
            Map.entry("hxd3d_cowcatcher", "hxd3d_cowcatcher"),
            Map.entry("hxd3d_pantograph", "single_arm_pantograph"),
            Map.entry("hxd3d_carport", "slab_top"),
            Map.entry("hxd3d_carport_center", "slab_top"),
            Map.entry("hxd3d_underbody_equip", "slab"),
            Map.entry("panel_hexie_hxd3d", "train_panel"),
            Map.entry("hxd3d_panel_bottom", "train_panel"),
            Map.entry("panel_logo_num_hxd3d", "train_panel"),
            Map.entry("hxd3d_panel_middle", "train_panel"),
            Map.entry("hxd3d_panel_transit", "train_hinge_panel"),
            Map.entry("hxd3d_panel_transit_2", "train_hinge_panel")
    );

    @Test
    void hxd3dIndexRegistersItsGroupAndEveryBodyBlock() throws IOException {
        JsonObject index = readJson(INDEX);
        assertEquals(
                List.of(
                        "locomotives/hxd3d/groups.json",
                        "locomotives/hxd3d/blocks.json",
                        "bogeys/hxd3d.json",
                        "trains/hxd3d.json"
                ),
                strings(index.getAsJsonArray("on_register"))
        );

        JsonObject groups = readJson(GROUPS);
        JsonObject group = groups.getAsJsonArray("registry_groups")
                .get(0)
                .getAsJsonObject();
        assertEquals("kuayue:hxd3d_panels", group.get("id").getAsString());
        assertEquals(
                "kuayue:kuayue_loco",
                group.getAsJsonObject("item_properties").get("tab").getAsString()
        );
        assertEquals(
                8,
                group.getAsJsonObject("item_properties").get("stacks_to").getAsInt()
        );
        assertEquals(
                "red",
                group.getAsJsonObject("properties").get("map_color").getAsString()
        );

        Map<String, String> actualTypes = readJson(BLOCKS)
                .getAsJsonArray("blocks")
                .asList()
                .stream()
                .map(JsonElement::getAsJsonObject)
                .collect(Collectors.toMap(
                        block -> block.get("id").getAsString().substring("kuayue:".length()),
                        block -> block.get("type").getAsString(),
                        (left, right) -> {
                            throw new AssertionError("Duplicate HXD3D block");
                        }
                ));
        assertEquals(EXPECTED_TYPES, actualTypes);
    }

    @Test
    void everyHxd3dBodyBlockKeepsItsExistingClientResources() {
        Set<String> missing = EXPECTED_TYPES.keySet().stream()
                .flatMap(id -> List.of(
                        ROOT.resolve("blockstates").resolve(id + ".json"),
                        ROOT.resolve("models/item").resolve(id + ".json")
                ).stream())
                .filter(path -> !Files.isRegularFile(path))
                .map(Path::toString)
                .collect(Collectors.toSet());

        assertTrue(missing.isEmpty(), () -> "Missing HXD3D resources: " + missing);
    }

    @Test
    void pantographRendersItsOwnFivePartsInBothPositionsAndAllFacings() throws IOException {
        String path = "block/hxd3d/pantograph/";
        JsonObject variants = readJson(ROOT.resolve("blockstates/hxd3d_pantograph.json")).getAsJsonObject("variants");
        for (boolean open : List.of(false, true)) {
            String pose = path + (open ? "raised" : "lowered");
            for (boolean recessed : List.of(false, true)) {
                int rotation = 0;
                for (String facing : List.of("south", "west", "north", "east")) {
                    String key = "open=" + open + ",recessed=" + recessed + ",facing=" + facing;
                    JsonObject variant = variants.getAsJsonObject(key);
                    String suffix = recessed ? "" : "_on_block";
                    assertEquals("kuayue:" + pose + suffix, variant.get("model").getAsString());
                    assertEquals(rotation, variant.has("y") ? variant.get("y").getAsInt() : 0);
                    rotation += 90;
                }
            }
            JsonObject full = readJson(ROOT.resolve("models/" + pose + "_on_block.json"));
            assertEquals("kuayue:" + pose, full.get("parent").getAsString());
            assertEquals(0.5f, full.getAsJsonObject("transform").getAsJsonArray("translation").get(1).getAsFloat());
            JsonObject model = readJson(ROOT.resolve("models/" + pose + ".json"));
            assertEquals("neoforge:composite", model.get("loader").getAsString());
            JsonObject children = model.getAsJsonObject("children");
            for (String part : List.of("base", "large_arm", "pull_rod", "small_arm", "bow_head")) {
                String parent = path + "hxd3d_panto_" + part;
                assertEquals("kuayue:" + parent, children.getAsJsonObject(part).get("parent").getAsString());
                assertTrue(Files.isRegularFile(ROOT.resolve("models/" + parent + ".json")));
            }
        }
    }

    private static JsonObject readJson(Path path) throws IOException {
        assertTrue(Files.isRegularFile(path), () -> "Missing file " + path);
        return DataJson.GSON.fromJson(Files.readString(path), JsonObject.class);
    }

    private static List<String> strings(com.google.gson.JsonArray array) {
        return array.asList().stream()
                .map(JsonElement::getAsString)
                .toList();
    }
}
