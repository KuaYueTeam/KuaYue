package cn.kycraft.kuayue.parts;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import cn.kycraft.lattice.registration.data_driven.json.DataJson;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UndebuggedVehicleTooltipsTest {

    private static final Path PACK = Path.of("resources/packs/kuayue-preset-meter-gauge/parcels");

    @Test
    void coversEveryBlockOfTheFiveVehiclesAndNothingElse() throws IOException {
        Set<String> expected = new HashSet<>();
        collectBlockIds(PACK.resolve("dfh21/data/kuayue/locomotives/dfh21/blocks.json"), expected);
        collectBlockIds(PACK.resolve("gc220ii/data/kuayue/locomotives/gc220ii/blocks.json"), expected);
        collectBlockIds(PACK.resolve("meter_freight/data/kuayue/carriages/meter_freight/blocks.json"), expected);

        assertEquals(69, expected.size());
        assertEquals(
                expected,
                UndebuggedVehicleTooltips.UNDEBUGGED_BLOCKS.stream().map(ResourceLocation::toString)
                        .collect(java.util.stream.Collectors.toSet())
        );
    }

    @Test
    void appendsTheTemporaryNoteOnlyToAffectedVehicleBlockItems() {
        List<String> affected = List.of(
                "kuayue:dfh21_head",
                "kuayue:dfh21_collision_part",
                "kuayue:gc220ii_head_1",
                "kuayue:gc220ii_floor_ladder",
                "kuayue:c31_floor",
                "kuayue:c31_door_part",
                "kuayue:n31_sideboard",
                "kuayue:p31_roof",
                "kuayue:31_freight_floor"
        );
        Component expectedLine = Component.translatable(UndebuggedVehicleTooltips.TOOLTIP_KEY);
        for (String id : affected) {
            Item item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
            assertNotNull(item, id);
            assertTrue(
                    new ItemStack(item).getTooltipLines(Item.TooltipContext.EMPTY, null, TooltipFlag.NORMAL)
                            .stream().anyMatch(line -> line.getString().equals(expectedLine.getString())),
                    id
            );
        }

        for (String id : List.of("kuayue:floor_m1", "kuayue:dfh21_bogey")) {
            Item item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
            if (item == null) {
                continue;
            }
            assertFalse(
                    new ItemStack(item).getTooltipLines(Item.TooltipContext.EMPTY, null, TooltipFlag.NORMAL)
                            .stream().anyMatch(line -> line.getString().equals(expectedLine.getString())),
                    id
            );
        }
    }

    @Test
    void translationKeysExistInAllLocales() throws IOException {
        for (String locale : List.of("zh_cn", "en_us", "ja_jp")) {
            JsonObject translations = DataJson.GSON.fromJson(
                    Files.readString(Path.of("resources/common/lang/" + locale + ".json")),
                    JsonObject.class
            );
            assertTrue(translations.has(UndebuggedVehicleTooltips.TOOLTIP_KEY), locale);
        }
    }

    @Test
    void runningGearTabsUseUndebuggedVehicleIcons() {
        assertTabIcon("kuayue:kuayue_carriage", "kuayue:gc220ii_head_1");
        assertTabIcon("kuayue:kuayue_freight", "kuayue:c31_floor");
        assertTabIcon("kuayue:kuayue_loco", "kuayue:dfh21_head");
        assertTabIcon("kuayue:kuayue_main", "kuayue:blueprint_table");
        assertTabIcon("kuayue:kuayue_diet", "kuayue:train_diet_1");
    }

    private static void assertTabIcon(String tabId, String expectedItemId) {
        CreativeModeTab tab = BuiltInRegistries.CREATIVE_MODE_TAB.get(ResourceLocation.parse(tabId));
        assertNotNull(tab, tabId);
        assertEquals(expectedItemId, BuiltInRegistries.ITEM.getKey(tab.getIconItem().getItem()).toString());
    }

    private static void collectBlockIds(Path file, Set<String> target) throws IOException {
        JsonObject root = DataJson.GSON.fromJson(Files.readString(file), JsonObject.class);
        for (JsonElement element : root.getAsJsonArray("blocks")) {
            target.add(element.getAsJsonObject().get("id").getAsString());
        }
    }
}
