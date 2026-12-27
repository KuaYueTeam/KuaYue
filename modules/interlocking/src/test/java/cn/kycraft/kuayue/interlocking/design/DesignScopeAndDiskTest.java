package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.survey.Phase1MultiAreaTest.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.cbi.CbiPlanCodec;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;
import cn.kycraft.kuayue.interlocking.survey.Station6502Test;
import cn.kycraft.kuayue.interlocking.survey.SurveyDocument;
import cn.kycraft.kuayue.storage.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;

class DesignScopeAndDiskTest {
    @Test
    void templateNamesDoNotCollideWithProjectNamesOrHideLegacyFilesFromTheIndex() {
        var folder = new VolumeFile(false, UUID.randomUUID(), "文件/");
        var template = folder.child(DiskPicker.stem("DD.nbt", ".combo.nbt"), ".combo.nbt");
        var project = folder.child("DD", ".nbt");
        assertEquals("文件/DD.combo.nbt", template.path());
        assertEquals("DD", DiskPicker.stem("DD.combo.nbt", ".combo.nbt"));
        assertTrue(DiskPicker.template(template));
        assertFalse(DiskPicker.template(project));
        assertTrue(DiskPicker.template(new VolumeFile(true, UUID.randomUUID(), "组合交换/旧.nbt")));
        assertEquals(List.of(template, project), DiskPicker.files(List.of(project.token(), template.token()), folder));
    }

    @Test
    void trialReinstallsOnlyReturningFieldFeedbackAcrossInPlaceEditsAndUndo() throws Exception {
        var a = qinghe("甲站", 0, "A_");
        var b = qinghe("乙站", 300, "B_");
        var p = configured(List.of(a, b), List.of(a.id(), b.id()));
        var trial = new DesignTrial(p);
        var active = new LinkedHashSet<>(p.plan.of(Kind.TRACK));
        var full = DesignFiles.encodeProject(p);
        p.station.data.managedAreas.remove(b.id());
        p.normalize();
        active.removeAll(p.objects.keySet());
        assertFalse(active.isEmpty());
        String kept = p.plan.of(Kind.TRACK).stream().filter(id -> !p.partWays.containsKey(id))
                .findFirst().orElseThrow();
        trial.occupation(kept, LogicGraph.Value.UNKNOWN);
        trial.retain(p);
        assertEquals(LogicGraph.Value.OFF, trial.get(kept, "接收有效"));
        for (String id : active) assertEquals(LogicGraph.Value.UNKNOWN, trial.get(id, "接收有效"));
        var reopened = DesignFiles.decode(full);
        trial.retain(reopened);
        assertEquals(LogicGraph.Value.OFF, trial.get(kept, "接收有效"));
        var clean = new DesignTrial(reopened);
        int checks = 0;
        for (String id : active) {
            if (reopened.partWays.containsKey(id)) continue;
            assertEquals(LogicGraph.Value.ON, clean.get(id, "接收有效"));
            assertEquals(clean.get(id, "接收有效"), trial.get(id, "接收有效"));
            checks++;
        }
        assertTrue(checks > 0);
        trial.retain(p);
        p.station.data.managedAreas.add(b.id());
        p.normalize();
        trial.retain(p);
        assertEquals(LogicGraph.Value.OFF, trial.get(kept, "接收有效"));
        for (String id : active) if (!p.partWays.containsKey(id))
            assertEquals(LogicGraph.Value.ON, trial.get(id, "接收有效"));
    }

    @Test
    void addingParkingAndReopeningSheetsKeepEquipmentNumbers() throws Exception {
        var all = new ArrayList<>(List.of(qinghe("甲站", 0, "A_"), qinghe("乙站", 300, "B_"),
                qinghe("丙站", 600, "C_")));
        all.sort(Comparator.comparing(SurveyDocument::id));
        var a = all.get(0);
        var b = all.get(1);
        var c = all.get(2);
        // The compiler visits the previously unmanaged sheet first by UUID.
        var p = configured(all, List.of(c.id()));
        String manual = p.plan.of(Kind.POINTS).iterator().next();
        DesignOperations.rename(p, manual, "手编岔");
        var names = new HashMap<String, String>();
        checkNumbers(p, names);
        p.station.data.managedAreas.add(a.id());
        p.normalize();
        checkNumbers(p, names);
        p.station.data.managedAreas.remove(c.id());
        p.normalize();
        checkNumbers(p, names);
        p.station.data.managedAreas.add(b.id());
        p.normalize();
        checkNumbers(p, names);
        var reopened = DesignFiles.decode(DesignFiles.encodeProject(p));
        checkNumbers(reopened, names);
        reopened.station.data.managedAreas.add(c.id());
        reopened.normalize();
        checkNumbers(reopened, names);
        assertEquals("手编岔", reopened.name(manual));
        var finalProject = DesignFiles.decode(DesignFiles.encodeProject(reopened));
        checkNumbers(finalProject, names);
        assertTrue(names.keySet().stream().allMatch(finalProject.objects::containsKey));
    }

    private static void checkNumbers(InterlockingProject p, Map<String, String> names) {
        for (var k : List.of(Kind.POINTS, Kind.TRACK, Kind.JOINT, Kind.AXLE_COUNTER)) {
            var used = new HashSet<String>();
            for (var id : p.plan.of(k)) {
                assertTrue(used.add(p.name(id)), () -> "Duplicate " + p.name(id));
                names.putIfAbsent(id, p.name(id));
                assertEquals(names.get(id), p.name(id), k + " " + id);
            }
        }
    }

    @Test
    void reorderKeepsDeletedRouteAndPreviouslyAcceptedSurveyFacts() throws Exception {
        var a = qinghe("甲站", 0, "A_");
        var b = qinghe("乙站", 300, "B_");
        var p = configured(List.of(a, b), List.of(a.id(), b.id()));
        new StationDiff(p).apply();
        var data = p.station.data;
        String deleted = data.routes.keySet().iterator().next();
        p.station.delete(deleted);
        p.normalize();
        var baseline = Map.copyOf(data.baseline);
        Collections.swap(data.managedAreas, 0, 1);
        p.normalize();
        assertEquals(baseline, data.baseline);
        var reopened = DesignFiles.decode(DesignFiles.encodeProject(p));
        var diff = new StationDiff(reopened);
        assertTrue(diff.selected.isEmpty());
        diff.apply();
        assertFalse(reopened.station.data.routes.containsKey(deleted));
    }

    @Test
    void generatedCabinetsBelongToOneSheetAndReturnWithTheirTopology() throws Exception {
        var a = qinghe("甲站", 0, "A_");
        var b = qinghe("乙站", 300, "B_");
        var p = configured(List.of(a, b), List.of(a.id(), b.id()));
        new StationDiff(p).apply();
        var packs = Station6502Test.standardPacks();
        var q = packs.stream().filter(pack -> pack.main().id.equals("Q")
                && pack.root().equals("aee0806c-6559-3cb9-aa85-07ac22f10b03")).findFirst().orElseThrow();
        var edited = q.main().copy();
        edited.name = "工程自用 Q";
        p.edits.templates.put(q.root(), edited);
        var drawing = Station6502.generate(p, packs).project();
        assertEquals(edited.name, drawing.edits.templates.get(q.root()).name);
        assertTrue(drawing.edits.instances.values().stream().noneMatch(i -> i.template().equals(q.root())));
        var original = Set.copyOf(drawing.edits.instances.keySet());
        var gates = drawing.station.ends.values().stream()
                .filter(g -> g.area().equals(a.id().toString())).findFirst().orElseThrow();
        DesignOperations.rename(drawing, gates.gate(), "甲站入口");
        drawing.station.data.managedAreas.remove(a.id());
        drawing.normalize();
        var field = DesignFiles.decode(DesignFiles.encode(drawing));
        assertEquals(List.of(b.id()), field.available.stream().map(SurveyDocument::id).toList());
        assertTrue(field.edits.parked.isEmpty());
        assertFalse(field.edits.names.containsKey(gates.gate()));
        assertEquals(original.size() / 2, field.edits.instances.size());
        assertTrue(field.check().isEmpty());
        assertFalse(new RelayPlan(field).list.isEmpty());
        var restored = DesignFiles.decode(DesignFiles.encodeProject(drawing));
        var suspended = restored.edits.parked.get(a.id().toString());
        var instance = suspended.instances.entrySet().iterator().next();
        String template = instance.getValue().template();
        String previousName = suspended.templates.get(template).name;
        restored.edits.templates.get(template).name = "仅改在用组合";
        restored.station.data.managedAreas.add(a.id());
        restored.normalize();
        assertEquals(original, restored.edits.instances.keySet());
        assertEquals("仅改在用组合", restored.edits.templates.get(template).name);
        String returned = restored.edits.instances.get(instance.getKey()).template();
        assertNotEquals(template, returned);
        assertEquals(previousName, restored.edits.templates.get(returned).name);
        assertEquals("甲站入口", restored.name(gates.gate()));
        assertTrue(restored.check().isEmpty(), () -> restored.check().stream().limit(4).toList().toString());
    }

    @Test
    void nestedFoldersAndDriveIdentitySurviveTheWorkspaceProtocol(@TempDir Path root) throws Exception {
        var sheet = qinghe("甲站", 0, "A_");
        try (var hard = new PathWorkVolume(UUID.randomUUID(), root.resolve("hard"));
             var usb = new PathWorkVolume(UUID.randomUUID(), root.resolve("usb"))) {
            var host = new DesignApplication.Host() {
                WorkVolume removable = usb;
                List<SurveyDocument> scans = List.of(sheet);
                public WorkVolume usb() { return removable; }
                public WorkVolume volume() { return hard; }
                public List<SurveyDocument> survey() { return scans; }
                public Map<String, CombinationTemplate.Pack> builtin() { return Map.of(); }
                public String print(String name, InterlockingProject p) { throw new AssertionError(); }
            };
            var app = new DesignApplication(host);
            var files = app.execute(DesignApplication.Operation.PICK, "SAVE", new byte[0]);
            var index = DesignWorkspaceCodec.read(DesignWorkspaceCodec.write(files)).files();
            assertEquals(2, DiskPicker.directories(index, true).size());
            var dir = new VolumeFile(true, usb.id(), "").child("一线", "/").child("草稿", "/");
            var saved = dir.child("甲站", ".nbt");
            assertTrue(app.execute(DesignApplication.Operation.IMPORT, "", new byte[0]).imported());
            var project = configured(List.of(sheet), List.of(sheet.id()));
            var edits = DesignFiles.edits(project.edits);
            var result = app.execute(DesignApplication.Operation.SAVE, saved.token(), edits);
            assertTrue(result.saved(), result.message());
            assertTrue(hard.paths().isEmpty());
            var open = app.execute(DesignApplication.Operation.PICK, "OPEN", new byte[0]).files();
            assertEquals(List.of(dir), DiskPicker.directories(open, false));
            assertEquals(List.of(saved), DiskPicker.files(open, dir));
            assertNotNull(app.execute(DesignApplication.Operation.OPEN, saved.token(), new byte[0]).project());
            var plan = dir.child("车站", ".cbi_plan");
            var export = app.execute(DesignApplication.Operation.EXPORT_CBI_PLAN, plan.token(), edits);
            assertFalse(export.error(), export.message());
            assertTrue(CbiPlanCodec.listInVolume(usb).contains(plan.path()));
            assertFalse(CbiPlanCodec.readFromVolume(usb, plan.path()).table().routes().isEmpty());
            var screen = dir.child("画面", ".cbi_screen");
            var custom = CbiScreenLayout.generate(project.sheets, "保留原画面").withReadOnly(true);
            project.edits.cbiScreens.put("自定", custom);
            var out = app.execute(DesignApplication.Operation.EXPORT_CBI_SCREEN, screen.token(),
                    DesignFiles.edits(project.edits));
            assertFalse(out.error(), out.message());
            assertTrue(CbiScreenCodec.decode(usb.read(screen.path())).readOnly());
            var other = qinghe("乙站", 300, "B_");
            host.scans = List.of(sheet, other);
            assertTrue(app.execute(DesignApplication.Operation.IMPORT, "", new byte[0]).imported());
            var both = configured(host.scans, List.of(sheet.id(), other.id()));
            both.station.data.managedAreas.remove(other.id());
            both.normalize();
            host.scans = List.of(sheet);
            var update = app.execute(DesignApplication.Operation.UPDATE, "", DesignFiles.edits(both.edits));
            assertTrue(update.update(), update.message());
            assertEquals(2, update.project().available.size());
            assertEquals(1, update.project().sheets.size());
            assertTrue(app.execute(DesignApplication.Operation.APPLY, "", new byte[0]).applied());
            host.removable = hard;
            assertTrue(app.execute(DesignApplication.Operation.OPEN, saved.token(), new byte[0]).error());
            assertTrue(app.execute(DesignApplication.Operation.SAVE, saved.token(), edits).error());
            assertTrue(hard.paths().isEmpty());
            assertThrows(IllegalArgumentException.class, () -> dir.child("../乙站", ".nbt"));
            assertFalse(VolumeFile.screen("一线/../画面.cbi_screen"));
        }
    }

    @Test
    void deeplyNestedTemplatesValidateInDependencyOrderAndDetectCycles() {
        var all = new LinkedHashMap<String, CombinationTemplate>();
        CombinationTemplate first = null, last = null;
        for (int i = 0; i < 3000; i++) {
            var next = new CombinationTemplate();
            next.id = next.name = "N" + i;
            all.put(next.uuid, next);
            if (first == null) first = next;
            if (last != null) last.addRole(new CombinationTemplate.Role("N", "下一级", Kind.COMBINATION, next.uuid, 1, 1));
            last = next;
        }
        String root = first.uuid;
        assertEquals(3000, CombinationTemplate.collect(root, all).templates().size());
        last.addRole(new CombinationTemplate.Role("N", "循环", Kind.COMBINATION, root, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> CombinationTemplate.collect(root, all));
    }

    @Test
    void movedLightsAndCaptionChangesRequireAFullBoard() {
        var caption = new RelayTile.Caption(1, 1, "X", 10);
        var line = new RelayTile.Stroke(0, 0, 1, 1, 0, false);
        var original = face(caption, line);
        assertTrue(RelayTile.sameLayout(original, face(caption, new RelayTile.Stroke(0, 0, 1, 1, 1, false))));
        assertFalse(RelayTile.sameLayout(original, face(caption, new RelayTile.Stroke(1, 0, 1, 1, 0, false))));
        assertFalse(RelayTile.sameLayout(original, face(new RelayTile.Caption(1, 1, "S", 10), line)));
    }

    private RelayTile.Face face(RelayTile.Caption caption, RelayTile.Stroke stroke) {
        return new RelayTile.Face(0, 0, "盘", null, List.of(), List.of(stroke), List.of(), List.of(caption));
    }
}
