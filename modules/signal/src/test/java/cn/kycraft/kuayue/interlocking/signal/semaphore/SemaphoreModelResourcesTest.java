package cn.kycraft.kuayue.interlocking.signal.semaphore;

import cn.kycraft.lattice.rendering.models.mc.component.ModelComponents;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class SemaphoreModelResourcesTest {
    private static final Path MODELS = Path.of("src/main/resources/assets/kuayue/models/semaphore");

    @Test
    void everyBlockbenchModelUsesCurrentExtensionKeys() throws Exception {
        try (var files = Files.walk(MODELS)) {
            var models = files.filter(p -> p.toString().endsWith(".bbmodel")).toList();
            assertFalse(models.isEmpty());
            for (var path : models) {
                var text = Files.readString(path);
                var json = JsonParser.parseString(text).getAsJsonObject();
                var groups = json.getAsJsonArray("groups");
                assertNotNull(groups, path.toString());
                for (var element : groups) {
                    var group = element.getAsJsonObject();
                    assertTrue(group.has("lattice_components"), path.toString());
                    assertTrue(group.has("lattice_bone"), path.toString());
                }
            }
        }
    }

    @Test
    void lightAndIndicatorMetadataReachTheLatticeLoader() throws Exception {
        var light = components("semaphore_light.bbmodel");
        assertFalse(light.isEmpty());
        assertEquals(6, light.lights().size());
        assertTrue(light.lights().stream().anyMatch(l ->
                l.source().color().blue() > .8f && l.source().color().red() > .45f && l.source().color().green() < .55f));
        assertTrue(light.lights().stream().allMatch(l -> l.anchorName().startsWith("lattice_light:")));
        var skeleton = light.createSkeleton();
        assertTrue(Arrays.stream(skeleton.getBones()).map(b -> b.getName()).collect(Collectors.toSet())
                .containsAll(Set.of("frame", "light")));
        var indicator = components("semaphore_indicator_mount.bbmodel");
        assertFalse(indicator.isEmpty());
        assertTrue(indicator.createSkeleton().getBones().length > 0);
    }

    private static ModelComponents components(String name) throws Exception {
        var model = JsonParser.parseString(Files.readString(MODELS.resolve(name))).getAsJsonObject();
        assertTrue(model.has(ModelComponents.KEY), name);
        return ModelComponents.parse(model.get(ModelComponents.KEY));
    }
}
