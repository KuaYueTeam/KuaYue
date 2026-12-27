package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.storage.RailwayNbt;

import static cn.kycraft.kuayue.interlocking.design.StandardPorts.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.cbi.CbiPlanCodec;
import cn.kycraft.kuayue.interlocking.design.CbiOperatorPackets.Op;
import cn.kycraft.kuayue.interlocking.design.DesignApplication.Operation;
import cn.kycraft.kuayue.dispatch.StationMonitor;
import cn.kycraft.kuayue.interlocking.survey.SurveyDocument;
import cn.kycraft.kuayue.storage.PathWorkVolume;
import cn.kycraft.kuayue.storage.WorkVolume;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.*;

class CbiWorkstationTest {
    @Test
    void monitorOnlyAcceptsNavigationAndNumberReports() {
        var allowed = EnumSet.noneOf(Op.class);
        for (var op : Op.values()) {
            if (op.query() == null) continue;
            allowed.add(op);
            assertEquals(op.name(), op.query().name());
        }
        assertEquals(
                EnumSet.of(
                        Op.REFRESH,
                        Op.SELECT_HOST,
                        Op.LOAD_SCREEN,
                        Op.GENERATE_TEMP_SCREEN,
                        Op.REPORT_TRAIN),
                allowed);
        assertEquals(allowed.size(), StationMonitor.Query.values().length);
    }

    @Test
    void prefixCannotOperateAnotherThroatOrBlockEmergencyReset() {
        var prefix = new ZonePort("A", Set.of("p1", "p2"), Role.ZDA);
        assertTrue(CbiScreenLayout.validPair(prefix, new PointPort("A", "p1", Role.CA)));
        assertFalse(CbiScreenLayout.validPair(prefix, new PointPort("A", "p3", Role.CA)));
        assertFalse(CbiScreenLayout.validPair(prefix, new PointPort("B", "p1", Role.CA)));
        var release = new ZonePort("A", prefix.forkIds(), Role.QJA);
        assertFalse(CbiScreenLayout.validPair(release.withRole(Role.ZRA), new SectionPort("A", "t", Role.SGA)));
        assertTrue(CbiScreenLayout.validPair(release, new SectionPort("A", "t", Role.SGA)));
        assertFalse(CbiScreenLayout.validPair(release, new BlockPort("A", "t", Role.SGA)));
        assertTrue(CbiScreenLayout.isPrefixRole(Role.ZQA));
        assertFalse(CbiScreenLayout.isPrefixRole(Role.GDA));
    }

    @Test
    void surveyAndCurrentStationEditsExportDistinctArtifacts(@TempDir Path dir) throws Exception {
        var docs = RelayPlantTest.station("清河列车进路").sheets;
        try (var disk = new PathWorkVolume(UUID.randomUUID(), dir)) {
            var app =
                    new DesignApplication(
                            new DesignApplication.Host() {
                                public WorkVolume volume() {
                                    return disk;
                                }

                                public List<SurveyDocument> survey() {
                                    return docs;
                                }

                                public Map<String, CombinationTemplate.Pack> builtin() {
                                    return Map.of();
                                }

                                public String print(String name, InterlockingProject project) {
                                    throw new AssertionError(
                                            "CBI export cannot depend on a printer");
                                }
                            });
            var exported = app.execute(Operation.EXPORT_CBI_SCREEN, "清河", new byte[0]);
            assertFalse(exported.error(), exported.message());
            var screen = CbiScreenCodec.readFromVolume(disk, "清河");
            var roundTrip = CbiScreenCodec.decodeNbt(CbiScreenCodec.encodeNbt(screen));
            assertEquals(screen.controlPorts(), roundTrip.controlPorts());
            assertTrue(screen.controlPorts().stream().anyMatch(BlockPort.class::isInstance));
            assertTrue(screen.referencedPorts().stream().noneMatch(BlockPort.class::isInstance));
            assertTrue(app.execute(Operation.IMPORT, "", new byte[0]).imported());
            var local = new InterlockingProject(docs, new InterlockingProject.Edits());
            for (String gate : local.station.ends.keySet()) {
                local.station.configure(
                        gate,
                        new StationDesign.Profile(
                                StationDesign.LineLayout.DOUBLE,
                                StationDesign.Use.BOTH,
                                StationDesign.BlockEquipment.AUTO_FOUR,
                                StationDesign.Detection.TRACK_CIRCUIT,
                                StationDesign.BlockMode.AUTOMATIC,
                                false,
                                false));
            }
            new StationDiff(local).apply();
            assertTrue(local.edits.panels.isEmpty());
            var current =
                    app.execute(
                            Operation.EXPORT_CBI_SCREEN, "当前画面", DesignFiles.edits(local.edits));
            assertFalse(current.error(), current.message());
            assertFalse(CbiScreenCodec.readFromVolume(disk, "当前画面").pages().isEmpty());
            var plan = app.execute(Operation.EXPORT_CBI_PLAN, "清河", DesignFiles.edits(local.edits));
            assertFalse(plan.error(), plan.message());
            var loaded = CbiPlanCodec.readFromVolume(disk, CbiPlanCodec.pathFor("清河"));
            assertFalse(loaded.table().routes().isEmpty());
            assertTrue(app.current().edits.panels.isEmpty());
            for (String id : List.copyOf(local.station.data.routes.keySet())) local.station.delete(id);
            local.normalize();
            var empty = app.execute(Operation.EXPORT_CBI_PLAN, "清河", DesignFiles.edits(local.edits));
            assertFalse(empty.error(), empty.message());
            assertTrue(CbiPlanCodec.readFromVolume(disk, CbiPlanCodec.pathFor("清河")).table().routes().isEmpty());
            var invalid = RailwayNbt.read(DesignFiles.edits(local.edits));
            invalid.getCompound("Data").getCompound("station").remove("routes");
            assertThrows(IllegalArgumentException.class, () -> DesignFiles.decodeEdits(RailwayNbt.write(invalid)));
        }
    }
}
