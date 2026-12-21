package cn.kycraft.kuayue.provisions;

import cn.kycraft.kuayue.creative.KuaYueCreativeTabs;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ProvisionsCreativeTabTest {

    private static final Set<String> MEAL_BLOCKS = Set.of(
            "kuayue:train_diet_1",
            "kuayue:kua_cola",
            "kuayue:blue_bull",
            "kuayue:dried_instant_noodles",
            "kuayue:soaked_instant_noodles"
    );

    @Test
    void allProvisionsContentTargetsTheDietTab() throws IOException {
        String dietTab = KuaYueCreativeTabs.KUAYUE_DIET_TAB.resolveId().toString();
        assertEquals("kuayue:kuayue_diet", dietTab);

        Path path = Path.of("resources", "provisions", "data", "kuayue", "lattice_content", "provisions.json");
        JsonObject root = JsonParser.parseString(Files.readString(path)).getAsJsonObject();

        Map<String, String> groupTabs = new HashMap<>();
        for (JsonElement element : root.getAsJsonArray("registry_groups")) {
            JsonObject group = element.getAsJsonObject();
            String tab = group.getAsJsonObject("item_properties").get("tab").getAsString();
            assertEquals(dietTab, tab, "registry group " + group.get("id"));
            groupTabs.put(group.get("id").getAsString(), tab);
        }

        JsonArray blocks = root.getAsJsonArray("blocks");
        Set<String> blockIds = blocks.asList().stream()
                .map(element -> element.getAsJsonObject().get("id").getAsString())
                .collect(Collectors.toSet());
        assertEquals(MEAL_BLOCKS, blockIds);

        for (JsonElement element : blocks) {
            JsonObject block = element.getAsJsonObject();
            String group = block.get("registry_group").getAsString();
            assertEquals(dietTab, groupTabs.get(group), "block " + block.get("id"));
        }

        for (JsonElement element : root.getAsJsonArray("items")) {
            JsonObject item = element.getAsJsonObject();
            assertEquals(
                    dietTab,
                    item.getAsJsonObject("properties").get("tab").getAsString(),
                    "item " + item.get("id")
            );
        }
    }
}
