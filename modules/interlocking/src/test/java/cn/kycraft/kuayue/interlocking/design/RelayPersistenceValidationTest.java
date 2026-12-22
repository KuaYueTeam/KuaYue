package cn.kycraft.kuayue.interlocking.design;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.survey.*;

import com.google.gson.*;

import net.minecraft.nbt.*;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;

class RelayPersistenceValidationTest {
    private RelayPlan plan() {
        return new RelayPlan(
                new InterlockingProject(
                        List.of(SurveyFixtures.station()), new InterlockingProject.Edits()));
    }

    @Test
    void aDrawingLeftInAPrinterCanBeRecoveredAfterCacheEvictionAndSave() {
        var world = new RelayWorld();
        var plan = plan();
        String dimension = "minecraft:overworld";
        for (int i = 0; i <= RelayWorld.MAX_UNPLACED_PLANTS; i++) {
            var id = new UUID(1, i);
            world.plants.put(id, new RelayPlant(id, "Qinghe", dimension, plan, "hash" + i));
        }
        world.archiveUnplaced();
        assertFalse(world.plants.containsKey(new UUID(1, 0)));
        var restored = RelayWorld.load(world.save(new CompoundTag(), null), null);
        var first = restored.resolve(new UUID(1, 0));
        assertEquals("hash0", first.contentHash);
        assertSame(first, restored.existing(dimension, "hash0"));
        assertEquals(new UUID(1, 1), restored.existing(dimension, "hash1").id);
        assertEquals(RelayWorld.MAX_UNPLACED_PLANTS + 1,
                restored.save(new CompoundTag(), null).getList("Plants", Tag.TAG_COMPOUND).size());
    }

    @Test
    void foreignWiringAndNonCoilStateCannotBeImported() {
        var plant = new RelayPlant(UUID.randomUUID(), "local", "minecraft:overworld", plan());
        var wire = plant.save();
        wire.getCompound("Ports").putUUID("foreign", UUID.randomUUID());
        assertThrows(IllegalArgumentException.class, () -> RelayPlant.load(wire));
        var relay = plant.save();
        relay.getCompound("Values").putBoolean("foreign/@permit", true);
        assertThrows(IllegalArgumentException.class, () -> RelayPlant.load(relay));
    }

    @Test
    void badPlantIsInactiveAndItsOriginalDataSurvivesRepeatedSaves() {
        var good = new RelayPlant(UUID.randomUUID(), "Good", "minecraft:overworld", plan()).save();
        var bad = good.copy();
        bad.putUUID("Id", UUID.randomUUID());
        bad.putString("Name", "Unsupported");
        bad.getCompound("Definition").putInt("Version", 999);
        var malformed = new CompoundTag();
        malformed.putString("Name", "Broken");
        var records = new ListTag();
        records.add(bad);
        records.add(good);
        records.add(malformed);
        var root = new CompoundTag();
        root.put("Plants", records);
        var initial = assertDoesNotThrow(() -> RelayWorld.load(root, null));
        var world = initial;
        assertEquals(Set.of(good.getUUID("Id")), world.plants.keySet());
        bad.putString("Name", "Changed outside loader");
        for (int i = 0; i < 2; i++) {
            world.setDirty();
            var saved = world.save(new CompoundTag(), null);
            var entries = saved.getList("Plants", Tag.TAG_COMPOUND);
            assertEquals(3, entries.size());
            assertTrue(entries.contains(malformed));
            assertTrue(
                    entries.stream()
                            .anyMatch(
                                    tag ->
                                            ((CompoundTag) tag)
                                                    .getString("Name")
                                                    .equals("Unsupported")));
            world = RelayWorld.load(saved, null);
            assertEquals(Set.of(good.getUUID("Id")), world.plants.keySet());
        }
    }

    @Test
    void duplicateIdentityDoesNotReplaceOrEraseEitherRecord() {
        var good = new RelayPlant(UUID.randomUUID(), "First", "minecraft:overworld", plan()).save();
        var duplicate = good.copy();
        duplicate.putString("Name", "Duplicate");
        var records = new ListTag();
        records.add(good);
        records.add(duplicate);
        var root = new CompoundTag();
        root.put("Plants", records);
        var world = RelayWorld.load(root, null);
        assertEquals("First", world.plants.get(good.getUUID("Id")).name);
        assertTrue(
                world.save(new CompoundTag(), null)
                        .getList("Plants", Tag.TAG_COMPOUND)
                        .contains(duplicate));
    }

    private void reject(Consumer<JsonObject> change) {
        var tag = RelayPlanCodec.encode(plan());
        var json =
                JsonParser.parseString(
                                new String(tag.getByteArray("Definition"), StandardCharsets.UTF_8))
                        .getAsJsonObject();
        change.accept(json);
        tag.putByteArray("Definition", json.toString().getBytes(StandardCharsets.UTF_8));
        assertThrows(IllegalArgumentException.class, () -> RelayPlanCodec.decode(tag));
    }

    @Test
    void rejectsInvalidRackReferencesAndSocketCopies() {
        reject(
                json -> {
                    var racks = json.getAsJsonObject("rackOf");
                    racks.addProperty(
                            racks.keySet().iterator().next(), json.get("racks").getAsInt());
                });
        reject(
                json ->
                        json.getAsJsonArray("sockets")
                                .get(0)
                                .getAsJsonObject()
                                .addProperty("copy", 3));
        reject(
                json ->
                        json.getAsJsonArray("sockets")
                                .get(0)
                                .getAsJsonObject()
                                .addProperty("rack", -1));
    }

    @Test
    void rejectsMissingRowsUnknownOperationsAndMissingReferences() {
        reject(
                json ->
                        json.getAsJsonArray("coils")
                                .get(0)
                                .getAsJsonArray()
                                .get(1)
                                .getAsJsonObject()
                                .add("rows", new JsonArray()));
        reject(
                json ->
                        json.getAsJsonArray("coils")
                                .get(0)
                                .getAsJsonArray()
                                .get(1)
                                .getAsJsonObject()
                                .getAsJsonObject("out")
                                .addProperty("op", "BOGUS"));
        reject(json -> json.remove("network"));
        reject(
                json ->
                        json.getAsJsonObject("schemas")
                                .remove(
                                        json.getAsJsonObject("schemas")
                                                .keySet()
                                                .iterator()
                                                .next()));
    }

    @Test
    void currentCompiledDefinitionRoundTripsAndRuns() {
        var original = plan();
        var restored = RelayPlanCodec.decode(RelayPlanCodec.encode(original));
        assertEquals(original.definition(), restored.definition());
        var runtime = new RelayRuntime(restored);
        runtime.installed.set(0, restored.list.size());
        Arrays.fill(runtime.islands, 0);
        assertDoesNotThrow(() -> runtime.tick(0));
        assertEquals("", runtime.fault);
    }

    @Test
    void intervalAndLargeStationProductsRoundTripWithoutAuthoringCompilation() throws Exception {
        var projects = new ArrayList<InterlockingProject>();
        projects.add(
                new InterlockingProject(
                        SurveyFixtures.papers(false), new InterlockingProject.Edits()));
        projects.add(RelayPlantTest.station("清河列车进路"));
        projects.add(RelayPlantTest.station("清河调车与二方向"));
        for (var project : projects) {
            var original = new RelayPlan(project);
            var encoded = RelayPlanCodec.encode(original);
            encoded.remove("Source");
            var restored = RelayPlanCodec.decode(encoded);
            assertEquals(original.definition(), restored.definition());
            var runtime = new RelayRuntime(restored);
            runtime.installed.set(0, restored.list.size());
            Arrays.fill(runtime.islands, 0);
            for (var id : restored.terminals) runtime.endpoints.put(id, 0);
            assertDoesNotThrow(() -> runtime.tick(0));
            assertEquals("", runtime.fault);
        }
    }
}
