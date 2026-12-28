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
            var host = new DesignUpdateTest.Host(drive);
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

    @Test void scanOrderIsNotEquipmentIdentity() throws Exception {
        var p = revise(original, edit(paper, REORDER));
        assertTrue(new StationDiff(p).changes.isEmpty());
        assertTrue(analyze(p).steps.isEmpty());
        assertEquals(original.edits.panels, p.edits.panels);
    }

    @Test void existingTerminalSetCannotConcealTwoExchangedEnds() throws Exception {
        var p = revise(original, edit(paper, SWAP_TERMINALS));
        var error = assertThrows(IllegalArgumentException.class, () -> RelayEquipment.planPrint(p));
        assertTrue(error.getMessage().contains("站口端子"), error.getMessage());
        assertEquals(26, analyze(p).steps.size());
        accept(p);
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

    @Test void aLostNormalArmPointsToTheTurnoutRatherThanAnUnrelatedSignal() {
        var p = reopen(original);
        String turnout = p.station.flanks.forks.keySet().iterator().next();
        String arm = p.normal(turnout);
        p.edits.normal.put(turnout,"removed-rail");
        p.normalize();
        var issue = analyze(p).steps.getFirst();
        assertEquals(turnout,issue.target());
        assertTrue(issue.text().contains("原定位支路失效"),issue.text());
        DesignOperations.setNormal(p,turnout,arm);
        p.normalize();
        assertTrue(analyze(p).steps.isEmpty());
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
            assertEquals(goal.edits.instances, done.edits.instances, edit.name());
            assertEquals(goal.edits.graphs.keySet(),done.edits.graphs.keySet(), edit.name());
            assertEquals(goal.edits.diagram.cables(),done.edits.diagram.cables(), edit.name());
            assertEquals(goal.panelElements,done.panelElements, edit.name());
            var actual = done.edits.panels.get(area);
            var expected = goal.edits.panels.get(area);
            assertEquals(expected.strips().size(), actual.strips().size(), edit.name());
            assertTrue(actual.strips().containsAll(expected.strips()), edit.name());
            assertEquals(expected.labels().size(), actual.labels().size(), edit.name());
            assertTrue(actual.labels().containsAll(expected.labels()), edit.name());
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
