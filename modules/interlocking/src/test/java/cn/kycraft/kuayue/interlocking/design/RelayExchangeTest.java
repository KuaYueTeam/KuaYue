package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.storage.RailwayNbt;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.signal.circuit.TrackCircuitSegment;
import cn.kycraft.kuayue.interlocking.signal.line.InterstationTerminal;
import cn.kycraft.kuayue.interlocking.survey.SurveyFixtures;


import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import org.junit.jupiter.api.Test;

import java.util.*;

class RelayExchangeTest {
    private static final String DIM = "minecraft:overworld";

    private static final class StubEndpoint implements RelayExchange.Endpoint {
        final List<RelayExchange.ReadSlot> reads = new ArrayList<>();
        final List<RelayExchange.WriteContribution> writes = new ArrayList<>();
        final Map<String, Value> delivered = new LinkedHashMap<>();

        @Override
        public List<RelayExchange.ReadSlot> externalReads() {
            return reads;
        }

        @Override
        public List<RelayExchange.WriteContribution> collectExternalWrites() {
            return writes;
        }

        @Override
        public void deliverExternal(String readId, Value value) {
            delivered.put(readId, value);
        }
    }

    private record StationRig(
            InterlockingProject project,
            String host,
            String owner,
            String cmdTrack,
            Page localState,
            Page txInput,
            Page rxInput,
            Page rxLatch,
            String terminalDevice) {}

    private static Page bindChildPin(InterlockingProject p, String child, String ownerName) {
        var childTpl = new CombinationTemplate();
        childTpl.uuid = UUID.randomUUID().toString();
        childTpl.id = "EXT_CHILD";
        childTpl.name = ownerName + "Child";
        p.edits.templates.put(childTpl.uuid, childTpl);
        p.edits.instances.put(child, new CombinationTemplate.Instance(childTpl.uuid, Map.of()));

        var tpl = new CombinationTemplate();
        tpl.uuid = UUID.randomUUID().toString();
        tpl.id = "EXT_HOST";
        tpl.name = ownerName;
        tpl.roles.put(
                "port",
                new CombinationTemplate.Role(
                        "port",
                        "Port",
                        InterlockingPlan.Kind.COMBINATION,
                        childTpl.uuid,
                        0,
                        0));
        p.edits.templates.put(tpl.uuid, tpl);
        String host = UUID.randomUUID().toString();
        p.edits.groups.put(
                host, new InterlockingProject.Group(InterlockingPlan.Kind.COMBINATION, ownerName, new LinkedHashSet<>()));
        p.edits.instances.put(
                host,
                new CombinationTemplate.Instance(
                        tpl.uuid, Map.of("port", new CombinationTemplate.Link(child, false))));
        return new Page(host, CombinationTemplate.binding("port"));
    }

    /**
     * Builds a minimal station project whose {@code localState} relay is driven by {@code cmdTrack}
     * occupation and published via a parent {@code Op.BIND} page into {@code txInput} onto {@code
     * txChannel}, while {@code rxInput} subscribes to {@code rxChannel} and sets {@code rxLatch}.
     */
    private static StationRig stationRig(
            ChannelKey txChannel,
            ChannelKey rxChannel,
            boolean all,
            boolean initial,
            boolean requireLinked,
            boolean withTerminal) {
        var doc = SurveyFixtures.station();
        var p = new InterlockingProject(List.of(doc), new InterlockingProject.Edits());
        String owner = p.addGroup(InterlockingPlan.Kind.COMBINATION, "Link");
        String cmdTrack = p.plan.of(InterlockingPlan.Kind.TRACK).getFirst();
        String terminal = withTerminal ? p.plan.of(InterlockingPlan.Kind.SIGNAL).getFirst() : "";

        var localState = p.create(owner, "TX", "Tx", true);
        var txGraph = p.graph(localState);
        var cmdRead = txGraph.add(Op.READ, cmdTrack, "占用", 0, 0);
        var cmdNot = txGraph.add(Op.NOT, "", "", 80, 0);
        txGraph.wire(cmdRead.id, cmdNot, 0);
        txGraph.wire(cmdRead.id, txGraph.output(), 0);
        txGraph.wire(cmdNot.id, txGraph.output(), 1);
        p.edits.graphs.put(localState.id(), txGraph);

        var txInput = new Page(owner, "txPin");
        p.edits.inputs.put(
                txInput.id(), new CombinationTemplate.Input("txPin", "TxPin", false, false, false));
        p.edits.externalBindings.put(
                txInput.id(),
                new InterlockingProject.ExternalBinding(txChannel, true, false, true, terminal));

        var bindPage = bindChildPin(p, owner, "LinkHost");
        var bindGraph = new LogicGraph();
        var bindOut = bindGraph.add(Op.BIND, bindPage.owner(), bindPage.member(), 200, 0);
        bindOut.bindings.add(txInput.member());
        bindOut.sources.add(0);
        var txRead = bindGraph.add(Op.READ, owner, localState.member(), 0, 0);
        bindGraph.wire(txRead.id, bindOut, 0);
        p.edits.graphs.put(bindPage.id(), bindGraph);

        var rxInput = new Page(owner, "rxPin");
        p.edits.inputs.put(
                rxInput.id(), new CombinationTemplate.Input("rxPin", "RxPin", all, initial, false));
        p.edits.externalBindings.put(
                rxInput.id(),
                new InterlockingProject.ExternalBinding(
                        rxChannel, false, true, requireLinked, ""));

        var rxLatch = p.create(owner, "RX", "Rx", true);
        var rxGraph = p.graph(rxLatch);
        var rxRead = rxGraph.add(Op.READ, owner, rxInput.member(), 0, 0);
        var rxNot = rxGraph.add(Op.NOT, "", "", 80, 0);
        rxGraph.wire(rxRead.id, rxNot, 0);
        rxGraph.wire(rxRead.id, rxGraph.output(), 0);
        rxGraph.wire(rxNot.id, rxGraph.output(), 1);
        p.edits.graphs.put(rxLatch.id(), rxGraph);

        p.rebuild();
        return new StationRig(
                p,
                bindPage.owner(),
                owner,
                cmdTrack,
                localState,
                txInput,
                rxInput,
                rxLatch,
                terminal);
    }

    static RelayPlant installedPlant(String name, RelayPlan plan, String terminal) {
        var plant = new RelayPlant(UUID.randomUUID(), name, DIM, plan);
        for (int r = 0; r < plan.racks; r++) {
            var unit =
                    plant.install(
                            RelayPlant.Kind.RACK,
                            new BlockPos(r * 4, 64, 0),
                            Direction.NORTH,
                            2,
                            3);
            if (!terminal.isEmpty() && r == 0) {
                var frame =
                        plant.install(
                                RelayPlant.Kind.FRAME,
                                new BlockPos(0, 64, 4),
                                Direction.NORTH,
                                2,
                                3);
                plant.link(unit, frame, false);
                plant.bind(frame, terminal);
                plant.field.missing.clear();
            }
        }
        // Link all racks into island 0 so multi-rack plants operate cohesively.
        var racks =
                plant.units.values().stream()
                        .filter(u -> u.kind() == RelayPlant.Kind.RACK)
                        .toList();
        for (int i = 1; i < racks.size(); i++) plant.link(racks.getFirst(), racks.get(i), false);
        for (var socket : plan.list) plant.sim.insert(socket, true);
        return plant;
    }

    /** Restore live terminal contacts in a shared dimension before the first exchange. */
    static void restoreField(RelayPlant... plants) {
        var network = new FieldControl();
        var proposals = new ArrayList<FieldControl.Proposal>();
        for (var plant : plants) {
            var devices = new HashMap<String, Object>();
            for (var key : plant.bindings.keySet()) {
                var site = plant.plan.sites.get(key);
                if (site.device().kind() == InterlockingPlan.Kind.TERMINAL) {
                    var terminal = new InterstationTerminal();
                    terminal.setId(UUID.fromString(key));
                    devices.put(key, terminal);
                } else {
                    assertEquals(InterlockingPlan.Kind.TRACK, site.device().kind());
                    devices.put(key, new TrackCircuitSegment(UUID.randomUUID()));
                }
            }
            proposals.add(plant.field.proposal(devices, plant.bindings.keySet()));
        }
        network.reconcile(proposals);
        for (var plant : plants) {
            assertTrue(plant.field.control.granted(), () -> plant.field.control.conflict().toString());
            assertTrue(plant.field.missing.isEmpty());
        }
    }

    private static void stepPlants(long tick, List<RelayPlant> plants) {
        for (var p : plants) p.prepare(tick);
        RelayExchange.transfer(plants);
        for (var p : plants) p.finishTick(tick);
    }

    @Test
    void terminalPairsAreTypedAndCannotBeEncodedAsAddresses() {
        var id = java.util.UUID.randomUUID();
        var tx = ChannelKey.terminal(DIM, id, ChannelKey.Port.POS, ChannelKey.Direction.TX);
        assertNotEquals(tx, tx.opposite(id));
        assertNull(tx.boundary());
        assertThrows(IllegalArgumentException.class, () -> new RelayExchange().pair(id, id));
        assertThrows(IllegalArgumentException.class, () -> new ChannelKey(DIM, "a->b", "pos"));
        assertThrows(IllegalArgumentException.class, () -> new ChannelKey("", "a->b", "s"));
        assertThrows(IllegalArgumentException.class, () -> new ChannelKey(DIM, " ", "s"));
        assertThrows(IllegalArgumentException.class, () -> new ChannelKey(DIM, "a->b", null));
    }

    @Test
    void exchangeAggregatesThreeValuedOrAndWithMultiReaderFanOutAndDisconnectFallback() {
        var ch = ChannelKey.device(DIM, "p1", "block");
        var w1 = new StubEndpoint();
        var w2 = new StubEndpoint();
        var rOrLinked = new StubEndpoint();
        var rAndLinked = new StubEndpoint();
        var rFallbackTrue = new StubEndpoint();
        rOrLinked.reads.add(new RelayExchange.ReadSlot("or", ch, false, false, true));
        rAndLinked.reads.add(new RelayExchange.ReadSlot("and", ch, true, true, true));
        rFallbackTrue.reads.add(new RelayExchange.ReadSlot("fb", ch, false, true, false));

        var exchange = new RelayExchange();
        exchange.register(w1);
        exchange.register(w2);
        exchange.register(rOrLinked);
        exchange.register(rAndLinked);
        exchange.register(rFallbackTrue);

        // Zero active writers: requireLinked -> UNKNOWN, !requireLinked -> initial.
        exchange.transfer();
        assertEquals(Value.UNKNOWN, rOrLinked.delivered.get("or"));
        assertEquals(Value.UNKNOWN, rAndLinked.delivered.get("and"));
        assertEquals(Value.ON, rFallbackTrue.delivered.get("fb"));

        // [OFF, OFF]
        w1.writes.add(new RelayExchange.WriteContribution(ch, Value.OFF));
        w2.writes.add(new RelayExchange.WriteContribution(ch, Value.OFF));
        exchange.transfer();
        assertEquals(Value.OFF, rOrLinked.delivered.get("or"));
        assertEquals(Value.OFF, rAndLinked.delivered.get("and"));
        assertEquals(Value.OFF, rFallbackTrue.delivered.get("fb"));

        // [UNKNOWN, ON] -> OR is ON, AND is UNKNOWN
        w1.writes.set(0, new RelayExchange.WriteContribution(ch, Value.UNKNOWN));
        w2.writes.set(0, new RelayExchange.WriteContribution(ch, Value.ON));
        exchange.transfer();
        assertEquals(Value.ON, rOrLinked.delivered.get("or"));
        assertEquals(Value.UNKNOWN, rAndLinked.delivered.get("and"));

        // [UNKNOWN, OFF] -> OR is UNKNOWN, AND is OFF
        w2.writes.set(0, new RelayExchange.WriteContribution(ch, Value.OFF));
        exchange.transfer();
        assertEquals(Value.UNKNOWN, rOrLinked.delivered.get("or"));
        assertEquals(Value.OFF, rAndLinked.delivered.get("and"));

        // [ON, ON] -> both ON
        w1.writes.set(0, new RelayExchange.WriteContribution(ch, Value.ON));
        w2.writes.set(0, new RelayExchange.WriteContribution(ch, Value.ON));
        exchange.transfer();
        assertEquals(Value.ON, rOrLinked.delivered.get("or"));
        assertEquals(Value.ON, rAndLinked.delivered.get("and"));

        // Unregister both writers -> immediate UNKNOWN for requireLinked readers.
        exchange.unregister(w1);
        exchange.unregister(w2);
        exchange.transfer();
        assertEquals(Value.UNKNOWN, rOrLinked.delivered.get("or"));
        assertEquals(Value.UNKNOWN, rAndLinked.delivered.get("and"));
        assertEquals(Value.ON, rFallbackTrue.delivered.get("fb"));
        assertFalse(exchange.snapshot().log().isEmpty());
    }

    @Test
    void compilerAccountsExternalWriteContactsAndRepeaterSocket() {
        var doc = SurveyFixtures.station();
        var p = new InterlockingProject(List.of(doc), new InterlockingProject.Edits());
        String owner = p.addGroup(InterlockingPlan.Kind.COMBINATION, "Fanout");
        var relay = p.create(owner, "J", "Relay", true);
        var relayGraph = p.graph(relay);
        relayGraph.wire(relayGraph.add(Op.TRUE, "", "", 0, 0).id, relayGraph.output(), 0);
        p.edits.graphs.put(relay.id(), relayGraph);

        // Consume 14 contacts locally via 14 physical STATE relay coils.
        for (int i = 0; i < 14; i++) {
            var res = p.create(owner, "L" + i, "Local" + i, true);
            var g = p.graph(res);
            g.wire(g.add(Op.READ, owner, relay.member(), 0, 0).id, g.output(), 0);
            p.edits.graphs.put(res.id(), g);
        }

        // Consume 3 more contacts inside externalWrites (total = 17 > 16 -> requires repeater).
        var ch = ChannelKey.device(DIM, "a", "pulse");
        var bindPage = bindChildPin(p, owner, "FanoutHost");
        var bindGraph = new LogicGraph();
        var bindOut = bindGraph.add(Op.BIND, bindPage.owner(), bindPage.member(), 160, 0);
        for (int i = 0; i < 3; i++) {
            var pin = new Page(owner, "ext" + i);
            p.edits.inputs.put(
                    pin.id(),
                    new CombinationTemplate.Input("ext" + i, "Ext" + i, false, false, false));
            p.edits.externalBindings.put(
                    pin.id(), new InterlockingProject.ExternalBinding(ch, true, false, true));
            bindOut.bindings.add(pin.member());
            bindOut.sources.add(0);
            bindGraph.wire(bindGraph.add(Op.READ, owner, relay.member(), 0, i * 40).id, bindOut, i);
        }
        p.edits.graphs.put(bindPage.id(), bindGraph);
        p.rebuild();

        var plan = new RelayPlan(p);
        assertEquals(17, plan.counts.get(relay));
        assertEquals(2, plan.sockets.get(relay).size());
        assertEquals(3, plan.externalWrites.size());
        assertTrue(plan.uses.get(relay).contains(new Page(owner, "ext2")));

        var runtime = new RelayRuntime(plan);
        Arrays.fill(runtime.islands, 0);
        for (var s : plan.list) runtime.insert(s, true);
        runtime.tick(0);
        // Last external write lands in bank 1 (repeater copy 1).
        var lastWrite = plan.externalWrites.getLast();
        assertEquals(Value.ON, runtime.evaluateExternal(lastWrite));
        runtime.insert(plan.sockets.get(relay).get(1), false);
        assertEquals(Value.UNKNOWN, runtime.evaluateExternal(lastWrite));
    }

    @Test
    void relayPlanCodecAndAuthoringCodecRoundTripAndRejectInvalidExternalDefinitions() {
        var ab = ChannelKey.device(DIM, "x@1", "64d_pos");
        var ba = ChannelKey.device(DIM, "y@2", "64d_pos");
        var rig = stationRig(ab, ba, false, false, true, true);

        // AuthoringCodec v5 round-trip.
        var editsBytes = AuthoringCodec.edits(rig.project().edits);
        var decodedEdits = AuthoringCodec.edits(editsBytes);
        assertEquals(rig.project().edits.externalBindings, decodedEdits.externalBindings);

        // Reject old AuthoringCodec v3 and missing externalBindings in v5.
        var sourceEdits = RailwayNbt.read(editsBytes);
        sourceEdits.putInt("SchemaVersion", 3);
        assertThrows(IllegalArgumentException.class, () -> AuthoringCodec.edits(RailwayNbt.write(sourceEdits)));
        sourceEdits.putInt("SchemaVersion", 5);
        sourceEdits.getCompound("Data").remove("externalBindings");
        var missingBindings = assertThrows(
                IllegalArgumentException.class,
                () -> AuthoringCodec.edits(RailwayNbt.write(sourceEdits)));
        assertTrue(missingBindings.getMessage().contains("externalBindings"));

        var source = DesignFiles.encode(rig.project());
        assertEquals(3, source.getInt("SchemaVersion"));
        source.putInt("SchemaVersion", 2);
        assertThrows(IllegalArgumentException.class, () -> DesignFiles.decode(source));

        // RelayPlanCodec v9 round-trip (compact binary NBT).
        var plan = new RelayPlan(rig.project());
        var tag = RelayPlanCodec.encode(plan);
        assertEquals(9, tag.getInt("SchemaVersion"));
        var restored = RelayPlanCodec.decode(tag);
        assertEquals(plan.externalReads, restored.externalReads);
        assertEquals(plan.externalWrites, restored.externalWrites);

        for (int version : List.of(2, 4, 5, 6, 7, 8)) {
            var oldVersion = tag.copy();
            oldVersion.putInt("SchemaVersion", version);
            assertThrows(IllegalArgumentException.class, () -> RelayPlanCodec.decode(oldVersion));
        }
        var oldSource = tag.copy();
        oldSource.put("Source", source);
        assertThrows(IllegalArgumentException.class, () -> RelayPlanCodec.decode(oldSource));

        // Reject blank channel field.
        rejectDef(
                tag,
                def -> {
                    var strs = def.getList("S", net.minecraft.nbt.Tag.TAG_STRING);
                    int blank = strs.size();
                    strs.add(net.minecraft.nbt.StringTag.valueOf(" "));
                    def.getList("eW", net.minecraft.nbt.Tag.TAG_COMPOUND)
                            .getCompound(0)
                            .getCompound("c")
                            .putInt("s", blank);
                });
        // Reject unknown sourceOwner.
        rejectDef(
                tag,
                def -> {
                    var strs = def.getList("S", net.minecraft.nbt.Tag.TAG_STRING);
                    int missing = strs.size();
                    strs.add(net.minecraft.nbt.StringTag.valueOf("missing-owner"));
                    def.getList("eW", net.minecraft.nbt.Tag.TAG_COMPOUND)
                            .getCompound(0)
                            .putInt("s", missing);
                });
        // Reject unknown terminalDevice.
        rejectDef(
                tag,
                def -> {
                    var strs = def.getList("S", net.minecraft.nbt.Tag.TAG_STRING);
                    int missing = strs.size();
                    strs.add(net.minecraft.nbt.StringTag.valueOf("missing-terminal"));
                    def.getList("eW", net.minecraft.nbt.Tag.TAG_COMPOUND)
                            .getCompound(0)
                            .putInt("t", missing);
                });
        // Reject externalRead overlapping coils.
        rejectDef(
                tag,
                def -> {
                    int coilKey =
                            def.getList("co", net.minecraft.nbt.Tag.TAG_COMPOUND)
                                    .getCompound(0)
                                    .getInt("k");
                    def.getList("eR", net.minecraft.nbt.Tag.TAG_COMPOUND)
                            .getCompound(0)
                            .putInt("k", coilKey);
                });
    }

    private static void rejectDef(
            net.minecraft.nbt.CompoundTag source,
            java.util.function.Consumer<net.minecraft.nbt.CompoundTag> mutate) {
        var copy = source.copy();
        var def = RelayPlanCodec.readDefinitionTag(copy.getByteArray("Definition"));
        mutate.accept(def);
        copy.putByteArray("Definition", RelayPlanCodec.writeDefinitionTag(def));
        assertThrows(IllegalArgumentException.class, () -> RelayPlanCodec.decode(copy));
    }

    @Test
    void failedTrackInputDropsTheTrackRelayAndBothProofInputs() {
        var rig = stationRig(ChannelKey.device(DIM, "A@1", "64d_pos"),
                ChannelKey.device(DIM, "B@1", "64d_pos"), false, false, false, false);
        String key = rig.cmdTrack();
        var project = rig.project();
        var observed = project.graph(rig.localState());
        observed.nodes.stream().filter(n -> n.op == Op.READ && n.target.equals(key))
                .findFirst().orElseThrow().port = "占用已知";
        project.edits.graphs.put(rig.localState().id(), observed);
        project.rebuild();
        var plant = installedPlant("A", new RelayPlan(project), key);
        var field = new FieldControl();
        var segment = new TrackCircuitSegment(UUID.randomUUID());
        field.reconcile(List.of(plant.field.proposal(Map.of(key, segment), plant.bindings.keySet())));
        segment.markAbnormal();
        plant.prepare(0);
        assertEquals(Value.ON, plant.sim.inputs.get(new Page(key, "占用")));
        assertEquals(Value.OFF, plant.sim.inputs.get(new Page(key, "空闲")));
        assertEquals(Value.OFF, plant.sim.inputs.get(new Page(key, "接收有效")));
        assertEquals(Value.OFF, plant.sim.inputs.get(new Page(key, "有效")));
        plant.finishTick(0);
        assertEquals(Value.OFF, plant.sim.memory.getOrDefault(rig.localState().id(), Value.OFF));
        segment.onEarlyGlobalTick();
        plant.prepare(1);
        assertEquals(Value.OFF, plant.sim.inputs.get(new Page(key, "占用")));
        assertEquals(Value.ON, plant.sim.inputs.get(new Page(key, "空闲")));
        assertEquals(Value.ON, plant.sim.inputs.get(new Page(key, "接收有效")));
        assertEquals(Value.ON, plant.sim.inputs.get(new Page(key, "有效")));
        plant.finishTick(1);
        assertEquals(Value.ON, plant.sim.memory.get(rig.localState().id()));

        field.reconcile(List.of(plant.field.proposal(Map.of(), plant.bindings.keySet())));
        plant.prepare(2);
        assertTrue(plant.field.missing.contains(key));
        assertEquals(Value.ON, plant.sim.inputs.get(new Page(key, "占用")));
        assertEquals(Value.OFF, plant.sim.inputs.get(new Page(key, "接收有效")));

        plant.finishTick(2);
        assertEquals(Value.OFF, plant.sim.memory.get(rig.localState().id()));

        var trial = new DesignTrial(rig.project());
        trial.occupation(key, Value.UNKNOWN);
        assertEquals(Value.ON, trial.snapshot().get(key, "占用"));
        assertEquals(Value.OFF, trial.snapshot().get(key, "空闲"));
        assertEquals(Value.OFF, trial.snapshot().get(key, "接收有效"));
        assertEquals(Value.OFF, trial.snapshot().get(key, "占用已知"));
    }

    @Test
    void twoStationPlantsExchangeSymmetricallyWithoutSelfLoopAndFailSafeOnBreakOrUnbind() {
        var ab = ChannelKey.device(DIM, "A@1", "64d_pos");
        var ba = ChannelKey.device(DIM, "B@1", "64d_pos");
        var rigA = stationRig(ab, ba, false, false, true, true);
        var rigB = stationRig(ba, ab, false, false, true, true);

        var plantA = installedPlant("A", new RelayPlan(rigA.project()), rigA.terminalDevice());
        var plantB = installedPlant("B", new RelayPlan(rigB.project()), rigB.terminalDevice());

        // Trigger A only: A's own write must NEVER loop back into A's rxLatch.
        plantA.sim.input(rigA.cmdTrack(), "占用", Value.ON);
        stepPlants(0, List.of(plantA, plantB));
        assertEquals(Value.ON, plantA.sim.memory.get(rigA.localState().id()));
        assertEquals(Value.OFF, plantA.sim.memory.getOrDefault(rigA.rxLatch().id(), Value.OFF));
        assertEquals(Value.OFF, plantB.sim.memory.getOrDefault(rigB.rxLatch().id(), Value.OFF));

        // Next tick: A's write is visible to B, still NOT to A.
        stepPlants(1, List.of(plantA, plantB));
        assertEquals(Value.ON, plantB.sim.memory.get(rigB.rxLatch().id()));
        assertEquals(Value.OFF, plantA.sim.memory.getOrDefault(rigA.rxLatch().id(), Value.OFF));

        // Unbind A's terminal device -> B immediately receives UNKNOWN and drops rxLatch.
        plantA.unbind(rigA.terminalDevice());
        stepPlants(2, List.of(plantA, plantB));
        assertEquals(Value.UNKNOWN, plantB.sim.inputs.getOrDefault(rigB.rxInput(), Value.UNKNOWN));
        assertEquals(Value.OFF, plantB.sim.memory.get(rigB.rxLatch().id()));

        // Rebind A's terminal -> link recovers; then remove A's rack cabinet -> B drops again.
        var frameA =
                plantA.units.values().stream()
                        .filter(u -> u.kind() == RelayPlant.Kind.FRAME)
                        .findFirst()
                        .orElseThrow();
        plantA.bind(frameA, rigA.terminalDevice());
        plantA.field.missing.clear();
        stepPlants(3, List.of(plantA, plantB));
        assertEquals(Value.ON, plantB.sim.memory.get(rigB.rxLatch().id()));

        var rackA =
                plantA.units.values().stream()
                        .filter(u -> u.kind() == RelayPlant.Kind.RACK)
                        .findFirst()
                        .orElseThrow();
        plantA.remove(rackA);
        stepPlants(4, List.of(plantA, plantB));
        assertEquals(Value.UNKNOWN, plantB.sim.inputs.getOrDefault(rigB.rxInput(), Value.UNKNOWN));
        assertEquals(Value.OFF, plantB.sim.memory.get(rigB.rxLatch().id()));
    }

    @Test
    void symmetricSameTickExchangeMatchesRegardlessOfOrder() {
        var ab = ChannelKey.device(DIM, "A@1", "64d_pos");
        var ba = ChannelKey.device(DIM, "B@1", "64d_pos");
        var rigA = stationRig(ab, ba, false, false, true, false);
        var rigB = stationRig(ba, ab, false, false, true, false);

        var pA1 = installedPlant("A1", new RelayPlan(rigA.project()), "");
        var pB1 = installedPlant("B1", new RelayPlan(rigB.project()), "");
        pA1.sim.input(rigA.cmdTrack(), "占用", Value.ON);
        pB1.sim.input(rigB.cmdTrack(), "占用", Value.ON);
        stepPlants(0, List.of(pA1, pB1));
        stepPlants(1, List.of(pA1, pB1));

        var pA2 = installedPlant("A2", new RelayPlan(rigA.project()), "");
        var pB2 = installedPlant("B2", new RelayPlan(rigB.project()), "");
        pA2.sim.input(rigA.cmdTrack(), "占用", Value.ON);
        pB2.sim.input(rigB.cmdTrack(), "占用", Value.ON);
        stepPlants(0, List.of(pB2, pA2));
        stepPlants(1, List.of(pB2, pA2));

        assertEquals(pA1.sim.memory.get(rigA.rxLatch().id()), pA2.sim.memory.get(rigA.rxLatch().id()));
        assertEquals(pB1.sim.memory.get(rigB.rxLatch().id()), pB2.sim.memory.get(rigB.rxLatch().id()));
        assertEquals(Value.ON, pA1.sim.memory.get(rigA.rxLatch().id()));
        assertEquals(Value.ON, pB1.sim.memory.get(rigB.rxLatch().id()));
    }

    @Test
    void designTrialSupportsSingleStationMockAndMatchesJointRelayPlant() {
        var ab = ChannelKey.device(DIM, "A@1", "64d_pos");
        var ba = ChannelKey.device(DIM, "B@1", "64d_pos");
        var rigA = stationRig(ab, ba, false, false, true, false);
        var rigB = stationRig(ba, ab, false, false, true, false);

        // Single-station mock mode.
        var solo = new DesignTrial(rigA.project());
        assertEquals(Value.UNKNOWN, solo.current(rigA.project(), rigA.rxInput()));
        solo.mockExternal(ba, Value.ON);
        assertEquals(Value.ON, solo.current(rigA.project(), rigA.rxInput()));
        solo.advance(rigA.project(), "", null);
        assertEquals(Value.ON, solo.current(rigA.project(), rigA.rxLatch()));
        solo.mockExternal(ba, Value.UNKNOWN);
        assertEquals(Value.UNKNOWN, solo.current(rigA.project(), rigA.rxInput()));
        solo.advance(rigA.project(), "", null);
        assertEquals(Value.OFF, solo.current(rigA.project(), rigA.rxLatch()));

        // Two-station joint trial vs RelayPlant parity.
        var trialA = new DesignTrial(rigA.project());
        var trialB = new DesignTrial(rigB.project());
        var plantA = installedPlant("A", new RelayPlan(rigA.project()), "");
        var plantB = installedPlant("B", new RelayPlan(rigB.project()), "");
        var exchange = new RelayExchange();

        trialA.set(rigA.cmdTrack(), "占用", Value.ON);
        plantA.sim.input(rigA.cmdTrack(), "占用", Value.ON);

        for (int tick = 0; tick < 3; tick++) {
            exchange.stepTrials(List.of(trialA, trialB));
            stepPlants(tick, List.of(plantA, plantB));
            assertEquals(
                    plantA.sim.memory.getOrDefault(rigA.localState().id(), Value.OFF),
                    trialA.current(rigA.project(), rigA.localState()),
                    "tick " + tick + " A.tx");
            assertEquals(
                    plantB.sim.memory.getOrDefault(rigB.rxLatch().id(), Value.OFF),
                    trialB.current(rigB.project(), rigB.rxLatch()),
                    "tick " + tick + " B.rx");
            assertEquals(
                    plantA.sim.memory.getOrDefault(rigA.rxLatch().id(), Value.OFF),
                    trialA.current(rigA.project(), rigA.rxLatch()),
                    "tick " + tick + " A.rx");
        }
    }

    @Test
    void sharedBidirectionalBusCombinesBothStations() {
        var bus = ChannelKey.device(DIM, "A@1", "block_lock");
        var rigA = stationRig(bus, bus, false, false, true, false);
        var rigB = stationRig(bus, bus, false, false, true, false);
        // Flip txPin on both stations into publish+subscribe on the shared channel.
        rigA.project()
                .edits
                .externalBindings
                .put(
                        rigA.txInput().id(),
                        new InterlockingProject.ExternalBinding(bus, true, true, true, ""));
        rigB.project()
                .edits
                .externalBindings
                .put(
                        rigB.txInput().id(),
                        new InterlockingProject.ExternalBinding(bus, true, true, true, ""));
        rigA.project().rebuild();
        rigB.project().rebuild();

        var plantA = installedPlant("A", new RelayPlan(rigA.project()), "");
        var plantB = installedPlant("B", new RelayPlan(rigB.project()), "");
        plantA.sim.input(rigA.cmdTrack(), "占用", Value.ON);
        stepPlants(0, List.of(plantA, plantB));
        stepPlants(1, List.of(plantA, plantB));
        assertEquals(Value.ON, plantA.sim.memory.get(rigA.rxLatch().id()));
        assertEquals(Value.ON, plantB.sim.memory.get(rigB.rxLatch().id()));

        // Clearing A drops both ends once neither writer asserts ON.
        plantA.sim.input(rigA.cmdTrack(), "占用", Value.OFF);
        stepPlants(2, List.of(plantA, plantB));
        stepPlants(3, List.of(plantA, plantB));
        assertEquals(Value.OFF, plantA.sim.memory.get(rigA.rxLatch().id()));
        assertEquals(Value.OFF, plantB.sim.memory.get(rigB.rxLatch().id()));
    }

    @Test
    void physicalPortsRejectSelfAndDoublePairingAndLoseTheirPeerOnDisconnect() {
        var exchange = new RelayExchange();
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        assertThrows(IllegalArgumentException.class, () -> exchange.pair(a,a));
        assertNull(exchange.peer(a));
        exchange.pair(a,b);
        assertThrows(IllegalArgumentException.class, () -> exchange.pair(a,UUID.randomUUID()));
        assertEquals(b, exchange.peer(a));
        assertEquals(a, exchange.peer(b));
        exchange.unpair(b);
        assertNull(exchange.peer(a));
        assertNull(exchange.peer(b));
    }
}
