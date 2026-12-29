package cn.kycraft.kuayue.driving;

import static cn.kycraft.kuayue.driving.data.LkjDataCodec.GPS_FILE;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.card.LkjCardFile;
import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.kuayue.driving.survey.LkjLineMap;
import cn.kycraft.kuayue.interlocking.survey.LkjReverseJourneyTest;
import cn.kycraft.kuayue.interlocking.survey.ThreeStationSurvey;
import cn.kycraft.kuayue.storage.PathWorkVolume;
import cn.kycraft.kuayue.storage.WorkFiles;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.*;

class LkjGpsStorageTest {
    @Test
    void threeStationGeometryUsesEachAdoptedPathAndItsOwnDistance() throws Exception {
        var project = ThreeStationSurvey.project().withLibrary(List.of());
        var files = LkjDataCodec.compile(project);
        var lines = LkjDataCodec.load(files).data();
        var gps = LkjDataCodec.loadGps(files, lines).orElseThrow();
        assertEquals(8, gps.paths().size());
        assertEquals(lines.batchId(), gps.batchId());
        var entryDistances = new TreeSet<Double>();
        for (var route : lines.routes()) {
            var path = project.survey().path(route.id()).orElseThrow();
            var geometry = gps.paths().get(route.id());
            assertEquals(path.sections().getFirst().drawing().document().dimension(), geometry.dimension());
            for (var signal : route.signals()) {
                var xyz = LkjLineMap.point(geometry.points(), signal.at());
                assertEquals(0, path.pointAt(signal.at()).orElseThrow().point().xyz().distanceTo(xyz), 1e-6);
                if (route.lineDirection() == LkjData.LineDirection.DOWN && signal.number().equals("X乙")) {
                    assertEquals(1100, xyz.x, 1e-6);
                    entryDistances.add(signal.at());
                }
            }
        }
        assertEquals(Set.of(1100d, 1120d), entryDistances);
    }

    @Test
    void onlyNumberedJourneysReachTheOutputDirectory(@TempDir Path root) throws Exception {
        var p = LkjReverseJourneyTest.fixture();
        var project = LkjProjectEdits.renumber(p, p.journeys().getFirst().id(), "11", "");
        try (var disk = new PathWorkVolume(UUID.randomUUID(), root)) {
            var service = new LkjProjectService(disk);
            assertTrue(service.compile("project.nbt", project).published());
            var files = new WorkFiles();
            for (var f : disk.list(project.outputDirectory())) files.put(f);
            var lines = LkjDataCodec.load(files).data();
            var gps = LkjDataCodec.loadGps(files, lines).orElseThrow();
            assertEquals(2, gps.paths().size());
            assertEquals(Set.of(project.journeys().getFirst().upRouteId(), project.journeys().getFirst().downRouteId()),
                    gps.paths().keySet());
            assertEquals(project, service.open("project.nbt"));
        }
    }

    @Test
    void optionalFileCanTravelAloneAndSurvivesHostSaveUntilRemoved(@TempDir Path root) throws Exception {
        var files = LkjDataCodec.compile(ThreeStationSurvey.project());
        var card = new WorkFiles();
        card.put(files.read(GPS_FILE).orElseThrow());
        var path = root.resolve("card.nbt");
        LkjCardFile.write(path, card);
        var read = LkjCardFile.read(path);
        assertEquals(1, read.list().size());
        assertFalse(LkjDataCodec.load(read).valid());

        var rig = new LkjHostEventTest.Rig();
        var host = rig.host;
        host.fileArea().clear();
        files.delete(GPS_FILE);
        files.list().forEach(host.fileArea()::put);
        assertTrue(host.restart(rig.a).accepted());
        assertTrue(host.gpsData().isEmpty());
        var batch = host.runtime().data().batchId();
        host.fileArea().put(read.read(GPS_FILE).orElseThrow());
        assertTrue(host.gpsData().isEmpty());
        assertTrue(host.restart(rig.a).accepted());
        assertEquals(batch, host.gpsData().orElseThrow().batchId());

        var restored = new LkjMonitorHost(host.id(), host.save());
        assertEquals(host.gpsData(), restored.gpsData());
        assertTrue(host.fileArea().delete(GPS_FILE));
        assertTrue(host.restart(rig.a).accepted());
        assertTrue(host.gpsData().isEmpty());
        assertEquals(batch, host.runtime().data().batchId());
        for (var entry : files.list())
            assertArrayEquals(entry.bytes(), host.fileArea().read(entry.name()).orElseThrow().bytes());
    }

    @Test
    void staleAndCorruptGpsNeverReplaceOrDisableBasicLines() throws Exception {
        var rig = new LkjHostEventTest.Rig();
        var host = rig.host;
        var p = ThreeStationSurvey.project();
        var old = LkjDataCodec.compile(p);
        old.list().forEach(host.fileArea()::put);
        assertTrue(host.restart(rig.a).accepted());
        assertTrue(host.gpsData().isPresent());
        var next = LkjDataCodec.compile(p);
        for (String name : LkjDataCodec.FILES) host.fileArea().put(next.read(name).orElseThrow());
        var mixed = host.restart(rig.a);
        assertTrue(mixed.accepted());
        assertTrue(mixed.reason().contains("混批"));
        assertEquals(LkjDataCodec.load(next).data().batchId(), host.runtime().data().batchId());
        assertTrue(host.gpsData().isEmpty());
        var corrupt = new byte[] {1, 2, 3};
        host.fileArea().put(GPS_FILE, corrupt);
        var damaged = host.restart(rig.a);
        assertTrue(damaged.accepted());
        assertTrue(damaged.reason().contains(GPS_FILE));
        var restored = new LkjMonitorHost(host.id(), host.save());
        assertTrue(restored.filesValid());
        assertTrue(restored.gpsData().isEmpty());
        assertArrayEquals(corrupt, restored.fileArea().read(GPS_FILE).orElseThrow().bytes());
        host.fileArea().put(next.read(GPS_FILE).orElseThrow());
        assertEquals(LkjRuntime.Result.yes(), host.restart(rig.a));
        assertEquals(host.runtime().data().batchId(), host.gpsData().orElseThrow().batchId());
    }

    @Test
    void malformedSamplesAndForeignRoutesFailOnlyGps() throws Exception {
        var files = LkjDataCodec.compile(ThreeStationSurvey.project());
        var lines = LkjDataCodec.load(files).data();
        var tag = LkjDataCodec.decompress(files.read(GPS_FILE).orElseThrow().bytes());
        var row = tag.getList("paths", Tag.TAG_COMPOUND).getCompound(0);
        var points = row.getLongArray("points");
        for (int index : new int[] {1, 4, points.length - 4}) {
            var invalid = points.clone();
            invalid[index] = Double.doubleToLongBits(index == 1 ? Double.NaN : index == 4 ? 0 : 99999);
            row.putLongArray("points", invalid);
            files.put(GPS_FILE, LkjDataCodec.compress(tag));
            assertThrows(IllegalArgumentException.class, () -> LkjDataCodec.loadGps(files, lines));
        }
        row.putLongArray("points", points);
        row.putUUID("route", UUID.randomUUID());
        files.put(GPS_FILE, LkjDataCodec.compress(tag));
        assertThrows(IllegalArgumentException.class, () -> LkjDataCodec.loadGps(files, lines));
        assertTrue(LkjDataCodec.load(files).valid());
    }
}
