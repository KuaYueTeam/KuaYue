package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.storage.RailwayNbt;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.survey.*;

import net.minecraft.nbt.*;

import org.junit.jupiter.api.Test;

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
        bad.getCompound("Definition").putInt("SchemaVersion", 999);
        var malformed = new CompoundTag();
        malformed.putString("Name", "Broken");
        var records = new ListTag();
        records.add(bad);
        records.add(good);
        records.add(malformed);
        var root = new CompoundTag();
        RailwayNbt.stamp(root);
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
        RailwayNbt.stamp(root);
        root.put("Plants", records);
        var world = RelayWorld.load(root, null);
        assertEquals("First", world.plants.get(good.getUUID("Id")).name);
        assertTrue(
                world.save(new CompoundTag(), null)
                        .getList("Plants", Tag.TAG_COMPOUND)
                        .contains(duplicate));
    }

    private void reject(Consumer<CompoundTag> change) {
        var tag = RelayPlanCodec.encode(plan());
        var def = RelayPlanCodec.readDefinitionTag(tag.getByteArray("Definition"));
        change.accept(def);
        tag.putByteArray("Definition", RelayPlanCodec.writeDefinitionTag(def));
        assertThrows(IllegalArgumentException.class, () -> RelayPlanCodec.decode(tag));
    }

    @Test
    void rejectsInvalidRackReferencesAndSocketCopies() {
        reject(
                def -> {
                    int[] rO = def.getIntArray("rO").clone();
                    rO[1] = def.getInt("R");
                    def.putIntArray("rO", rO);
                });
        reject(
                def -> {
                    int[] sk = def.getIntArray("sk").clone();
                    sk[6] = 3;
                    def.putIntArray("sk", sk);
                });
        reject(
                def -> {
                    int[] sk = def.getIntArray("sk").clone();
                    sk[3] = -1;
                    def.putIntArray("sk", sk);
                });
    }

    @Test
    void rejectsMissingRowsUnknownOperationsAndMissingReferences() {
        reject(
                def ->
                        def.getList("co", Tag.TAG_COMPOUND)
                                .getCompound(0)
                                .putByteArray("r", new byte[] {0}));
        reject(
                def -> {
                    var strs = def.getList("S", Tag.TAG_STRING);
                    int bogus = strs.size();
                    strs.add(StringTag.valueOf("BOGUS"));
                    def.getList("co", Tag.TAG_COMPOUND)
                            .getCompound(0)
                            .getCompound("o")
                            .putInt("op", bogus);
                });
        reject(def -> def.remove("nw"));
        reject(
                def -> {
                    int[] sc = def.getIntArray("sc");
                    def.putIntArray("sc", Arrays.copyOfRange(sc, 2, sc.length));
                });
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

    @Test
    void directionCircuitChecksTheLocalDriverWithoutBlockingDraftsOrSpareInputs() throws Exception {
        var p = StandardPortAndTelemetryTest.buildQinghe6502();
        var entry = p.edits.externalBindings.entrySet().stream()
                .filter(e -> e.getValue().publish() && e.getValue().channel().local() != null
                        && e.getValue().channel().local().port() == ChannelKey.Port.FSJ)
                .findFirst().orElseThrow();
        var pin = InterlockingProject.Page.parse(entry.getKey());
        var driver = p.combinations.drivers.get(pin).getFirst();
        var graph = p.graph(driver);
        int slot = graph.output().bindings.indexOf(pin.member());
        assertNotEquals(0, graph.output().sources.get(slot));
        graph.output().sources.set(slot, 0);
        p.edits.graphs.put(driver.id(), graph);
        p.rebuild();
        var draft = DesignFiles.decode(DesignFiles.encode(p));
        assertTrue(draft.check().stream().anyMatch(message -> message.contains("FSJ")));
        var error = assertThrows(IllegalArgumentException.class, () -> RelayEquipment.planPrint(draft));
        assertTrue(error.getMessage().contains("FSJ"), error.getMessage());
        assertThrows(IllegalArgumentException.class, () -> new RelayPlan(draft));

        // An explicitly open contact still has a source. Unused custom outputs are optional.
        var fixed = draft.graph(driver);
        fixed.wire(fixed.add(LogicGraph.Op.FALSE, "", "", 0, 0).id, fixed.output(), slot);
        draft.edits.graphs.put(driver.id(), fixed);
        var owner = draft.addGroup(cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind.COMBINATION, "备用");
        var spare = new InterlockingProject.Page(owner, "spare");
        draft.edits.inputs.put(spare.id(), new CombinationTemplate.Input("spare", "备用", false, false, false));
        draft.edits.externalBindings.put(spare.id(), new InterlockingProject.ExternalBinding(
                ChannelKey.device("minecraft:overworld", "spare", "X"), true, false, true, ""));
        draft.rebuild();
        var plan = RelayEquipment.planPrint(draft).plan();
        assertTrue(plan.externalWrites.stream().anyMatch(w -> w.channel().equals(entry.getValue().channel())));
        var saved = RelayPlanCodec.encode(plan);
        saved.remove("Source");
        assertEquals(plan.definition(), RelayPlanCodec.decode(saved).definition());

        draft.edits.externalBindings.remove(pin.id());
        draft.rebuild();
        assertTrue(draft.check().stream().anyMatch(message -> message.contains("FSJ")));
        assertThrows(IllegalArgumentException.class, () -> RelayEquipment.planPrint(draft));
    }
}
