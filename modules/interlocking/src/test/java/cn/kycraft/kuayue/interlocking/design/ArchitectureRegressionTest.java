package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.plan.*;
import cn.kycraft.kuayue.interlocking.survey.*;
import cn.kycraft.kuayue.storage.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.*;

class ArchitectureRegressionTest {
    @TempDir Path directory;

    private InterlockingProject project() {
        return new InterlockingProject(
                List.of(SurveyFixtures.station()), new InterlockingProject.Edits());
    }

    @Test
    void rebuildingDoesNotRewriteTheAuthoringSource() {
        var p = project();
        p.edits.basic.clear();
        var before = DesignFiles.edits(p.edits);
        p.rebuild();
        p.rebuild();
        assertArrayEquals(before, DesignFiles.edits(p.edits));
        p.normalize();
        assertFalse(p.edits.basic.isEmpty());
    }

    @Test
    void currentAuthoringFormatsRoundTripAndRejectUnknownVersions() {
        var p = project();
        var file = DesignFiles.encode(p);
        assertArrayEquals(
                DesignFiles.edits(p.edits), DesignFiles.edits(DesignFiles.decode(file).edits));
        file.putInt("Version", 999);
        assertThrows(IllegalArgumentException.class, () -> DesignFiles.decode(file));
        var survey = SurveyDocumentCodec.encode(p.sheets.getFirst());
        survey.putInt("Version", 999);
        assertThrows(IllegalArgumentException.class, () -> SurveyDocumentCodec.decode(survey));
        var template = new CombinationTemplate();
        template.id = "T";
        template.name = "Example";
        var pack = CombinationTemplate.collect(template.uuid, Map.of(template.uuid, template));
        var bytes = TemplateLibrary.encode(pack);
        assertEquals(
                template.uuid,
                TemplateLibrary.decode(bytes, CombinationTemplate.Pack.class).root());
        var bad =
                new String(bytes, java.nio.charset.StandardCharsets.UTF_8)
                        .replace("\"version\":1", "\"version\":999");
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        TemplateLibrary.decode(
                                bad.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                                CombinationTemplate.Pack.class));
    }

    @Test
    void compiledDefinitionIsFrozenAndRestoresWithoutAuthoringData() {
        var p = project();
        var owner = p.addGroup(InterlockingPlan.Kind.COMBINATION, "Test");
        var page = p.create(owner, "J", "Relay", true);
        var graph = p.graph(page);
        var high = graph.add(Op.TRUE, "", "", 0, 0);
        graph.wire(high.id, graph.output(), 0);
        graph.output().setDelayTicks = 4;
        p.edits.graphs.put(page.id(), graph);
        var plan = new RelayPlan(p);
        var encoded = RelayPlanCodec.encode(plan);
        var definition = encoded.getByteArray("Definition").clone();
        graph.output().setDelayTicks = 80;
        graph.nodes.clear();
        p.edits.names.put(owner, "Changed");
        p.edits.groups.get(owner).members().clear();
        assertArrayEquals(definition, RelayPlanCodec.encode(plan).getByteArray("Definition"));
        assertThrows(UnsupportedOperationException.class, () -> plan.coils.clear());
        for (var panel : plan.panels) {
            assertThrows(UnsupportedOperationException.class, () -> panel.elements().clear());
            assertThrows(UnsupportedOperationException.class, () -> panel.strips().clear());
        }
        var corruptSource = encoded.copy();
        corruptSource.putString("Source", "not an authoring document");
        assertThrows(IllegalArgumentException.class, () -> RelayPlanCodec.decode(corruptSource));
        encoded.remove("Source");
        var restored = RelayPlanCodec.decode(encoded);
        assertEquals(plan.list, restored.list);
        assertEquals(plan.coils, restored.coils);
        assertTrue(restored.source().isEmpty());
        var runtime = new RelayRuntime(restored);
        runtime.installed.set(0, restored.list.size());
        Arrays.fill(runtime.islands, 0);
        for (int tick = 0; tick < 8; tick++) runtime.tick(tick);
        assertEquals("", runtime.fault);
        assertTrue(runtime.up.cardinality() > 0);
        encoded.putInt("Version", 999);
        assertThrows(IllegalArgumentException.class, () -> RelayPlanCodec.decode(encoded));
    }

    @Test
    void applicationWorkflowRunsWithoutMenusAndFailedSavePreservesDocument() {
        var volume = new PathWorkVolume(UUID.randomUUID(), directory);
        var printed = new ArrayList<String>();
        var app =
                new DesignApplication(
                        new DesignApplication.Host() {
                            public WorkVolume volume() {
                                return volume;
                            }

                            public List<SurveyDocument> survey() {
                                return List.of(SurveyFixtures.station());
                            }

                            public Map<String, CombinationTemplate.Pack> builtin() {
                                return Map.of();
                            }

                            public String print(String name, InterlockingProject project) {
                                printed.add(name);
                                return "printed";
                            }
                        });
        var imported = app.execute(DesignApplication.Operation.IMPORT, "", new byte[0]);
        assertTrue(imported.imported());
        assertFalse(imported.error(), imported.message());
        var before = app.current();
        var data = DesignFiles.edits(before.edits);
        var failed = app.execute(DesignApplication.Operation.SAVE, "../invalid", data);
        assertTrue(failed.error());
        assertSame(before, app.current());
        var saved = app.execute(DesignApplication.Operation.SAVE, "Example", data);
        assertTrue(saved.saved(), saved.message());
        var update = app.execute(DesignApplication.Operation.UPDATE, "", new byte[0]);
        assertTrue(update.update());
        assertTrue(app.execute(DesignApplication.Operation.SAVE, "Example", data).error());
        assertTrue(app.execute(DesignApplication.Operation.CANCEL, "", new byte[0]).cancelled());
        assertFalse(app.execute(DesignApplication.Operation.PRINT, "", data).error());
        assertEquals(List.of("Example"), printed);
        assertFalse(app.execute(DesignApplication.Operation.OPEN, "Example", new byte[0]).error());
        assertFalse(DesignWorkspaceCodec.read(DesignWorkspaceCodec.write(saved)).error());
    }

    @Test
    void routeOperationsAreTransactionalAndCanBeUndoneHeadlessly() {
        var session = new DesignEditSession();
        session.open(project(), false);
        var route = session.project().enabledRoutes.stream().findFirst().orElseThrow();
        session.edit(p -> DesignOperations.removeRoute(p, route));
        assertFalse(session.project().enabledRoutes.contains(route));
        assertTrue(session.undo());
        assertTrue(session.project().enabledRoutes.contains(route));
        var before = DesignFiles.edits(session.project().edits);
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        session.edit(
                                p ->
                                        DesignOperations.routePoints(
                                                p,
                                                route,
                                                "missing",
                                                DesignOperations.RoutePoints.GUARDS,
                                                true)));
        assertArrayEquals(before, DesignFiles.edits(session.project().edits));
    }
}
