package cn.kycraft.kuayue.creative;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KuaYueCreativeTabsTest {

    @Test
    void tabsResolveToTheirModIds() {
        assertEquals("kuayue:kuayue_main", KuaYueCreativeTabs.KUAYUE_MAIN_TAB.resolveId().toString());
        assertEquals("kuayue:kuayue_diet", KuaYueCreativeTabs.KUAYUE_DIET_TAB.resolveId().toString());
    }

    @Test
    void tabTitleKeysAreTranslated() throws IOException {
        assertTranslation("zh_cn.json", "跨越", "跨越·餐饮");
        assertTranslation("en_us.json", "Kuayue", "Kuayue·Catering");
        assertTranslation("ja_jp.json", "跨越", "跨越·餐饮");
    }

    private static void assertTranslation(String file, String main, String diet) throws IOException {
        Path path = Path.of("resources", "core", "lang", file);
        assertTrue(Files.isRegularFile(path), "missing lang file " + path);
        JsonObject json = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
        assertTrue(json.has(KuaYueCreativeTabs.MAIN_TITLE_KEY), file + " lacks " + KuaYueCreativeTabs.MAIN_TITLE_KEY);
        assertTrue(json.has(KuaYueCreativeTabs.DIET_TITLE_KEY), file + " lacks " + KuaYueCreativeTabs.DIET_TITLE_KEY);
        assertEquals(main, json.get(KuaYueCreativeTabs.MAIN_TITLE_KEY).getAsString());
        assertEquals(diet, json.get(KuaYueCreativeTabs.DIET_TITLE_KEY).getAsString());
    }
}
