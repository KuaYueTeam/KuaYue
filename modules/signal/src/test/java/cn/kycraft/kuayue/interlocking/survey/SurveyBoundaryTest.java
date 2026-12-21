package cn.kycraft.kuayue.interlocking.survey;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;

/** Keep persistence types from becoming an editing or query API again. */
class SurveyBoundaryTest {
    @Test
    void onlyStorageAndTransportAdaptersMayDependOnNbt() throws Exception {
        var adapters =
                Set.of(
                        "SurveyDocumentCodec.java",
                        "PaperArchive.java",
                        "BoundaryArchive.java",
                        "LineCardCodec.java",
                        "PlayerRoutePreferences.java",
                        "StockPreviewTransport.java");
        var forbidden =
                Pattern.compile(
                        "SurveyDocumentCodec\\.|net\\.minecraft\\.nbt|\\b(?:CompoundTag|ListTag|ExternalNbtView|NbtOps|NbtIo|getPersistentData)\\b");
        var root = Path.of("src/main/java/cn/kycraft/kuayue/interlocking/survey");
        assertTrue(Files.isDirectory(root), "Survey source tree must be checked");
        try (var files = Files.walk(root)) {
            var violations =
                    files.filter(p -> p.toString().endsWith(".java"))
                            .filter(p -> !adapters.contains(p.getFileName().toString()))
                            .filter(
                                    p -> {
                                        try {
                                            var source =
                                                    Files.readString(p)
                                                            .replaceAll(
                                                                    "(?s)/\\*.*?\\*/|//[^\\r\\n]*",
                                                                    "");
                                            return forbidden.matcher(source).find();
                                        } catch (java.io.IOException e) {
                                            throw new java.io.UncheckedIOException(e);
                                        }
                                    })
                            .toList();
            assertEquals(List.of(), violations, "NBT belongs at storage/transport boundaries");
        }
    }
}
