package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.DesignApplication.Operation.*;
import static cn.kycraft.kuayue.interlocking.survey.Phase1MultiAreaTest.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.survey.*;
import cn.kycraft.kuayue.storage.*;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DesignUpdateTest {
    static final byte[] EMPTY = new byte[0];

    static class Host implements DesignApplication.Host {
        WorkVolume drive;
        List<SurveyDocument> scans = List.of();
        Host(WorkVolume drive) { this.drive = drive; }
        public WorkVolume volume() { return drive; }
        public List<SurveyDocument> survey() { return scans; }
        public Map<String, CombinationTemplate.Pack> builtin() { return Map.of(); }
        public String print(String name, InterlockingProject project) { throw new AssertionError(); }
    }

    private static SurveyDocument renamed(SurveyDocument sheet, String name) {
        var tag = SurveyDocumentCodec.encode(sheet);
        tag.putString("Name", name);
        return SurveyDocumentCodec.decode(tag);
    }

    @Test
    void twoMenusOperateOneComputerIncludingHistoryAndPendingSurvey(@TempDir Path root) throws Exception {
        try (var disk = new PathWorkVolume(UUID.randomUUID(), root)) {
            var machine = new Workstation.Session();
            var hostA = new Host(disk);
            var hostB = new Host(disk);
            var state = machine.get(DesignApplication.State.class, DesignApplication.State::new);
            var first = new DesignApplication(hostA, state);
            var second = new DesignApplication(hostB,
                    machine.get(DesignApplication.State.class, DesignApplication.State::new));
            assertNotSame(state, new Workstation.Session().get(DesignApplication.State.class, DesignApplication.State::new));
            var source = qinghe("甲站", 0, "A_");
            hostA.scans = List.of(source);
            assertTrue(first.submit(0, IMPORT, "", EMPTY).imported());
            var old = DesignFiles.edits(first.current().edits);
            var edits = first.current().edits.copy();
            edits.names.put("test", "甲的工作副本");
            assertFalse(first.submit(1, EDIT, "", DesignFiles.edits(edits)).error());
            assertSame(first.current(), second.submit(0, LIST, "", EMPTY).project());
            assertEquals("甲的工作副本", second.current().edits.names.get("test"));
            var stale = second.submit(1, SAVE, "过期", old);
            assertTrue(stale.error());
            assertSame(second.current(), stale.project());
            assertTrue(disk.paths().isEmpty());
            assertTrue(second.submit(2, SAVE, "存档", DesignFiles.edits(second.current().edits)).saved());
            assertFalse(state.session.modified());
            assertFalse(first.submit(3, UNDO, "", EMPTY).error());
            assertFalse(second.current().edits.names.containsKey("test"));
            assertTrue(state.session.modified());
            assertFalse(second.submit(4, REDO, "", EMPTY).error());
            assertFalse(state.session.modified());
            hostB.scans = List.of(renamed(source, "新甲站"));
            assertTrue(second.submit(5, UPDATE, "", EMPTY).update());
            assertSame(second.preview(), first.preview());
            var choices = new StationDiff(first.preview()).choices();
            assertFalse(first.submit(6, CHOOSE, "", choices).error());
            assertArrayEquals(choices, second.choices());
            assertTrue(second.submit(7, APPLY, "", EMPTY).applied());
            assertEquals("新甲站", second.current().sheets.getFirst().name());
            assertTrue(second.submit(6, APPLY, "", choices).error());
            assertFalse(second.submit(8, UNDO, "", EMPTY).error());
            assertEquals("甲站", first.current().sheets.getFirst().name());
            assertFalse(state.session.modified());
            assertEquals(1, state.document);
            assertFalse(first.submit(9, OPEN, "存档", EMPTY).error());
            assertEquals(10, state.document);
            assertFalse(second.submit(10, OPEN, "存档", EMPTY).error());
            assertEquals(11, state.document);
        }
    }

    @Test
    void resurveyIsLocalAndChangesOnlyAfterApproval(@TempDir Path root) throws Exception {
        try (var disk = new PathWorkVolume(UUID.randomUUID(), root)) {
            var host = new Host(disk);
            var app = new DesignApplication(host);
            var a = qinghe("甲站", 0, "A_");
            var b = qinghe("乙站", 300, "B_");
            var c = qinghe("丙站", 600, "C_");
            host.scans = List.of(a, b, c);
            assertTrue(app.execute(IMPORT, "", EMPTY).imported());
            var p = configured(host.scans, List.of(a.id(), b.id(), c.id()));
            new StationDiff(p).apply();
            p.station.data.managedAreas.remove(c.id());
            p.normalize();
            var proposed = p.enabledRoutes.iterator().next();
            // This route has just become available. The user declines to include it.
            p.station.delete(proposed);
            p.station.data.baseline.remove(proposed + "/进路");
            p.normalize();
            var alias = p.station.ends.keySet().iterator().next();
            p.edits.names.put(alias, "人工名称");
            var data = DesignFiles.edits(p.edits);
            host.scans = List.of(renamed(c, "不允许替换"));
            assertTrue(app.execute(UPDATE, "", data).error());
            host.scans = List.of(renamed(c, "不允许替换"), renamed(a, "新甲"), renamed(a, "新甲"));
            var preview = DesignWorkspaceCodec.read(DesignWorkspaceCodec.write(app.execute(UPDATE, "", data)));
            assertTrue(preview.update(), preview.message());
            assertTrue(preview.message().contains("乙站"));
            assertEquals(List.of("新甲", "乙站"), preview.project().sheets.stream().map(SurveyDocument::name).toList());
            assertEquals(List.of("新甲", "乙站", "丙站"),
                    preview.project().available.stream().map(SurveyDocument::name).toList());
            assertTrue(app.execute(CANCEL, "", EMPTY).cancelled());
            assertEquals("甲站", app.current().sheets.getFirst().name());
            assertTrue(app.execute(APPLY, "", EMPTY).error());
            assertTrue(app.execute(UPDATE, "", data).update());
            assertTrue(app.execute(APPLY, "", "{}".getBytes()).error());
            var review = new StationDiff(preview.project());
            var change = review.changes.stream().filter(row -> row.optional() && row.subject().id().equals(proposed))
                    .findFirst().orElseThrow();
            assertTrue(review.selected.contains(change.key()));
            review.toggle(change);
            var choices = review.choices();
            var result = DesignWorkspaceCodec.read(DesignWorkspaceCodec.write(app.execute(APPLY, "", choices)));
            assertTrue(result.applied(), result.message());
            assertFalse(app.current().enabledRoutes.contains(proposed));
            assertTrue(app.current().station.data.baseline.containsKey(proposed + "/进路"));
            assertEquals("人工名称", result.project().name(alias));
            assertEquals("人工名称", app.current().name(alias));
            assertTrue(app.execute(SAVE, "新图", DesignFiles.edits(app.current().edits)).saved());
            assertNotNull(app.execute(UNDO_SURVEY, "", EMPTY).project());
            assertEquals("甲站", app.current().sheets.getFirst().name());
            assertTrue(app.execute(SAVE, "撤销", DesignFiles.edits(app.current().edits)).saved());
            var old = new DesignFiles(disk).open("撤销");
            assertEquals("甲站", old.sheets.getFirst().name());
            assertEquals("丙站", old.available.getLast().name());
            assertEquals("人工名称", old.name(alias));
            assertEquals("新甲", app.execute(REDO_SURVEY, "", EMPTY).project().sheets.getFirst().name());
        }
    }

    @Test
    void savePointTracksTheRevisionNotTheNumberOfEdits() {
        var s = new DesignEditSession();
        var p = new InterlockingProject(List.of(SurveyFixtures.station()), new InterlockingProject.Edits());
        s.open(p, false);
        s.editGraph(x -> x.edits.names.put("a", "别名"));
        assertTrue(s.undo());
        assertFalse(s.modified());
        assertTrue(s.redo());
        s.modified(false);
        s.replaceSurvey(new InterlockingProject(p.available, p.edits.copy()));
        assertTrue(s.crossesSurvey(false));
        var accepted = new InterlockingProject(p.available, p.edits.copy());
        s.acceptSurveyHistory(false, accepted);
        assertSame(accepted, s.project());
        assertFalse(s.modified());
        assertTrue(s.crossesSurvey(true));
        assertTrue(s.undo());
        assertTrue(s.modified());
        assertTrue(s.redo());
        assertFalse(s.modified());
        s.undo();
        s.editGraph(x -> x.edits.names.put("a", "新分支"));
        assertTrue(s.modified());
        assertFalse(s.canRedo());
    }

    @Test
    void aPreviewCanShowIncompleteWiringWithoutWeakeningDrawingChecks() {
        Station64DTest.loadStandard();
        var rig = Station64DTest.buildPair(StationDesign.BlockEquipment.D64, false);
        var p = rig.a();
        var old = p.station.profile(rig.gateA());
        p.station.configure(rig.gateA(), new StationDesign.Profile(old.layout(), old.use(),
                StationDesign.BlockEquipment.AUTO_FOUR, old.detection(), old.mode(), old.reverse(), old.minor()));
        var view = new DesignApplication.Snapshot("", "", List.of(), p, false, false, true,
                false, false, false, null, false);
        var received = DesignWorkspaceCodec.read(DesignWorkspaceCodec.write(view)).project();
        assertEquals(p.edits.externalBindings, received.edits.externalBindings);
        assertThrows(IllegalArgumentException.class, () -> DesignFiles.decode(DesignFiles.encode(received)));
    }

    @Test
    void unfinishedConversionAndDisconnectedPinsCanBeSavedAndReopened(@TempDir Path root)
            throws Exception {
        Station64DTest.loadStandard();
        var rig = Station64DTest.buildPair(StationDesign.BlockEquipment.D64, false);
        var p = rig.a();
        var original = p.station.profile(rig.gateA());
        var changed = new StationDesign.Profile(original.layout(), original.use(),
                StationDesign.BlockEquipment.AUTO_FOUR, original.detection(),
                original.mode(), original.reverse(), original.minor());
        try (var disk = new PathWorkVolume(UUID.randomUUID(), root)) {
            var host = new Host(disk);
            host.scans = p.available;
            String file = new VolumeFile(false, disk.id(), "试验/改造.nbt").token();
            var writer = new DesignApplication(host);
            assertTrue(writer.execute(IMPORT, "", EMPTY).imported());
            assertTrue(writer.execute(SAVE, file, DesignFiles.edits(p.edits)).saved());
            var opened = new DesignApplication(host).execute(OPEN, file, EMPTY);
            assertFalse(opened.error(), opened.message());
            var draft = opened.project();
            draft.station.configure(rig.gateA(), changed);
            for (int step = 0; step < 2; step++) {
                if (step == 1) {
                    draft.station.configure(rig.gateA(), original);
                    var pin = draft.edits.externalBindings.keySet().stream()
                            .filter(id -> id.contains("#line")).findFirst().orElseThrow();
                    draft.edits.externalBindings.remove(pin);
                }
                var edits = DesignFiles.edits(draft.edits);
                var saved = writer.execute(SAVE, file, edits);
                assertTrue(saved.saved(), saved.message());
                var result = new DesignApplication(host).execute(OPEN, file, EMPTY);
                assertFalse(result.error(), result.message());
                var reopened = result.project();
                assertEquals(step == 0 ? changed : original, reopened.station.profile(rig.gateA()));
                assertEquals(draft.edits.externalBindings, reopened.edits.externalBindings);
                assertEquals(draft.edits.graphs.keySet(), reopened.edits.graphs.keySet());
                assertFalse(reopened.check().isEmpty());
                assertThrows(IllegalArgumentException.class, () -> new RelayCompiler(reopened));
                assertThrows(IllegalArgumentException.class, () -> DesignFiles.decode(DesignFiles.encode(reopened)));
                draft = reopened;
            }
            draft.edits.externalBindings.putAll(p.edits.externalBindings);
            assertTrue(writer.execute(SAVE, file, DesignFiles.edits(draft.edits)).saved());
            var finished = new DesignApplication(host).execute(OPEN, file, EMPTY).project();
            assertDoesNotThrow(() -> new RelayCompiler(finished));
        }
    }

    @Test
    void nestedTemplateRoundTripsThroughUsbAndPersonalLibrary(@TempDir Path root) throws Exception {
        var diskId = UUID.randomUUID();
        var usbId = UUID.randomUUID();
        var path = new VolumeFile(true, usbId, "外发/复示组合.nbt");
        var child = Station6502Test.standardPacks().stream()
                .filter(pack -> pack.main().id.equals("Q")).findFirst().orElseThrow();
        var parent = new CombinationTemplate();
        parent.id = "QF";
        parent.name = "复示组合";
        parent.addRole(new CombinationTemplate.Role("section", "区段",
                cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind.COMBINATION, child.root(), 22, 148));
        var templates = new LinkedHashMap<>(child.templates());
        templates.put(parent.uuid, parent);
        var pack = CombinationTemplate.collect(parent.uuid, templates);
        try (var disk = new PathWorkVolume(diskId, root.resolve("disk"));
                var usb = new PathWorkVolume(usbId, root.resolve("usb"))) {
            var app = new DesignApplication(new Host(disk) {
                @Override public WorkVolume usb() { return usb; }
            });
            var export = app.execute(EXPORT_TEMPLATE, path.token(), TemplateLibrary.encode(pack));
            assertFalse(export.error(), export.message());
            assertTrue(disk.paths().isEmpty());
            assertTrue(usb.paths().contains(path.path()));
        }
        try (var disk = new PathWorkVolume(diskId, root.resolve("disk"));
                var usb = new PathWorkVolume(usbId, root.resolve("usb"))) {
            var host = new Host(disk) {
                @Override public WorkVolume usb() { return usb; }
            };
            host.scans = List.of(SurveyFixtures.station());
            var app = new DesignApplication(host);
            var station = app.execute(IMPORT, "", EMPTY).project();
            var result = app.execute(IMPORT_TEMPLATE, path.token(), EMPTY);
            assertFalse(result.error(), result.message());
            var received = result.catalog().exchange().get(pack.root());
            assertEquals(pack.templates().keySet(), received.templates().keySet());
            var edited = CombinationTemplate.edit(received);
            edited.edits.draft.name = "本机复示";
            var save = app.execute(STORE_TEMPLATE, "", TemplateLibrary.encode(CombinationTemplate.export(edited)));
            assertTrue(save.stored(), save.message());
            assertSame(station, app.current());
            assertEquals("复示组合", TemplateLibrary.read(usb, path.path()).main().name);
        }
        try (var disk = new PathWorkVolume(diskId, root.resolve("disk"))) {
            var app = new DesignApplication(new Host(disk));
            var restored = app.execute(LIBRARY, "", EMPTY).catalog().personal().get(pack.root());
            assertEquals("本机复示", restored.main().name);
            assertTrue(CombinationTemplate.sameDefinition(child.main(), restored.templates().get(child.root())));
            assertFalse(app.execute(DELETE_TEMPLATE, pack.root(), EMPTY).error());
            assertTrue(disk.paths().isEmpty());
        }
    }

    @Test
    void templateWriteAndDeleteSurviveIndexFailure(@TempDir Path root) throws Exception {
        try (var disk = new PathWorkVolume(UUID.randomUUID(), root)) {
            var host = new Host((WorkVolume) Proxy.newProxyInstance(WorkVolume.class.getClassLoader(),
                    new Class<?>[]{WorkVolume.class}, (o, method, args) -> {
                        if (method.getName().equals("listMeta")) throw new IOException("index unavailable");
                        return method.invoke(disk, args);
                    }));
            var app = new DesignApplication(host);
            var pack = Station6502Test.standardPacks().getFirst();
            var stored = app.execute(STORE_TEMPLATE, "", TemplateLibrary.encode(pack));
            assertFalse(stored.error());
            assertTrue(stored.stored());
            assertTrue(stored.message().contains("刷新失败"));
            assertEquals(1, disk.paths().size());
            var deleted = app.execute(DELETE_TEMPLATE, pack.root(), EMPTY);
            assertFalse(deleted.error());
            assertTrue(deleted.message().contains("刷新失败"));
            assertTrue(disk.paths().isEmpty());
            assertTrue(app.execute(LIBRARY, "", EMPTY).error());
        }
    }

    @Test
    void invalidInputDoesNotReplaceTheOpenProject(@TempDir Path root) throws Exception {
        try (var disk = new PathWorkVolume(UUID.randomUUID(), root)) {
            var host = new Host(disk);
            host.scans = List.of(SurveyFixtures.station());
            var app = new DesignApplication(host);
            var p = app.execute(IMPORT, "", EMPTY).project();
            assertTrue(app.execute(SAVE, "好", DesignFiles.edits(p.edits)).saved());
            var original = app.current();
            var broken = "坏文件".getBytes();
            disk.write(DesignFiles.path("坏"), broken);
            assertTrue(app.execute(OPEN, "坏", EMPTY).error());
            assertSame(original, app.current());
            assertArrayEquals(broken, disk.read(DesignFiles.path("坏")));
            assertFalse(app.execute(OPEN, "好", EMPTY).error());
            assertThrows(IllegalArgumentException.class, () -> AuthoringCodec.edits("null".getBytes()));
            assertThrows(IllegalArgumentException.class, () -> TemplateLibrary.decode("{}".getBytes(), TemplateLibrary.Catalog.class));
        }
    }
}
