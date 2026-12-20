package cn.kycraft.kuayue.driving.workspace;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;

import org.junit.jupiter.api.Test;

import java.nio.file.*;
import java.util.regex.Pattern;

class WorkspaceLanguageTest {
    @Test
    void workspaceLanguagesHaveTheSameKeysAndPlaceholders() throws Exception {
        var source = Path.of("resources/system/driving/lang");
        var chinese =
                JsonParser.parseString(Files.readString(source.resolve("zh_cn.json")))
                        .getAsJsonObject();
        var english =
                JsonParser.parseString(Files.readString(source.resolve("en_us.json")))
                        .getAsJsonObject();
        assertEquals(chinese.keySet(), english.keySet());
        var placeholders = Pattern.compile("%(?:[0-9]+\\$)?[sd]");
        for (var key : english.keySet()) {
            if (!key.startsWith("screen.kuayue.") && !key.startsWith("workspace.kuayue.")) continue;
            assertFalse(english.get(key).getAsString().isBlank(), key);
            assertEquals(
                    placeholders.matcher(chinese.get(key).getAsString()).results().count(),
                    placeholders.matcher(english.get(key).getAsString()).results().count(),
                    key);
        }
        for (var kind : cn.kycraft.kuayue.driving.data.LkjProjectEdits.Kind.values()) {
            for (var field : cn.kycraft.kuayue.driving.data.LkjRecordSchema.fields(kind)) assertTrue(english.has(field.labelKey()), field.labelKey());
            String name = kind.name().toLowerCase(java.util.Locale.ROOT);
            assertTrue(english.has("screen.kuayue.compiler.kind." + name));
            for (int i = 0; i < cn.kycraft.kuayue.driving.data.LkjRecordSchema.fields(kind).size(); i++)
                assertTrue(english.has("screen.kuayue.compiler.field." + name + "." + i));
        }
        var keyPattern = Pattern.compile("\"((?:screen|workspace)\\.kuayue\\.[^\"]+)\"");
        try (var paths = Files.walk(Path.of("src/main/java"))) {
            for (var path : paths.filter(p -> p.toString().endsWith(".java")).toList()) {
                for (var match : keyPattern.matcher(Files.readString(path)).results().toList()) {
                    if (match.group(1).endsWith(".")) continue;
                    assertTrue(english.has(match.group(1)), path + " " + match.group(1));
                }
            }
        }
    }
}
