package cn.kycraft.kuayue.interlocking.design;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.survey.SurveyFixtures;

import org.junit.jupiter.api.Test;

import java.util.List;

class DesignEditSessionTest {
    private DesignEditSession session() {
        var result = new DesignEditSession();
        result.open(
                new InterlockingProject(
                        List.of(SurveyFixtures.station()), new InterlockingProject.Edits()),
                false);
        return result;
    }

    @Test
    void headlessEditsUndoAndRedoWithoutAFileCodecOrWidget() {
        var s = session();
        String[] id = {null};
        s.edit(
                p ->
                        id[0] =
                                p.addGroup(
                                        cn.kycraft.kuayue.interlocking.survey.InterlockingPlan.Kind
                                                .TRACKS,
                                        "Tracks"));
        s.edit(p -> DesignOperations.rename(p, id[0], "Renamed"));
        assertEquals("Renamed", s.project().name(id[0]));
        assertTrue(s.modified());
        assertTrue(s.undo());
        assertEquals("Tracks", s.project().name(id[0]));
        assertTrue(s.redo());
        assertEquals("Renamed", s.project().name(id[0]));
        s.edit(p -> DesignOperations.removeGroup(p, id[0]));
        assertFalse(s.project().objects.containsKey(id[0]));
        assertTrue(s.undo());
        assertTrue(s.project().objects.containsKey(id[0]));
    }

    @Test
    void failedOperationsRollBackAndPreserveRedoAndDirtyState() {
        var s = session();
        s.edit(
                p ->
                        p.addGroup(
                                cn.kycraft.kuayue.interlocking.survey.InterlockingPlan.Kind.TRACKS,
                                "First"));
        s.undo();
        s.modified(false);
        var before = DesignFiles.edits(s.project().edits);
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        s.edit(
                                p -> {
                                    p.addGroup(
                                            cn.kycraft.kuayue.interlocking.survey.InterlockingPlan
                                                    .Kind.TRACKS,
                                            "Temporary");
                                    throw new IllegalArgumentException("rejected");
                                }));
        assertArrayEquals(before, DesignFiles.edits(s.project().edits));
        assertFalse(s.modified());
        assertTrue(s.canRedo());
        assertTrue(s.redo());
        assertEquals(1, s.project().edits.groups.size());
    }

    @Test
    void documentHistoriesStayIndependentAndOpeningResetsHistory() {
        var a = session();
        var b = session();
        a.edit(
                p ->
                        p.addGroup(
                                cn.kycraft.kuayue.interlocking.survey.InterlockingPlan.Kind.TRACKS,
                                "A"));
        assertFalse(b.canUndo());
        assertFalse(b.modified());
        assertTrue(b.project().edits.groups.isEmpty());
        a.open(b.project(), false);
        assertFalse(a.canUndo());
        assertFalse(a.canRedo());
        assertFalse(a.modified());
    }

    @Test
    void historyIsBoundedAndNewEditDiscardsRedo() {
        var s = session();
        for (int i = 0; i < 30; i++) {
            int n = i;
            s.edit(
                    p ->
                            p.addGroup(
                                    cn.kycraft.kuayue.interlocking.survey.InterlockingPlan.Kind
                                            .TRACKS,
                                    "G" + n));
        }
        int count = 0;
        while (s.undo()) count++;
        assertEquals(24, count);
        assertEquals(6, s.project().edits.groups.size());
        s.edit(
                p ->
                        p.addGroup(
                                cn.kycraft.kuayue.interlocking.survey.InterlockingPlan.Kind.TRACKS,
                                "New"));
        assertFalse(s.canRedo());
    }

    @Test
    void invalidRenameAndInvalidObjectRemovalAreAtomic() {
        var s = session();
        String[] id = {null};
        s.edit(
                p ->
                        id[0] =
                                p.addGroup(
                                        cn.kycraft.kuayue.interlocking.survey.InterlockingPlan.Kind
                                                .TRACKS,
                                        "Name"));
        s.modified(false);
        assertThrows(
                IllegalArgumentException.class,
                () -> s.edit(p -> DesignOperations.rename(p, id[0], " ")));
        assertEquals("Name", s.project().name(id[0]));
        assertFalse(s.modified());
        assertThrows(
                IllegalArgumentException.class,
                () -> s.edit(p -> DesignOperations.removeGroup(p, "missing")));
        assertEquals("Name", s.project().name(id[0]));
    }

    @Test
    void graphOperationsRejectCyclesAndUnknownPortsAndCanUndoConnections() {
        var s = session();
        String[] owner = {null};
        int[] nodes = new int[2];
        s.edit(
                p -> {
                    owner[0] =
                            p.addGroup(
                                    cn.kycraft.kuayue.interlocking.survey.InterlockingPlan.Kind
                                            .TRACKS,
                                    "Track");
                    var page =
                            p.pages().stream()
                                    .filter(v -> v.owner().equals(owner[0]))
                                    .findFirst()
                                    .orElseThrow();
                    var graph = p.graph(page);
                    nodes[0] = graph.add(LogicGraph.Op.NOT, "", "", 0, 0).id;
                    nodes[1] = graph.add(LogicGraph.Op.NOT, "", "", 1, 0).id;
                    p.edits.graphs.put(page.id(), graph);
                });
        var page =
                s.project().pages().stream()
                        .filter(v -> v.owner().equals(owner[0]))
                        .findFirst()
                        .orElseThrow();
        s.editGraph(p -> DesignOperations.connect(p, page, nodes[1], 0, nodes[0]));
        assertEquals(nodes[0], s.project().graph(page).get(nodes[1]).sources.getFirst());
        var before = DesignFiles.edits(s.project().edits);
        assertThrows(
                IllegalArgumentException.class,
                () -> s.editGraph(p -> DesignOperations.connect(p, page, nodes[0], 0, nodes[1])));
        assertThrows(
                IllegalArgumentException.class,
                () -> s.editGraph(p -> DesignOperations.connect(p, page, nodes[0], 8, nodes[1])));
        assertThrows(
                IllegalArgumentException.class,
                () -> s.editGraph(p -> DesignOperations.connect(p, page, nodes[0], 0, 99999)));
        assertArrayEquals(before, DesignFiles.edits(s.project().edits));
        assertTrue(s.undo());
        assertEquals(0, s.project().graph(page).get(nodes[1]).sources.getFirst());
        assertTrue(s.redo());
        assertEquals(nodes[0], s.project().graph(page).get(nodes[1]).sources.getFirst());
    }

    @Test
    void groupRemovalRejectsLiveReferencesAndCleansOwnedEdits() {
        var s = session();
        String[] owners = new String[2];
        s.edit(
                p -> {
                    for (int i = 0; i < 2; i++)
                        owners[i] =
                                p.addGroup(
                                        cn.kycraft.kuayue.interlocking.survey.InterlockingPlan.Kind
                                                .TRACKS,
                                        "Track" + i);
                    var page =
                            p.pages().stream()
                                    .filter(v -> v.owner().equals(owners[1]))
                                    .findFirst()
                                    .orElseThrow();
                    var graph = p.graph(page);
                    var read = graph.add(LogicGraph.Op.READ, owners[0], page.member(), 0, 0);
                    graph.output().sources.set(0, read.id);
                    p.edits.graphs.put(page.id(), graph);
                    p.edits.groups.get(owners[1]).members().add(owners[0]);
                    p.edits.names.put(owners[0], "Name");
                    p.edits.placement.put(owners[0], "folder");
                    p.edits.ids.put(owners[0], "ID");
                });
        assertThrows(
                IllegalArgumentException.class,
                () -> s.edit(p -> DesignOperations.removeGroup(p, owners[0])));
        s.edit(
                p -> {
                    p.edits.graphs.clear();
                    DesignOperations.removeGroup(p, owners[0]);
                });
        assertFalse(s.project().objects.containsKey(owners[0]));
        assertFalse(s.project().edits.names.containsKey(owners[0]));
        assertFalse(s.project().edits.placement.containsKey(owners[0]));
        assertFalse(s.project().edits.ids.containsKey(owners[0]));
        assertFalse(s.project().edits.groups.get(owners[1]).members().contains(owners[0]));
        assertTrue(s.undo());
        assertTrue(s.project().objects.containsKey(owners[0]));
    }

    @Test
    void failedOperationRestoresDirtyFlagEvenWhenItsCallbackChangesIt() {
        var s = session();
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        s.editGraph(
                                p -> {
                                    s.modified(true);
                                    throw new IllegalArgumentException();
                                }));
        assertFalse(s.modified());
        assertFalse(s.canUndo());
    }

    @Test
    void batchWiringUsesDomainCycleChecksAndRestoresThePreviousGraph() {
        var s = session();
        var p = s.project();
        var owner =
                p.addGroup(
                        cn.kycraft.kuayue.interlocking.survey.InterlockingPlan.Kind.TRACKS,
                        "Track");
        var page =
                p.pages().stream().filter(v -> v.owner().equals(owner)).findFirst().orElseThrow();
        var graph = p.graph(page);
        var a = graph.add(LogicGraph.Op.NOT, "", "", 0, 0);
        var b = graph.add(LogicGraph.Op.NOT, "", "", 1, 0);
        var wires = new java.util.LinkedHashMap<Integer, List<Integer>>();
        graph.nodes.forEach(n -> wires.put(n.id, List.copyOf(n.sources)));
        wires.put(b.id, List.of(a.id));
        DesignOperations.rewire(p, page, wires);
        wires.put(a.id, List.of(b.id));
        assertThrows(IllegalArgumentException.class, () -> DesignOperations.rewire(p, page, wires));
        assertEquals(0, a.sources.getFirst());
        assertEquals(a.id, b.sources.getFirst());
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        DesignOperations.connect(
                                p, new InterlockingProject.Page(owner, "missing"), a.id, 0, 0));
    }
}
