package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.interlocking.plan.*;

import static cn.kycraft.kuayue.interlocking.survey.CombinationLibraryTest.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.design.*;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration.Preset;

import org.junit.jupiter.api.Test;

import java.util.*;

class RebuildIsolationTest {
    @Test
    void rebuildLeavesAuthoredBoardsUntouchedWhenBusBundleChanges() {
        var p = stationProject();
        var bus = p.bus.create("Test");
        var point = p.plan.of(InterlockingPlan.Kind.POINTS).getFirst();
        var template = StationBusTest.box("DD");
        template.master =
                template.addRole(
                        new CombinationTemplate.Role(
                                "turnout", "Host", InterlockingPlan.Kind.POINTS, "", 0, 0));
        template.board.terminal("c", "C", true);
        var owner = p.combinations.create(pack(template), "");
        p.bus.place(bus, owner, point, "", "");
        p.edits.buses.get(bus).bundle("Extra", List.of("Field"));
        var before = DesignFiles.edits(p.edits);
        p.rebuild();
        assertArrayEquals(
                before, DesignFiles.edits(p.edits), "rebuild added a circuit to authored board");
        assertTrue(
                p.edits.boards.get(owner) == null
                        || !p.edits.boards.get(owner).circuits.containsKey("Extra"));
        assertTrue(p.bus.board(owner).circuits.containsKey("Extra"));
        p.normalize();
        assertTrue(p.edits.boards.get(owner).circuits.containsKey("Extra"));
        var normalized = DesignFiles.edits(p.edits);
        p.rebuild();
        assertArrayEquals(normalized, DesignFiles.edits(p.edits));
    }

    @Test
    void rebuildRefreshesDerivedReadersWithoutChangingAuthoredGraph() {
        var template = template("Reader");
        var role =
                template.addRole(
                        new CombinationTemplate.Role(
                                "X", "Signal", InterlockingPlan.Kind.SIGNAL, "", 0, 0));
        template.sample(role, Preset.EXIT_SHUNT.configuration());
        var project = CombinationTemplate.edit(pack(template));
        var graph = new LogicGraph();
        StateReader.SIGNAL.add(project, CombinationTemplate.SELF, graph, 0, 0);
        var output = graph.add(LogicGraph.Op.LAMP, role, "output", 0, 0);
        output.rule("", "L", graph.add(LogicGraph.Op.TRUE, "", "", 0, 0).id);
        var page = new InterlockingProject.Page(role, "output");
        project.edits.graphs.put(page.id(), graph);
        project.edits.draft.sample(role, Preset.ENTRY.configuration());
        var before = DesignFiles.edits(project.edits);
        project.rebuild();
        assertArrayEquals(before, DesignFiles.edits(project.edits));
        assertTrue(project.graph(page).nodes.getFirst().extra.containsValue("U1"));
        assertFalse(graph.nodes.getFirst().extra.containsValue("U1"));
        project.normalize();
        assertTrue(graph.nodes.getFirst().extra.containsValue("U1"));
    }

    @Test
    void rebuildingSearchLinksDoesNotWriteResolvedTargetsBackToTheInstance() {
        var project = stationProject();
        var template = template("Search");
        var role =
                template.addRole(
                        new CombinationTemplate.Role(
                                "Host", "Host", InterlockingPlan.Kind.POINTS, "", 0, 0));
        var owner = project.combinations.create(pack(template), "");
        var target = project.plan.of(InterlockingPlan.Kind.POINTS).getFirst();
        project.edits
                .instances
                .get(owner)
                .children()
                .put(role, CombinationTemplate.Link.search(target));
        var before = DesignFiles.edits(project.edits);
        project.rebuild();
        assertArrayEquals(before, DesignFiles.edits(project.edits));
        assertEquals(target, project.edits.instances.get(owner).children().get(role).target());
        assertEquals("", project.combinations.instances.get(owner).children().get(role).target());
    }

    @Test
    void rebuildDoesNotWriteDerivedBoundaryLegToTheMount() {
        var project = stationProject();
        var bus = project.bus.create("Boundary");
        var host =
                project.plan.sites.entrySet().stream()
                        .filter(entry -> project.bus.topology.legs(entry.getValue()).size() == 1)
                        .findFirst()
                        .orElseThrow()
                        .getKey();
        var owner = project.combinations.create(pack(StationBusTest.box("Two terminals")), "");
        project.bus.place(bus, owner, host, "", "");
        var mount = project.bus.mount(owner);
        assertFalse(mount.leg.isEmpty());
        mount.leg = "";
        var before = DesignFiles.edits(project.edits);
        project.rebuild();
        assertArrayEquals(before, DesignFiles.edits(project.edits));
        assertEquals("", mount.leg);
        project.normalize();
        assertFalse(mount.leg.isEmpty());
    }
}
