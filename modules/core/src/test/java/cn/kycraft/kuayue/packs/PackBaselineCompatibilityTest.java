package cn.kycraft.kuayue.packs;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

class PackBaselineCompatibilityTest {
    @Test
    void bundledPresetsAcceptConfiguredModVersions() throws IOException {
        Path root = repositoryRoot();
        var presets = readManifests(root.resolve("modules/train-parts/resources/packs"));
        assertTrue(presets.containsKey("kuayue-preset-running-gear"));
        assertCompatible(presets, presets, configuredVersions(root));
    }

    @Test
    void examplePacksAcceptConfiguredModVersions() throws IOException {
        Path root = repositoryRoot();
        var examples = readManifests(root.resolve("examples/packs"));
        assertFalse(examples.isEmpty());
        var known = readManifests(root.resolve("modules/train-parts/resources/packs"));
        for (var example : examples.values()) {
            assertNull(known.put(example.id(), example), "Duplicate pack id: " + example.id());
        }
        assertCompatible(examples, known, configuredVersions(root));
    }

    private static void assertCompatible(
            Map<String, PackManifest> targets,
            Map<String, PackManifest> known,
            Map<String, String> versions
    ) {
        for (var manifest : targets.values()) {
            var result = PackDependencyCheck.check(
                    manifest, known, known.keySet(), versions, VersionComparator.semantic());
            assertTrue(result.satisfied(), () -> manifest.id() + " rejects configured baseline "
                    + versions + ": missing mods " + result.missingMods()
                    + ", missing packs " + result.missingPacks());
        }
    }

    private static Map<String, PackManifest> readManifests(Path directory) throws IOException {
        Map<String, PackManifest> manifests = new LinkedHashMap<>();
        try (var children = Files.list(directory)) {
            for (var child : children.filter(Files::isDirectory).sorted().toList()) {
                var manifest = PackManifest.parse(Files.readString(child.resolve("pack.json")));
                assertNull(manifests.put(manifest.id(), manifest), "Duplicate pack id: " + manifest.id());
            }
        }
        return manifests;
    }

    private static Map<String, String> configuredVersions(Path root) throws IOException {
        Properties mod = properties(root.resolve("gradle.properties"));
        Properties library = properties(root.resolve("../KasugaLibNext/gradle.properties"));
        return Map.of(
                "minecraft", mod.getProperty("minecraft_version"),
                "neoforge", mod.getProperty("neo_version"),
                "kuayue", mod.getProperty("mod_version"),
                "kasuga_lib", library.getProperty("mod_version"),
                "create", mod.getProperty("create_version").split("-", 2)[0]
        );
    }

    private static Properties properties(Path path) throws IOException {
        Properties properties = new Properties();
        try (var reader = Files.newBufferedReader(path)) {
            properties.load(reader);
        }
        return properties;
    }

    private static Path repositoryRoot() {
        for (Path path = Path.of("").toAbsolutePath(); path != null; path = path.getParent()) {
            if (Files.isDirectory(path.resolve("modules/train-parts/resources/packs"))) {
                return path;
            }
        }
        throw new IllegalStateException("KuaYue source tree not found from test working directory");
    }
}
