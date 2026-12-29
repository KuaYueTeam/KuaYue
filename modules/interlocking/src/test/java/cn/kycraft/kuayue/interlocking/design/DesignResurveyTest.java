package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.DesignApplication.Operation.*;
import static cn.kycraft.kuayue.interlocking.design.DesignProposal.Change.*;
import static cn.kycraft.kuayue.interlocking.survey.ResurveyExamples.*;
import static cn.kycraft.kuayue.interlocking.survey.ResurveyExamples.Edit.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import cn.kycraft.kuayue.interlocking.plan.Td5Layout.XY;
import cn.kycraft.kuayue.interlocking.survey.*;
import cn.kycraft.kuayue.storage.PathWorkVolume;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DesignResurveyTest {
    private static List<CombinationTemplate.Pack> standards;
    private static SurveyDocument paper;
    private static InterlockingProject original;
    private static String area;
    @TempDir Path disk;

    @BeforeAll static void setup() throws Exception {
        standards = Station6502Test.standardPacks();
        paper = base();
        area = paper.id().toString();
        original = generated(paper);
    }

    private static DesignProposal analyze(InterlockingProject p) {
        var plan = new DesignProposal(p);
        plan.circuits(standards);
        return plan;
    }

    private static InterlockingProject generated(SurveyDocument doc) {
        var p = Phase1MultiAreaTest.configured(List.of(doc), List.of(doc.id()));
        new StationDiff(p).apply();
        var plan = analyze(p);
        return plan.apply(p, plan.steps);
    }

    private static InterlockingProject reopen(InterlockingProject p) {
        return DesignFiles.workspace(DesignFiles.encodeProject(p));
    }

    private InterlockingProject revise(InterlockingProject old, SurveyDocument next) throws Exception {
        try (var drive = new PathWorkVolume(UUID.randomUUID(), disk)) {
            var host = new DesignUpdateTest.Host(drive) {
                @Override public Map<String, CombinationTemplate.Pack> builtin() {
                    var result = new LinkedHashMap<String, CombinationTemplate.Pack>();
                    standards.forEach(pack -> result.put(pack.root(), pack));
                    return result;
                }
            };
            host.scans = old.available;
            var app = new DesignApplication(host);
            var empty = new byte[0];
            assertTrue(app.execute(IMPORT, "", empty).imported());
            assertFalse(app.execute(EDIT, "", DesignFiles.edits(old.edits)).error());
            host.scans = List.of(next);
            var preview = app.execute(UPDATE, "", empty);
            assertTrue(preview.update(), preview.message());
            var diff = new StationDiff(preview.project());
            for (var c : diff.changes) if (c.optional() && !diff.selected.contains(c.key())) diff.toggle(c);
            assertFalse(app.execute(CHOOSE, "", diff.choices()).error());
            var result = app.execute(APPLY, "", empty);
            assertTrue(result.applied(), result.message());
            assertTrue(app.execute(SAVE, "复测", DesignFiles.edits(app.current().edits)).saved());
            var opened = app.execute(OPEN, "复测", empty);
            assertFalse(opened.error(), opened.message());
            return app.current();
        }
    }

    // Follow the two explicit batch actions. Never discard unresolved dependencies.
    private static InterlockingProject accept(InterlockingProject p) {
        for (int i=0; i<12; i++) {
            var plan = analyze(p);
            var selected = plan.steps.stream().filter(s -> s.type()==REMOVE && s.operation()!=null).toList();
            if (selected.isEmpty()) selected = plan.steps.stream().filter(s -> s.operation()!=null).toList();
            if (selected.isEmpty()) {
                assertTrue(plan.steps.isEmpty(), () -> plan.steps.stream().map(DesignProposal.Step::text).limit(6).toList().toString());
                assertEquals(List.of(), p.check());
                RelayEquipment.planPrint(p);
                return p;
            }
            p = reopen(plan.apply(p, selected));
        }
        throw new AssertionError("生成变更未收敛");
    }

    private static void sameDesign(InterlockingProject expected, InterlockingProject actual, String round) {
        assertEquals(expected.edits.instances, actual.edits.instances, round);
        assertEquals(expected.edits.graphs.keySet(), actual.edits.graphs.keySet(), round);
        assertEquals(expected.edits.diagram.cables(), actual.edits.diagram.cables(), round);
        assertEquals(expected.edits.externalBindings, actual.edits.externalBindings, round);
        assertEquals(expected.panelElements, actual.panelElements, round);
        var want = expected.edits.panels.get(area);
        var desk = actual.edits.panels.get(area);
        assertEquals(want.cuts().size(), desk.cuts().size(), round);
        assertTrue(desk.cuts().containsAll(want.cuts()), round);
        assertEquals(want.strips().size(), desk.strips().size(), round);
        assertTrue(desk.strips().containsAll(want.strips()), round);
        assertEquals(want.labels().size(), desk.labels().size(), round);
        assertTrue(desk.labels().containsAll(want.labels()), round);
    }

    // Each script entry is one complete scan, including an optional return to the original site.
    private void replay(List<SurveyDocument> scans) throws Exception {
        var p = reopen(original);
        int round = 0;
        for (var doc : scans) {
            round++;
            var next = revise(p, doc);
            try {
                p = accept(next);
                sameDesign(generated(doc), p, "第 " + round + " 次复测");
            } catch (AssertionError | RuntimeException e) {
                throw new AssertionError("第 " + round + " 次复测失败", e);
            }
        }
    }

    @Test void successiveRebuildsRetainOnlyTheCurrentStation() throws Exception {
        var shunt = edit(paper, SHUNT);
        var joint = edit(shunt, MAIN_JOINT);
        var replaced = edit(joint, REPLACE_EXIT);
        var divided = edit(replaced, DIVIDE);
        replay(List.of(shunt, joint, replaced, divided, edit(divided, SWAP_TERMINALS), replaced, shunt, paper));
    }

    @Test void splitScissorsWithoutACommonRailMustNotProposeAPartialRebuild() {
        var p = reopen(original);
        var a = p.edits.paired.keySet().stream()
                .filter(id -> p.station.flanks.transposedWith(id) != null).findFirst().orElseThrow();
        var b = p.edits.paired.get(a);
        p.bus.pair(a, "");
        var split = reopen(p);
        assertFalse(split.edits.paired.containsKey(b));
        var plan = analyze(split);
        assertEquals(1, plan.steps.size());
        var problem = plan.steps.getFirst();
        assertEquals(DECIDE, problem.type());
        assertNull(problem.operation());
        assertTrue(problem.text().contains("区段没有所有进路共用的轨道"), problem.text());
        split.bus.pair(b, a);
        sameDesign(original, accept(reopen(split)), "恢复交叉渡线双动");
    }

    @Test void oldDrawingWithoutRecordsUsesOnlyExactMatchesFromBeforeTheResurvey() throws Exception {
        var old = generated(edit(paper, SHUNT));
        var d = old.edits.diagram;
        d.origins().clear();
        d.graphOrigins().clear();
        d.generatedCables().clear();
        d.panelParts().clear();
        var pending = revise(old, paper);
        assertTrue(d.origins().isEmpty());
        assertEquals(old.edits.instances.keySet(), pending.edits.diagram.origins().keySet());
        assertEquals(old.edits.graphs.keySet(), pending.edits.diagram.graphOrigins().keySet());
        assertEquals(d.cables(), pending.edits.diagram.generatedCables());
        sameDesign(original, accept(pending), "清除已撤除调车信号机的标准接线");
    }

    @Test void manuallyEditedOldWireCannotBeClassifiedByItsReceiverAlone() throws Exception {
        var old = generated(edit(paper, SHUNT));
        var key = old.edits.graphs.keySet().stream().filter(k -> !original.edits.graphs.containsKey(k))
                .findFirst().orElseThrow();
        old.edits.graphs.get(key).add(LogicGraph.Op.FALSE, "", "", 0, 0);
        old.edits.diagram.graphOrigins().clear();
        var pending = revise(old, paper);
        assertFalse(pending.edits.diagram.graphOrigins().containsKey(key));
        var plan = analyze(pending);
        var after = plan.apply(pending, plan.steps.stream().filter(s -> s.type() == REMOVE).toList());
        assertTrue(after.edits.graphs.containsKey(key));
    }

    @Test void splitAndRejoinIndependentCrossoverWithoutChangingTheDeviceIds() {
        var p = reopen(original);
        var a = p.edits.paired.keySet().stream().filter(id -> p.name(id).equals("9号岔")).findFirst().orElseThrow();
        var b = p.edits.paired.get(a);
        p.bus.pair(a, "");
        var split = accept(reopen(p));
        assertFalse(split.edits.paired.containsKey(b));
        for (var arm : List.of(a, b))
            assertTrue(split.edits.instances.keySet().stream().anyMatch(id ->
                    split.combinations.templateCode(id).equals("DD") && split.combinations.master(id).equals(arm)));
        split.bus.pair(b, a);
        sameDesign(original, accept(reopen(split)), "恢复 9/10 双动");
    }

    @Test void newJointOnScissorsRebindsSdfBeforeRetiringTheOldSection() throws Exception {
        var doc = edit(paper, CROSSOVER_JOINT);
        var pending = revise(original, doc);
        var done = accept(pending);
        sameDesign(generated(doc), done, "交叉渡线增加绝缘节");
        assertEquals(original.edits.panels.get(area).cuts().size() + 1, done.edits.panels.get(area).cuts().size());
        sameDesign(original, accept(revise(done, paper)), "交叉渡线撤除绝缘节");
    }

    @Test void scanOrderIsNotEquipmentIdentity() throws Exception {
        var p = revise(original, edit(paper, REORDER));
        assertTrue(new StationDiff(p).changes.isEmpty());
        assertTrue(analyze(p).steps.isEmpty());
        assertEquals(original.edits.panels, p.edits.panels);
    }

    private static void printedAsDrawn(InterlockingProject p) {
        var plan = RelayPlanCodec.decode(RelayPlanCodec.encode(RelayEquipment.planPrint(p).plan()));
        var drawing = DesignFiles.decode(plan.source());
        assertEquals(p.edits.externalBindings, drawing.edits.externalBindings);
        p.edits.externalBindings.forEach((key, binding) -> {
            var page = Page.parse(key);
            if (binding.subscribe()) assertEquals(binding.channel(), plan.externalReads.get(page).channel(), key);
            if (binding.publish()) assertTrue(plan.externalWrites.stream().anyMatch(w ->
                    w.sourceOwner().equals(page.owner()) && w.channel().equals(binding.channel())), key);
        });
    }

    @Test void exchangedTerminalsOfferRewiringButDoNotRequireItForPrinting() throws Exception {
        var doc = edit(paper, SWAP_TERMINALS);
        var p = revise(original, doc);
        assertEquals(original.edits.externalBindings, p.edits.externalBindings);
        printedAsDrawn(p);
        var plan = analyze(p);
        assertEquals(26, plan.steps.size());
        assertTrue(plan.steps.stream().allMatch(s -> s.type() == CONNECT));
        var adopted = accept(p);
        assertEquals(generated(doc).edits.externalBindings, adopted.edits.externalBindings);
        printedAsDrawn(adopted);
    }

    @Test void individualCompatiblePinsMayCrossBetweenTerminals() {
        var raw = Phase1MultiAreaTest.configured(List.of(paper), List.of(paper.id()));
        for (var number : List.of("X", "XF")) {
            var gate = Station64DTest.signalByNumber(raw, number);
            raw.station.configure(gate, new StationDesign.Profile(
                    StationDesign.LineLayout.DOUBLE, StationDesign.Use.BOTH, StationDesign.BlockEquipment.D64,
                    StationDesign.Detection.NONE, StationDesign.BlockMode.SEMI_AUTOMATIC, false, false));
        }
        raw.normalize();
        new StationDiff(raw).apply();
        var p = Station6502.generate(raw, standards).project();
        var bindings = p.edits.externalBindings;
        var pins = bindings.keySet().stream().filter(k -> Page.parse(k).member().equals("#linePosIn")).toList();
        assertEquals(2, pins.size());
        var a = pins.getFirst();
        var b = pins.getLast();
        var first = bindings.get(a);
        bindings.put(a, bindings.get(b));
        bindings.put(b, first);
        printedAsDrawn(reopen(p));
    }

    @Test void manualCrossConnectionsArePrintedAsDrawnAndNeverRewiredByBatch() {
        var p = reopen(original);
        var goal = generated(edit(paper, SWAP_TERMINALS));
        int exchanged = 0;
        for (var entry : goal.edits.externalBindings.entrySet()) {
            var old = p.edits.externalBindings.get(entry.getKey());
            if (old.equals(entry.getValue())) continue;
            exchanged++;
            p.edits.externalBindings.put(entry.getKey(), entry.getValue());
        }
        assertEquals(26, exchanged);
        for (boolean keepOrigins : List.of(true, false)) {
            var authored = reopen(p);
            if (!keepOrigins) authored.edits.diagram.externalOrigins().clear();
            printedAsDrawn(authored);
            var plan = analyze(authored);
            assertEquals(26, plan.steps.size());
            assertTrue(plan.steps.stream().allMatch(s -> s.type() == DECIDE && s.operation() == null));
        }
    }

    @Test void endpointsAndCrossingsDoNotCountAsCoincidentRails() {
        var diagonal = List.of(new XY(0,0), new XY(4,4));
        assertTrue(PanelReflow.overlap(diagonal, List.of(new XY(6,6), new XY(2,2))));
        assertFalse(PanelReflow.overlap(diagonal, List.of(new XY(0,4), new XY(4,0))));
        assertFalse(PanelReflow.overlap(diagonal, List.of(new XY(4,4), new XY(8,8))));
    }

    @Test void addedShuntIsOptionalAndDoesNotDuplicateTheGrid() throws Exception {
        var next = edit(paper, SHUNT);
        var p = revise(original, next);
        RelayEquipment.planPrint(p);
        assertTrue(p.panelElements.values().stream().noneMatch(e -> e.name().equals("D1 DA")));
        var done = accept(p);
        var goal = generated(next);
        assertEquals(goal.edits.panels.get(area).cuts(), done.edits.panels.get(area).cuts());
        assertEquals(goal.edits.panels.get(area).junctions(), done.edits.panels.get(area).junctions());
        assertEquals(goal.panelElements, done.panelElements);
        assertEquals(goal.edits.diagram.cables(), done.edits.diagram.cables());
    }

    @Test void aCustomReceiverMustBeDisconnectedBeforeRemovingItsButton() throws Exception {
        var doc = edit(paper, SHUNT);
        var p = generated(doc);
        var template = new CombinationTemplate();
        template.id = "repeat";
        template.name = "自制复示组合";
        template.inputs.put(new Page(CombinationTemplate.SELF,"#key").id(),
                new CombinationTemplate.DigitalPort("key","复示按钮",false,false,false,true,false));
        String custom = p.combinations.create(new CombinationTemplate.Pack(template.uuid, Map.of(template.uuid,template)), "");
        p.normalize();
        var button = p.panelElements.entrySet().stream().filter(e -> e.getValue().name().equals("D1 DA"))
                .findFirst().orElseThrow().getKey();
        var input = new Page(custom,"#key");
        var output = new Page(button,"按下");
        CircuitAttributes.set(p,input,output,false);
        p.normalize();
        var pending = revise(p,paper);
        boolean blocked = false;
        for (int i=0; i<10; i++) {
            var plan = analyze(pending);
            var selected = plan.steps.stream().filter(s -> s.type()==REMOVE && s.operation()!=null).toList();
            if (selected.isEmpty()) selected = plan.steps.stream().filter(s -> s.operation()!=null).toList();
            if (selected.isEmpty()) {
                var dependency = plan.steps.stream().filter(s -> s.target().equals(button)).findFirst().orElseThrow();
                assertEquals(DECIDE,dependency.type());
                assertNull(dependency.operation());
                assertEquals(input, plan.blockers.get(dependency));
                assertTrue(dependency.text().contains(template.name));
                blocked = true;
                break;
            }
            pending = reopen(plan.apply(pending,selected));
            assertTrue(pending.panelElements.containsKey(button));
            assertEquals(output,CircuitAttributes.value(pending,input).source());
        }
        assertTrue(blocked,"撤除标准接线后应只等候玩家处理自制组合的引用");
        CircuitAttributes.reset(pending,input);
        pending.normalize();
        var done = accept(pending);
        assertFalse(done.panelElements.containsKey(button));
        assertEquals(p.edits.instances.get(custom),done.edits.instances.get(custom));
        assertEquals(CircuitAttributes.Form.DEFAULT,CircuitAttributes.value(done,input).form());
    }

    @Test void thirdExitOnEitherSideIsNotAStandardTurnout() throws Exception {
        var two = fork(paper,false,false);
        var previous = generated(two);
        for (boolean left : List.of(true,false)) {
            var next = revise(previous,fork(two,true,left));
            var plan = analyze(next);
            assertEquals(1,plan.steps.size());
            var issue = plan.steps.getFirst();
            assertNull(issue.operation());
            assertTrue(issue.text().contains("一尖两尾"),issue.text());
            assertThrows(IllegalArgumentException.class, () -> RelayEquipment.planPrint(next));
        }
    }

    @Test void aSingleExtraInsulatorIsNotASecondStock() throws Exception {
        var p = revise(original,edit(paper,BREAK));
        var plan = analyze(p);
        assertTrue(plan.steps.stream().allMatch(s -> s.operation()==null));
        assertTrue(plan.steps.getFirst().text().contains("绝缘区段"));
        assertThrows(IllegalArgumentException.class, () -> RelayEquipment.planPrint(p));
    }

    @Test void rebuildingStockAndMainTrackFromChangesRetainsCorrectBindings() throws Exception {
        for (var edit : List.of(REMARK, SHORTEN, DIVIDE, MAIN_JOINT)) {
            var doc = edit(paper,edit);
            var next = revise(original,doc);
            var done = accept(next);
            var goal = generated(doc);
            sameDesign(goal, done, edit.name());
            var signal = Station64DTest.signalByNumber(done, "X");
            var trial = new DesignTrial(done);
            AutomaticBlockTest.press(done,trial,"X");
            AutomaticBlockTest.press(done,trial,"S3");
            for (int i=0; i<155; i++) trial.advance(done,"",null);
            assertEquals(LogicGraph.Value.ON,trial.get(signal,"开放"),edit.name());
            assertEquals(LogicGraph.Value.ON,trial.get(signal,"U1"),edit.name());
            assertEquals(LogicGraph.Value.ON,trial.get(signal,"U2"),edit.name());
        }
    }
}
