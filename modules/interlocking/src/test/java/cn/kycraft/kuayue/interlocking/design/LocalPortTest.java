package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value.*;
import static cn.kycraft.kuayue.interlocking.design.Station64DTest.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.design.InterlockingProject.*;
import cn.kycraft.kuayue.interlocking.survey.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class LocalPortTest {
    @Test
    void intervalPublishesOnlyActualTracks() throws Exception {
        var docs = corridorSheets(true, 0);
        var section = docs.getLast();
        var edits = new Edits();
        edits.station.managedAreas.add(section.id());
        var raw = new InterlockingProject(docs, edits);
        assertEquals(1, raw.sheets.size());
        var p = Station6502.generate(raw, Station6502Test.standardPacks()).project();
        var print = RelayEquipment.planPrint(p);
        assertEquals(1, print.sheetCount());
        var plan = RelayPlanCodec.decode(RelayPlanCodec.encode(print.plan()));
        assertEquals(4, plan.externalWrites.size());
        for (var out : plan.externalWrites) {
            var local = out.channel().local();
            assertNotNull(local);
            assertTrue(local.port() == ChannelKey.Port.JG1 || local.port() == ChannelKey.Port.LQ1);
            assertEquals(ChannelKey.Direction.TX, local.direction());
            assertTrue(plan.terminals.contains(out.terminalDevice()));
            assertEquals(new Page(out.terminalDevice(), "占用"), out.expr().ref());
        }
        assertFalse(plan.externalReads.isEmpty());
        for (var read : plan.externalReads.values()) {
            var local = read.channel().local();
            assertNotNull(local);
            assertTrue(local.port().isLineSide());
            assertEquals(ChannelKey.Direction.RX, local.direction());
        }
        for (var gate : section.map().gates)
            assertFalse(p.plan.signals.values().stream().anyMatch(g -> g.id().equals(gate.id())));
    }

    private static void enableAxles(InterlockingProject p, String gate) {
        p.station.configure(gate, new StationDesign.Profile(
                StationDesign.LineLayout.SINGLE, StationDesign.Use.BOTH,
                StationDesign.BlockEquipment.D64, StationDesign.Detection.AXLE_COUNTER,
                StationDesign.BlockMode.SEMI_AUTO_RELEASE, false, false));
        p.normalize();
    }

    @Test
    void sharedEntryUsesOneBusLegAndAnIndependentMeasuredApproach() throws Exception {
        var docs = corridorSheets(true, 1);
        var farHead = CorridorFixtures.outsideHeadOnB(docs);
        var packs = Station6502Test.standardPacks();
        for (var order : List.of(docs, docs.reversed())) {
            var raw = Phase1MultiAreaTest.configured(order, List.of(docs.getFirst().id(), docs.getLast().id()));
            var gate = signalByNumber(raw, "SFA");
            enableAxles(raw, gate);
            var built = Station6502.generate(raw, packs).project();
            var site = built.plan.sites.get(gate);
            assertEquals(1, built.bus.topology.legs(site).size());
            assertEquals(1, built.bus.topology.approaches(site).size());
            var approach = approachTrackForEntry(built, gate);
            assertNotEquals(firstTrackForEntry(built, gate), approach);
            var b1 = instanceByName(built, "64D B1 SFA");
            var b1Approach = built.edits.externalBindings.get(new Page(b1, "#approach").id());
            assertNotNull(b1Approach);
            assertEquals(ChannelKey.Port.JG1, b1Approach.channel().local().port());
            assertEquals(
                    built.station.terminal(gate).id(),
                    b1Approach.channel().local().terminalId());
            var encoded = RelayPlanCodec.encode(RelayEquipment.planPrint(built).plan());
            var plan = RelayPlanCodec.decode(encoded);
            assertTrue(
                    plan.externalWrites.stream()
                            .anyMatch(
                                    w ->
                                            w.terminalDevice().equals(approach)
                                                    && w.channel().local() != null
                                                    && w.channel().local().port()
                                                            == ChannelKey.Port.JG1
                                                    && new Page(approach, "占用")
                                                            .equals(w.expr().ref())));
            assertTrue(
                    plan.externalWrites.stream()
                            .anyMatch(
                                    w ->
                                            w.terminalDevice().equals(approach)
                                                    && w.channel().local() != null
                                                    && w.channel().local().port()
                                                            == ChannelKey.Port.LQ1
                                                    && new Page(approach, "占用")
                                                            .equals(w.expr().ref())));
            assertEquals(1, plan.axleBindings.size());
            assertEquals(raw.station.terminal(gate).head().id(), plan.axleBindings.getFirst().headId());
            assertFalse(plan.sites.values().stream()
                    .anyMatch(v -> farHead.point().xyz().equals(v.device().point())));
            assertFalse(DrawingFields.definition(encoded)
                    .contains(farHead.id().toString()));
            var source = DesignFiles.decode(encoded.getCompound("Source"));
            assertEquals(List.of(raw.station.terminal(gate).head()),
                    source.sheets.stream().flatMap(x -> x.map().axleCounters.stream()).toList());
        }
        assertEquals(2, docs.getFirst().map().axleCounters.size());
        assertEquals(List.of(farHead), docs.getLast().map().axleCounters);
        var both = Phase1MultiAreaTest.configured(docs, docs.stream().map(SurveyDocument::id).toList());
        enableAxles(both, signalByNumber(both, "SFA"));
        enableAxles(both, signalByNumber(both, "XB"));
        var shared = Station6502.generate(both, packs).project();
        var plan = RelayPlanCodec.decode(RelayPlanCodec.encode(RelayEquipment.planPrint(shared).plan()));
        assertEquals(2, plan.axleBindings.size());
        assertTrue(plan.axleBindings.stream().anyMatch(binding -> binding.headId().equals(farHead.id())));
    }

    @Test
    void localRowNamesAreIndependentOfLineGroupsAndPhysicalIdentity() throws Exception {
        var docs = corridorSheets(true, 0);
        var a = docs.getFirst();
        CorridorFixtures.wire(a, "XA", null);
        var initial = Phase1MultiAreaTest.configured(docs, List.of(a.id()));
        var gate = signalByNumber(initial, "SFA");
        enableAxles(initial, gate);
        initial.station.data.baseline.clear();
        initial.station.data.baseline.putAll(StationDiff.facts(initial, initial.station));
        var old = initial.station.terminal(gate);
        var oldTag = SurveyDocumentCodec.terminal(old);
        assertFalse(oldTag.contains("DirectionName"));
        assertEquals("", SurveyDocumentCodec.terminal(oldTag).directionName());
        var before = initial.station.directionGroups();
        for (var number : List.of("SFA", "XA")) CorridorFixtures.nameTerminal(a, number, "地狱站");
        var paper = SurveyDocumentCodec.decode(SurveyDocumentCodec.encode(a));
        var p = new InterlockingProject(List.of(paper), initial.edits.copy());
        assertEquals(before, p.station.directionGroups());
        assertEquals("地狱站", p.station.title(gate));
        assertEquals("地狱站", p.station.title(signalByNumber(p, "XA")));
        assertTrue(old.sameWiring(p.station.terminal(gate)));
        assertEquals(old, p.station.terminal(gate).named(""));
        assertFalse(old.sameWiring(p.station.terminal(signalByNumber(p, "XA"))));
        assertEquals(initial.enabledRoutes, p.enabledRoutes);
        assertEquals(List.of("端子方向名称", "端子方向名称"),
                new StationDiff(p).changes.stream().map(c -> c.subject().field()).toList());
        var built = Station6502.generate(p, Station6502Test.standardPacks()).project();
        var stored = RelayPlanCodec.encode(RelayEquipment.planPrint(built).plan());
        var plan = RelayPlanCodec.decode(stored);
        assertEquals("地狱站", plan.sites.get(gate).gate().directionName());
        assertEquals("SFA", plan.sites.get(gate).gate().number());
        assertTrue(plan.panels.getFirst().labels().stream().anyMatch(label -> label.text().contains("地狱站")));
        assertEquals("地狱站", DesignFiles.decode(stored.getCompound("Source")).station.title(gate));
        assertEquals(old.id().toString(), plan.axleBindings.getFirst().deviceId());
    }

    @Test
    void scopeUndoAndLocalOnlyPrinting() throws Exception {
        var rig =
                buildPair(
                        StationDesign.BlockEquipment.D64,
                        true,
                        StationDesign.BlockMode.SEMI_AUTO_RELEASE);
        var project = rig.a();
        var print = RelayEquipment.planPrint(project);
        assertEquals(2, print.sheetCount());
        var encoded = RelayPlanCodec.encode(print.plan());
        var source = DesignFiles.decode(encoded.getCompound("Source"));
        assertEquals(
                List.of(rig.docA().id()), source.sheets.stream().map(SurveyDocument::id).toList());
        assertFalse(source.sheets.getFirst().hasDeclarations());
        var definition =
                DrawingFields.definition(encoded);
        var edits =
                DrawingFields.edits(DesignFiles.edits(source.edits));
        assertTrue(definition.contains(rig.a().station.terminal(rig.gateA()).id().toString()));
        var injected = new net.minecraft.nbt.CompoundTag();
        injected.putUUID("unexpected", rig.docB().stationId());
        assertTrue(DrawingFields.values(injected).contains(rig.docB().stationId().toString()));
        var remote = rig.b().station.terminal(rig.gateB());
        for (var id :
                List.of(
                        remote.id(),
                        remote.gate(),
                        remote.head().id(),
                        rig.docB().id(),
                        rig.docB().stationId())) {
            assertFalse(definition.contains(id.toString()));
            assertFalse(edits.contains(id.toString()));
        }
        var reopened = new RelayPlan(source);
        assertEquals(print.plan().externalWrites, reopened.externalWrites);
        assertEquals(print.plan().externalReads, reopened.externalReads);
        var bad = encoded.copy();
        bad.put("Source", DesignFiles.encode(rig.b()));
        assertThrows(IllegalArgumentException.class, () -> RelayPlanCodec.decode(bad));
        var entry =
                source.edits.externalBindings.entrySet().stream()
                        .filter(
                                v ->
                                        v.getValue().channel().local() != null
                                                && !v.getValue().channel().local().port().isLineSide())
                        .findFirst()
                        .orElseThrow();
        var typed = entry.getValue();
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new ExternalBinding(
                                typed.channel(), true, true, false, typed.terminalDevice()));
        source.edits.externalBindings.remove(entry.getKey());
        assertThrows(IllegalArgumentException.class, () -> new RelayPlan(source));

        var raw =
                Phase1MultiAreaTest.configured(
                        List.of(rig.docA(), rig.docB()), List.of(rig.docA().id()));
        var session = new DesignEditSession();
        session.open(raw, false);
        session.edit(p -> p.station.data.managedAreas.add(rig.docB().id()));
        assertTrue(
                session.project().enabledRoutes.stream()
                        .anyMatch(
                                k ->
                                        session.project()
                                                .plan
                                                .ways
                                                .get(k)
                                                .area()
                                                .equals(rig.docB().id().toString())));
        session.undo();
        assertEquals(1, session.project().sheets.size());
        assertEquals(2, session.project().available.size());
        session.redo();
        assertEquals(2, session.project().sheets.size());
    }

    @Test
    void sharedRoomTrialHasOnlyTemporaryLinesAndOnePairOfRawCounters() throws Exception {
        var sheets = corridorSheets(true, 0);
        var raw =
                Phase1MultiAreaTest.configured(
                        sheets, List.of(sheets.get(0).id(), sheets.get(1).id()));
        var profile =
                new StationDesign.Profile(
                        StationDesign.LineLayout.SINGLE,
                        StationDesign.Use.BOTH,
                        StationDesign.BlockEquipment.D64,
                        StationDesign.Detection.AXLE_COUNTER,
                        StationDesign.BlockMode.SEMI_AUTO_RELEASE,
                        false,
                        false);
        String ga = signalByNumber(raw, "SFA"), gb = signalByNumber(raw, "XB");
        raw.station.configure(ga, profile);
        raw.station.configure(gb, profile);
        raw.normalize();
        var p = Station6502.generate(raw, Station6502Test.standardPacks()).project();
        var a = p.station.terminal(ga).id();
        var b = p.station.terminal(gb).id();
        var trial = new DesignTrial(p);
        initStationTracks(trial, p);
        var input = new Page(instanceByName(p, "64D B2 SFA"), "#linePosIn");
        var before = DesignFiles.edits(p.edits);
        assertEquals(UNKNOWN, trial.current(p, input));
        trial.connectTrial(a, b);
        trial.advance(p, "", null);
        assertFalse(trial.lineEvents().isEmpty());
        assertEquals(OFF, trial.current(p, input));
        var heads = trial.axleChannels();
        assertEquals(2, heads.size());
        var pair = trial.counters(heads.getFirst());
        assertSame(pair, trial.counters(heads.getLast()));
        assertNotEquals(pair.end(heads.getFirst()), pair.end(heads.getLast()));
        pair.pass(0, 120);
        var local = heads.stream().filter(ch -> ch.local().terminalId().equals(a)).findFirst().orElseThrow();
        pair.confirm(trial.step(), pair.end(local));
        var fla =
                cn.kycraft.kuayue.interlocking.plan.Td5Layout.elementId(
                        sheets.getFirst().id().toString(), "block/" + ga, "FLA");
        trial.button(fla, true);
        trial.button(fla, false);
        for (int n = 0; n < 6; n++) trial.advance(p, "", null);
        assertTrue(pair.evaluate().clear());
        for (String name : List.of("计轴柜 SFA", "计轴柜 XB"))
            assertEquals(ON, trial.current(p, new Page(instanceByName(p, name), "@QZJ")));
        trial.connectTrial(b, null);
        assertEquals(UNKNOWN, trial.current(p, input));
        trial.connectTrial(a, b);
        trial.leaveTrial();
        assertNull(trial.virtualPeer(a));
        assertArrayEquals(before, DesignFiles.edits(p.edits));
    }

    private static RelayPlant restore(InterlockingProject p, String gate) {
        String local = p.station.terminal(gate).id().toString();
        var original = RelayExchangeTest.installedPlant("unit", new RelayPlan(p), local);
        var plant = RelayPlant.load(original.save());
        for (var k : plant.plan.terminals) {
            plant.sim.endpoints.put(k, 0);
            p.schema(k)
                    .initialFeedback()
                    .forEach((port, v) -> plant.sim.input(k, port, LogicGraph.Value.of(v)));
        }
        for (var key : p.panelElements.keySet()) {
            plant.sim.endpoints.put(key, 0);
            plant.sim.input(key, "按下", OFF);
        }
        return plant;
    }

    @Test
    void installedPairExchangesPulsesAndLosesPermissionOnDisconnect() {
        var r = buildPair(StationDesign.BlockEquipment.D64, false);
        var a = restore(r.a(), r.gateA());
        var b = restore(r.b(), r.gateB());
        RelayExchangeTest.restoreField(a, b);
        var exchange = exchange(r);
        exchange.register(b);
        exchange.register(a);
        var aIn = new Page(r.b2A(), "#linePosIn");
        var bIn = new Page(r.b2B(), "#linePosIn");
        boolean received = false;
        for (int i = 0; i < 32; i++) {
            a.sim.input(blockButton(r, true, "BSA"), "按下", i >= 3 && i < 7 ? ON : OFF);
            b.sim.input(blockButton(r, false, "BSA"), "按下", i >= 16 && i < 20 ? ON : OFF);
            exchange.transfer();
            if (i < 16 && b.sim.inputs.get(bIn) == ON) {
                assertEquals(OFF, a.sim.inputs.get(aIn), "甲站请求正脉冲不能回送到本端");
                received = true;
            }
            a.sim.tick(i);
            b.sim.tick(i);
            assertEquals("", a.sim.fault);
            assertEquals("", b.sim.fault);
            if (i == 14) {
                assertEquals(ON, a.sim.memory.get(new Page(r.b1A(), "@GOT_REPLY").id()));
                assertEquals(OFF, a.sim.memory.getOrDefault(new Page(r.b1A(), "@KTJ").id(), OFF));
            }
        }
        assertTrue(received, "乙站应从配对端子收到请求正脉冲");
        assertEquals(ON, a.sim.memory.get(new Page(r.b1A(), "@KTJ").id()));
        b.unbind(r.b().station.terminal(r.gateB()).id().toString());
        exchange.transfer();
        assertEquals(UNKNOWN, a.sim.inputs.getOrDefault(aIn, UNKNOWN));
        assertEquals(UNKNOWN, b.sim.inputs.getOrDefault(bIn, UNKNOWN));
        a.sim.tick(33);
        assertEquals(OFF, a.sim.memory.get(new Page(r.b1A(), "@KTJ").id()));
    }

    @Test
    void pairedTrialAcceptsNoAxlesAndDoesNotMutateOnFailedPairing() throws Exception {
        var sheets = corridorSheets(false, 0);
        var raw = Phase1MultiAreaTest.configured(sheets, List.of(sheets.get(0).id(), sheets.get(1).id()));
        String ga = signalByNumber(raw, "SFA"), gb = signalByNumber(raw, "XB");
        var profile = new StationDesign.Profile(StationDesign.LineLayout.SINGLE, StationDesign.Use.BOTH,
                StationDesign.BlockEquipment.D64, StationDesign.Detection.NONE,
                StationDesign.BlockMode.SEMI_AUTOMATIC, false, false);
        raw.station.configure(ga, profile);
        raw.station.configure(gb, profile);
        raw.normalize();
        var p = Station6502.generate(raw, Station6502Test.standardPacks()).project();
        var a = p.station.terminal(ga).id();
        var b = p.station.terminal(gb).id();
        var trial = new DesignTrial(p);
        trial.connectTrial(a, b);
        assertEquals(b, trial.virtualPeer(a));
        assertThrows(IllegalArgumentException.class, () -> trial.connectTrial(a, java.util.UUID.randomUUID()));
        assertEquals(a, trial.virtualPeer(b));
        trial.connectTrial(b, null);
        assertNull(trial.virtualPeer(a));
        assertNull(trial.virtualPeer(b));
    }
}
