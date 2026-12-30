package cn.kycraft.kuayue.content.creative_tab;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.io.ByteArrayInputStream;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CreativeSchematicFilesTest {

    private static final byte[] BLUEPRINT = "blueprint-a".getBytes(StandardCharsets.UTF_8);

    @Test
    void fileNamesAreUniquePerPackAndParcelRoot() {
        String first = CreativeSchematicFiles.quickSchematicFileName(
                "pack-a", "parcel-a", "dfh_2.nbt", BLUEPRINT);
        String second = CreativeSchematicFiles.quickSchematicFileName(
                "pack-a", "parcel-b", "dfh_2.nbt", BLUEPRINT);
        String third = CreativeSchematicFiles.quickSchematicFileName(
                "pack-b", "parcel-a", "dfh_2.nbt", BLUEPRINT);

        assertNotNull(first);
        assertNotNull(second);
        assertNotNull(third);
        assertNotEquals(first, second);
        assertNotEquals(first, third);
        assertNotEquals(second, third);
    }

    @Test
    void fileNamesAreDeterministicAndContentAddressed() {
        String first = CreativeSchematicFiles.quickSchematicFileName(
                "pack-a", "parcel-a", "nested/dfh_2.nbt", BLUEPRINT);
        String same = CreativeSchematicFiles.quickSchematicFileName(
                "pack-a", "parcel-a", "nested/dfh_2.nbt", BLUEPRINT.clone());
        String changed = CreativeSchematicFiles.quickSchematicFileName(
                "pack-a", "parcel-a", "nested/dfh_2.nbt", "blueprint-b".getBytes(StandardCharsets.UTF_8));

        assertNotNull(first);
        assertEquals(first, same);
        assertNotNull(changed);
        assertNotEquals(first, changed);
    }

    @Test
    void fileNameIsSingleSegmentAndSafe() {
        StringBuilder longPath = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            longPath.append("目录/").append("segment_").append(i).append('/');
        }
        longPath.append("蓝图.nbt");
        String name = CreativeSchematicFiles.quickSchematicFileName(
                "pack/id", "parcel:id", longPath.toString(), BLUEPRINT);

        assertNotNull(name);
        assertTrue(name.startsWith("kuayue_"));
        assertTrue(name.endsWith(".nbt"));
        assertFalse(name.contains("/"));
        assertFalse(name.contains("\\"));
        assertFalse(name.contains(".."));
        assertTrue(name.length() <= 80, "unexpected file name length: " + name.length());
        assertTrue(name.matches("[A-Za-z0-9_.-]+"), name);
    }

    @Test
    void fileNameRejectsInvalidBlueprintPaths() {
        assertNull(CreativeSchematicFiles.quickSchematicFileName("pack", "parcel", null, BLUEPRINT));
        assertNull(CreativeSchematicFiles.quickSchematicFileName("pack", "parcel", "", BLUEPRINT));
        assertNull(CreativeSchematicFiles.quickSchematicFileName("pack", "parcel", "../escape.nbt", BLUEPRINT));
        assertNull(CreativeSchematicFiles.quickSchematicFileName("pack", "parcel", "nested/", BLUEPRINT));
        assertNull(CreativeSchematicFiles.quickSchematicFileName("pack", "parcel", "dfh_2.json", BLUEPRINT));
    }

    @Test
    void sha256HexMatchesFileNameHashPrefix() {
        String hash = CreativeSchematicFiles.sha256Hex(BLUEPRINT);
        assertEquals(64, hash.length());
        assertTrue(hash.matches("[0-9a-f]{64}"), hash);
        String name = CreativeSchematicFiles.quickSchematicFileName(
                "pack-a", "parcel-a", "nested/dfh_2.nbt", BLUEPRINT);
        assertNotNull(name);
        assertTrue(name.endsWith("_" + hash.substring(0, 16) + ".nbt"), name);
        assertNotEquals(
                hash,
                CreativeSchematicFiles.sha256Hex("blueprint-b".getBytes(StandardCharsets.UTF_8))
        );
    }

    @Test
    void writeIfNeededNeverOverwritesExistingUserFile(@TempDir Path tempDir) throws Exception {
        Path base = tempDir.toAbsolutePath().normalize();
        Path target = base.resolve("kuayue_existing.nbt").normalize();
        byte[] userBytes = "player-schematic".getBytes(StandardCharsets.UTF_8);
        Files.write(target, userBytes);

        assertFalse(CreativeSchematicFiles.writeIfNeeded(base, target, BLUEPRINT));
        assertArrayEquals(userBytes, Files.readAllBytes(target));

        assertTrue(CreativeSchematicFiles.writeIfNeeded(base, target, userBytes));
        assertArrayEquals(userBytes, Files.readAllBytes(target));
    }

    @Test
    void writeIfNeededCreatesNewFileAndReusesIdenticalContent(@TempDir Path tempDir) throws Exception {
        Path base = tempDir.toAbsolutePath().normalize();
        Path target = base.resolve("uploaded/player/kuayue_new.nbt").normalize();

        assertTrue(CreativeSchematicFiles.writeIfNeeded(base, target, BLUEPRINT));
        assertArrayEquals(BLUEPRINT, Files.readAllBytes(target));
        assertTrue(CreativeSchematicFiles.writeIfNeeded(base, target, BLUEPRINT.clone()));

        Path outside = tempDir.getParent().resolve("outside.nbt").normalize();
        assertFalse(CreativeSchematicFiles.writeIfNeeded(base, outside, BLUEPRINT));
        assertFalse(Files.exists(outside));
    }

    @Test
    void readBoundedAcceptsExactLimitAndRejectsLargerInput() throws Exception {
        byte[] exact = "12345678".getBytes(StandardCharsets.UTF_8);
        assertArrayEquals(
                exact,
                CreativeSchematicFiles.readBounded(new ByteArrayInputStream(exact), exact.length)
        );
        assertEquals(
                0,
                CreativeSchematicFiles.readBounded(new ByteArrayInputStream(new byte[0]), 0).length
        );
        assertNull(CreativeSchematicFiles.readBounded(new ByteArrayInputStream(exact), exact.length - 1));
        assertNull(CreativeSchematicFiles.readBounded(new ByteArrayInputStream(new byte[9]), 8));
    }
}
