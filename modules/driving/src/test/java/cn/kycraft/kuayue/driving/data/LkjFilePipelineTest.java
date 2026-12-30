package cn.kycraft.kuayue.driving.data;

import cn.kycraft.kuayue.storage.WorkFiles;

import cn.kycraft.kuayue.storage.PathWorkVolume;

import cn.kycraft.kuayue.storage.WorkVolume;

import static cn.kycraft.kuayue.driving.data.LkjData.*;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

class LkjFilePipelineTest {
    @TempDir Path root;

    static Project project() {
        UUID a = UUID.randomUUID(),
                b = UUID.randomUUID(),
                rid = UUID.randomUUID(),
                sig = UUID.randomUUID();
        var route =
                new Route(
                        rid,
                        1,
                        "独立测试线",
                        1000,
                        Direction.FORWARD,
                        a,
                        b,
                        List.of(new Mileage(0, 500, 10, 1), new Mileage(500, 1000, 31, 1)),
                        List.of(
                                new Grade(0, 400, 5),
                                new Grade(400, 430, -15),
                                new Grade(430, 1000, 0)),
                        List.of(
                                new SpeedLimit(0, 450, 80),
                                new SpeedLimit(450, 470, 35),
                                new SpeedLimit(470, 1000, 100)),
                        List.of(
                                new Signal(
                                        sig, "S1", SignalKind.BLOCK, Direction.FORWARD, 500, null)),
                        List.of(new StationPoint(a, 0, 0), new StationPoint(b, 1000, 1000)),
                        List.of(
                                new Boundary(UUID.randomUUID(), a, Direction.FORWARD, 40),
                                new Boundary(UUID.randomUUID(), b, Direction.FORWARD, 960)),
                        List.of(
                                new NeutralSection(
                                        UUID.randomUUID(),
                                        Direction.FORWARD,
                                        null,
                                        null,
                                        List.of(600d))),
                        List.of(new Curve(UUID.randomUUID(), 200, 300, 900, true)),
                        List.of(
                                new Facility(
                                        UUID.randomUUID(), FacilityKind.TUNNEL, "隧道", 700, 800)),
                        List.of(
                                new Correction(
                                        UUID.randomUUID(), sig, 500, Direction.FORWARD, true)),
                        List.of());
        return new Project(
                UUID.randomUUID(),
                "工程",
                "lkj/test/output",
                List.of(new Station(a, 1, "甲"), new Station(b, 2, "乙")),
                List.of(route),
                Set.of(rid));
    }

    @Test
    void oldOffsetCorrectionMustBeReboundBeforeCompilation() throws Exception {
        var tag = LkjDataCodec.writeProject(project());
        var route = tag.getList("routes", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0);
        route.getList("corrections", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0).putDouble("at", 498);
        var stale = LkjDataCodec.readProject(tag);
        var error = assertThrows(IllegalArgumentException.class, () -> LkjDataCodec.compile(stale));
        assertTrue(error.getMessage().contains("校正位置须与信号机一致"));
        var path = stale.routes().getFirst();
        var record = LkjProjectEdits.rows(stale, path.id()).stream()
                .filter(row -> row.kind() == LkjProjectEdits.Kind.CORRECTION).findFirst().orElseThrow();
        var fixed = LkjProjectEdits.edit(stale, path.id(), record.kind(), record.index(),
                LkjRecordSchema.displayFields(record.kind(), record.values()));
        var result = LkjDataCodec.load(LkjDataCodec.compile(fixed));
        assertTrue(result.valid());
        assertEquals(500, result.data().routes().getFirst().corrections().getFirst().at());
    }

    @Test
    void compressedFilesRoundTripLayersAndBatch() throws Exception {
        var p = project();
        var files = LkjDataCodec.compile(p);
        assertEquals(
                LkjDataCodec.OUTPUT_FILES, files.list().stream().map(WorkFiles.Entry::name).toList());
        for (var file : files.list()) {
            assertEquals(0x1f, Byte.toUnsignedInt(file.bytes()[0]));
            assertEquals(0x8b, Byte.toUnsignedInt(file.bytes()[1]));
        }
        var loaded = LkjDataCodec.load(files);
        assertTrue(loaded.valid(), loaded.issues().toString());
        assertTrue(LkjDataCodec.loadGps(files, loaded.data()).orElseThrow().paths().isEmpty());
        assertEquals(p.routes(), loaded.data().routes());
        assertEquals(p.stations(), loaded.data().stations());
        var decoded = LkjDataCodec.decodeProject(LkjDataCodec.encodeProject(p));
        assertEquals(p, decoded);
        var copy =
                LkjDataCodec.readFileArea(
                        LkjDataCodec.decompress(
                                LkjDataCodec.compress(LkjDataCodec.writeFileArea(files))));
        for (var file : files.list())
            assertArrayEquals(file.bytes(), copy.read(file.name()).orElseThrow().bytes());
    }

    @Test
    void individualIncompleteMixedAndCorruptFilesAreStoredButLoadInvalid() throws Exception {
        var first = LkjDataCodec.compile(project());
        var second = LkjDataCodec.compile(project());
        var area = new WorkFiles();
        area.put(first.read("2KDATA.ZMB").orElseThrow());
        assertFalse(LkjDataCodec.load(area).valid());
        area.put(first.read("2KDATA.XLB").orElseThrow());
        area.put(second.read("2KDATA.DAT").orElseThrow());
        assertFalse(LkjDataCodec.load(area).valid());
        area.put(first.read("2KDATA.DAT").orElseThrow());
        assertTrue(LkjDataCodec.load(area).valid());
        area.put("2KDATA.DAT", new byte[] {1, 2, 3});
        assertFalse(LkjDataCodec.load(area).valid());
        assertArrayEquals(new byte[] {1, 2, 3}, area.read("2KDATA.DAT").orElseThrow().bytes());
    }

    @Test
    void editingAndFileBytesHaveIndependentLifetimes() throws Exception {
        var p = project();
        var files = LkjDataCodec.compile(p);
        var loaded = LkjDataCodec.load(files).data();
        byte[] bytes = files.read("2KDATA.DAT").orElseThrow().bytes();
        bytes[0] = 0;
        assertTrue(LkjDataCodec.load(files).valid());
        var changed =
                LkjProjectEdits.edit(p, p.routes().getFirst().id(), LkjProjectEdits.Kind.LIMIT, 0, java.util.Map.ofEntries(java.util.Map.entry("from", "0"), java.util.Map.entry("to", "450"), java.util.Map.entry("kmh", "50")));
        assertEquals(80, loaded.routes().getFirst().limits().getFirst().kmh());
        assertEquals(50, changed.routes().getFirst().limits().getFirst().kmh());
        files.clear();
        assertEquals(p.routes(), loaded.routes());
    }

    @Test
    void compileSavesBeforeValidationAndPreservesOldOutputOnFailure() throws Exception {
        var volume = new PathWorkVolume(UUID.randomUUID(), root);
        var service = new LkjProjectService(volume);
        var p = project();
        assertTrue(service.compile("lkj/test/project.nbt", p).published());
        byte[] previous = volume.read("lkj/test/output/2KDATA.DAT");
        var invalid =
                LkjProjectEdits.delete(
                        p, p.routes().getFirst().id(), LkjProjectEdits.Kind.LIMIT, 1);
        assertFalse(service.compile("lkj/test/project.nbt", invalid).published());
        assertEquals(invalid, service.open("lkj/test/project.nbt"));
        assertArrayEquals(previous, volume.read("lkj/test/output/2KDATA.DAT"));
    }

    @Test
    void outputDirectoryCanContainSavedProjectAndUnrelatedFiles() throws Exception {
        var volume = new PathWorkVolume(UUID.randomUUID(), root);
        var service = new LkjProjectService(volume);
        var base = project();
        var p =
                new Project(
                        base.id(),
                        base.name(),
                        "lkj/test",
                        base.stations(),
                        base.routes(),
                        base.includedRoutes());
        volume.write("lkj/test/notes.txt", new byte[] {17, 29});
        volume.write("lkj/test/nested/keep.txt", new byte[] {42});
        assertTrue(service.compile("lkj/test/project.nbt", p).published());
        assertEquals(p, service.open("lkj/test/project.nbt"));
        assertArrayEquals(new byte[] {17, 29}, volume.read("lkj/test/notes.txt"));
        assertArrayEquals(new byte[] {42}, volume.read("lkj/test/nested/keep.txt"));
    }

    @Test
    void outputStagingFailurePreservesOldFilesAndSavedProject() throws Exception {
        var volume = new PathWorkVolume(UUID.randomUUID(), root);
        var service = new LkjProjectService(volume);
        var p = project();
        volume.write("lkj/test/output/2KDATA.ZMB", new byte[] {4, 5});
        Files.createDirectories(root.resolve("lkj/test/output/2KDATA.DAT"));
        assertThrows(IOException.class, () -> service.compile("lkj/test/project.nbt", p));
        assertEquals(p, service.open("lkj/test/project.nbt"));
        assertArrayEquals(new byte[] {4, 5}, volume.read("lkj/test/output/2KDATA.ZMB"));
    }

    @Test
    void failureBeforeSaveDoesNotStartCompilation() throws Exception {
        var actual = new PathWorkVolume(UUID.randomUUID(), root);
        var volume =
                new WorkVolume() {
                    public List<String> paths() throws IOException { return actual.paths(); }

                    public UUID id() {
                        return actual.id();
                    }

                    public byte[] read(String p) throws IOException {
                        return actual.read(p);
                    }

                    public void write(String p, byte[] b) throws IOException {
                        throw new IOException("read-only");
                    }

                    public List<WorkFiles.Entry> list(String p) throws IOException {
                        return actual.list(p);
                    }

                    public void delete(String p) {}

                    public void publish(String p, WorkFiles f) {
                        fail("must not publish after save failure");
                    }
                };
        assertThrows(
                IOException.class,
                () -> new LkjProjectService(volume).compile("project.nbt", project()));
    }

    @Test
    void everyJourneyIsValidatedEvenWhenOldSelectionSetExcludesIt() {
        var p = project();
        var r = p.routes().getFirst();
        var bad =
                new Route(
                        UUID.randomUUID(),
                        1,
                        "未参与",
                        500,
                        Direction.FORWARD,
                        null,
                        null,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of());
        var unrelated =
                new Project(
                        p.id(),
                        p.name(),
                        p.outputDirectory(),
                        p.stations(),
                        List.of(r, bad),
                        p.includedRoutes());
        assertTrue(
                LkjValidator.check(unrelated).stream()
                        .anyMatch(i -> i.severity() == Severity.ERROR));
        var included =
                new Project(
                        p.id(),
                        p.name(),
                        p.outputDirectory(),
                        p.stations(),
                        List.of(r, bad),
                        Set.of(r.id(), bad.id()));
        assertTrue(
                LkjValidator.check(included).stream()
                        .anyMatch(
                                i ->
                                        i.location().contains(bad.id().toString())
                                                && i.message().contains("缺口")));
    }

    @Test
    void automaticNumbersStayStableAfterEditAndDuplicateIsLocated() {
        var p = project();
        var r = p.routes().getFirst();
        var edited =
                LkjProjectEdits.edit(p, r.id(), LkjProjectEdits.Kind.ROUTE, 0, java.util.Map.ofEntries(java.util.Map.entry("number", "81"), java.util.Map.entry("name", "改号"), java.util.Map.entry("length", "1000"), java.util.Map.entry("direction", "FORWARD")));
        assertEquals(81, edited.routes().getFirst().number());
        assertEquals(r.id(), edited.routes().getFirst().id());
        var added =
                LkjProjectEdits.edit(edited, r.id(), LkjProjectEdits.Kind.ROUTE, -1, java.util.Map.ofEntries(java.util.Map.entry("number", ""), java.util.Map.entry("name", "另一线"), java.util.Map.entry("length", "1000"), java.util.Map.entry("direction", "FORWARD")));
        assertEquals(82, added.routes().getLast().number());
        assertEquals(81, added.routes().getFirst().number());
    }

    @Test
    void replacementVolumeKeepsSameBusinessPathsAndRejectsEscape() throws Exception {
        var volume = new PathWorkVolume(UUID.randomUUID(), root);
        var service = new LkjProjectService(volume);
        service.compile("lkj/test/project.nbt", project());
        assertEquals(4, volume.list("lkj/test/output").size());
        assertThrows(IOException.class, () -> volume.write("../escape", new byte[] {1}));
        assertThrows(IOException.class, () -> volume.read(root.resolve("absolute").toString()));
    }

    @Test
    void optionalConnectionCannotHideIncompleteBranch() {
        var p = project();
        var id = p.routes().getFirst().id();
        p =
                LkjProjectEdits.edit(p, id, LkjProjectEdits.Kind.ROUTE, -1, java.util.Map.ofEntries(java.util.Map.entry("number", "2"), java.util.Map.entry("name", "分支"), java.util.Map.entry("length", "500"), java.util.Map.entry("direction", "FORWARD")));
        var branch = p.routes().getLast().id();
        p =
                LkjProjectEdits.edit(p, id, LkjProjectEdits.Kind.SIGNAL, -1, java.util.Map.ofEntries(java.util.Map.entry("number", "A"), java.util.Map.entry("kind", "BLOCK"), java.util.Map.entry("direction", "FORWARD"), java.util.Map.entry("at", "200"), java.util.Map.entry("station", ""), java.util.Map.entry("automatic", "false"), java.util.Map.entry("huAdvance", "DEFAULT")));
        p =
                LkjProjectEdits.edit(p, id, LkjProjectEdits.Kind.CONNECTION, -1, java.util.Map.ofEntries(java.util.Map.entry("previousSignal", p.routes().getFirst().signals().stream().filter(sg -> sg.number().equals("A")).findFirst().orElseThrow().id().toString()), java.util.Map.entry("switchSignal", p.routes().getFirst().signals().stream().filter(sg -> sg.number().equals("S1")).findFirst().orElseThrow().id().toString()), java.util.Map.entry("kind", "BRANCH"), java.util.Map.entry("defaultNumber", "0")));
        p =
                LkjProjectEdits.edit(p, id, LkjProjectEdits.Kind.CHOICE, -1, java.util.Map.ofEntries(java.util.Map.entry("connection", "1"), java.util.Map.entry("number", ""), java.util.Map.entry("name", "默认支线"), java.util.Map.entry("route", branch.toString()), java.util.Map.entry("entryAt", "0"), java.util.Map.entry("direction", "FORWARD")));
        p =
                new Project(
                        p.id(),
                        p.name(),
                        p.outputDirectory(),
                        p.stations(),
                        p.routes(),
                        Set.of(id, branch));
        var issues = LkjValidator.check(p);
        assertFalse(
                issues.stream()
                        .anyMatch(
                                i ->
                                        i.location().contains(branch.toString())
                                                && i.location().contains("坡段")
                                                && i.message().contains("缺口")));
        assertTrue(
                issues.stream()
                        .anyMatch(
                                i ->
                                        i.location().contains(branch.toString())
                                                && i.location().contains("限速")
                                                && i.message().contains("缺口")));
    }

    @Test
    void editedStationNumberKeepsUuidReferencesInCompiledData() throws Exception {
        var p = project();
        var r = p.routes().getFirst();
        var station = r.stations().getFirst().stationId();
        p =
                LkjProjectEdits.edit(p, r.id(), LkjProjectEdits.Kind.STATION, 0, java.util.Map.ofEntries(java.util.Map.entry("number", "51"), java.util.Map.entry("name", "甲改号"), java.util.Map.entry("at", "0"), java.util.Map.entry("alignmentAt", "0")));
        var loaded = LkjDataCodec.load(LkjDataCodec.compile(p));
        assertTrue(loaded.valid());
        assertEquals(station, loaded.data().routes().getFirst().startStationId());
        assertEquals(
                51,
                loaded.data().stations().stream()
                        .filter(s -> s.id().equals(station))
                        .findFirst()
                        .orElseThrow()
                        .number());
    }

    @Test
    void stationPointsNeverClipTheImportedCoverage() throws Exception {
        var p = project();
        var id = p.routes().getFirst().id();
        p =
                LkjProjectEdits.edit(p, id, LkjProjectEdits.Kind.STATION, 0, java.util.Map.ofEntries(java.util.Map.entry("number", "1"), java.util.Map.entry("name", "甲"), java.util.Map.entry("at", "100"), java.util.Map.entry("alignmentAt", "100")));
        p =
                LkjProjectEdits.edit(p, id, LkjProjectEdits.Kind.STATION, 1, java.util.Map.ofEntries(java.util.Map.entry("number", "2"), java.util.Map.entry("name", "乙"), java.util.Map.entry("at", "900"), java.util.Map.entry("alignmentAt", "900")));
        var service = new LkjProjectService(new PathWorkVolume(UUID.randomUUID(), root));
        assertTrue(service.compile("lkj/test/project.nbt", p).published());
        assertEquals(1000, service.open("lkj/test/project.nbt").routes().getFirst().length());
        var loaded = LkjDataCodec.load(LkjDataCodec.compile(p));
        assertTrue(loaded.valid());
        var route = loaded.data().routes().getFirst();
        assertEquals(1000, route.length());
        assertEquals(10, route.mileage().getFirst().kilometreAtFrom(), 1e-9);
        assertEquals(500, route.signals().getFirst().at());
        assertEquals(100, route.stations().getFirst().at());
        assertEquals(900, route.stations().getLast().at());
    }
}
