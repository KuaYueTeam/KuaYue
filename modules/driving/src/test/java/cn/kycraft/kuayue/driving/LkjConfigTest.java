package cn.kycraft.kuayue.driving;

import com.electronwill.nightconfig.core.CommentedConfig;
import net.neoforged.fml.config.IConfigSpec;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LkjConfigTest {
    static void load( CommentedConfig values) {
        LkjConfig.SPEC.correct(values);
        // FML's loaded-config implementation is package-private and its interface is sealed.
        // Use the real in-memory configuration holder without opening or writing a world file.
        try {
            var constructor = Class.forName("net.neoforged.fml.config.LoadedConfig")
                    .getDeclaredConstructor(CommentedConfig.class, java.nio.file.Path.class,
                            net.neoforged.fml.config.ModConfig.class);
            constructor.setAccessible(true);
            LkjConfig.SPEC.acceptConfig((IConfigSpec.ILoadedConfig) constructor.newInstance(values, null, null));
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    @Test
    void configReloadChangesPreviewAndIndependentWindowsWithoutChangingTrainLengthOrCurrentLimit() throws Exception {
        var values = CommentedConfig.inMemory();
        load(values);
        try {
            assertEquals(2000, LkjConfig.previewDistanceMeters());
            assertEquals(50, LkjConfig.automaticWindowMeters());
            assertEquals(300, LkjConfig.manualWindowMeters());
            var rig = new LkjHostEventTest.Rig();
            rig.request(rig.displayA, LkjHostEvents.Action.START, java.util.List.of(), 0);
            rig.cycle(0);
            double length = rig.host.runtime().trainLength();
            double limit = rig.host.runtime().occupiedLimit();
            var cache = new LkjCurveCalculators.Cache();
            var input = rig.host.curveInput();
            var first = cache.view(input);
            assertEquals(2000, first.points().getLast().distanceAheadMeters());
            values.set("previewDistanceMeters", 4000D);
            values.set("automaticCorrectionWindowMeters", 20D);
            LkjConfig.SPEC.afterReload();
            rig.cycle(0);
            var expanded = cache.view(input);
            assertEquals(4000, expanded.points().getLast().distanceAheadMeters());
            assertEquals(first.points().getFirst().allowedSpeedKph(), expanded.points().getFirst().allowedSpeedKph());
            assertEquals(length, rig.host.runtime().trainLength());
            assertEquals(limit, rig.host.runtime().occupiedLimit());
            assertEquals(20, LkjConfig.automaticWindowMeters());
            assertEquals(300, LkjConfig.manualWindowMeters());
            assertEquals(745, LkjPlotAxis.x(4000));
            assertEquals(4000, rig.host.state().lkjCurve.view(true).points().getLast().distanceAheadMeters());
            values.set("manualCorrectionWindowMeters", 120D);
            LkjConfig.SPEC.afterReload();
            assertEquals(20, LkjConfig.automaticWindowMeters());
            assertEquals(120, LkjConfig.manualWindowMeters());
        } finally { LkjConfig.SPEC.acceptConfig(null); }
    }

    @Test
    void configuredWindowsActuallyGateHostCorrectionAtInclusiveBoundary() throws Exception {
        var values = CommentedConfig.inMemory();
        load(values);
        try {
            var rig = new LkjHostEventTest.Rig();
            rig.host.memory().runtime = LkjRuntimeTest.runtime(480, 500, false);
            rig.request(rig.displayA, LkjHostEvents.Action.START, java.util.List.of(), 0);
            rig.cycle(0);
            values.set("automaticCorrectionWindowMeters", 19D);
            LkjConfig.SPEC.afterReload();
            rig.cycle(0);
            assertFalse(rig.host.runtime().joint(java.util.UUID.randomUUID(), rig.tick, 1).accepted());
            assertEquals(480, rig.host.runtime().position());
            values.set("automaticCorrectionWindowMeters", 20D);
            LkjConfig.SPEC.afterReload();
            rig.cycle(0);
            assertTrue(rig.host.runtime().joint(java.util.UUID.randomUUID(), rig.tick, 1).accepted());
            assertEquals(500, rig.host.runtime().position());
            rig.host.memory().runtime = LkjRuntimeTest.runtime(480, 500, false);
            rig.request(rig.displayA, LkjHostEvents.Action.START, java.util.List.of(), 0);
            rig.cycle(0);
            values.set("manualCorrectionWindowMeters", 19D);
            LkjConfig.SPEC.afterReload();
            rig.cycle(0);
            assertFalse(rig.host.requestCorrection(rig.a, 1).accepted());
            values.set("manualCorrectionWindowMeters", 20D);
            LkjConfig.SPEC.afterReload();
            rig.cycle(0);
            assertTrue(rig.host.requestCorrection(rig.a, 1).accepted());
            assertEquals(500, rig.host.runtime().position());
        } finally { LkjConfig.SPEC.acceptConfig(null); }
    }

    @Test
    void createFamilyUsesExecutedPhysicsWhileExternalCollectorsKeepTheirOwnModel() {
        for (var kind : java.util.List.of(MonitorEquipmentBlock.Kind.CREATE, MonitorEquipmentBlock.Kind.LATTICE)) {
            var collector = new SignalCollector(java.util.UUID.randomUUID(), kind);
            assertEquals(cn.kycraft.lattice.create.content.train.drive.TrainGradeModel.create(), collector.gradeModel(false));
            assertEquals(cn.kycraft.lattice.create.content.train.drive.TrainGradeModel.lattice(), collector.gradeModel(true));
        }
        for (var kind : java.util.List.of(MonitorEquipmentBlock.Kind.SIMURAIL, MonitorEquipmentBlock.Kind.LOCONAUTICS)) {
            var collector = new SignalCollector(java.util.UUID.randomUUID(), kind);
            assertEquals(collector.gradeModel(false), collector.gradeModel(true));
            assertEquals(kind.name(), collector.gradeModel(true).backend().name());
        }
    }

    @Test
    void collectorKindChoosesModelAndExternalGravityConfigIsExplicit() {
        var values = CommentedConfig.inMemory();
        load(values);
        try {
            assertEquals(0, LkjConfig.gradeModel(MonitorEquipmentBlock.Kind.CREATE).contribution(20));
            assertEquals(cn.kycraft.lattice.create.content.train.drive.TrainGradeModel.lattice(),
                    LkjConfig.gradeModel(MonitorEquipmentBlock.Kind.LATTICE));
            assertEquals(11, LkjConfig.gradeModel(MonitorEquipmentBlock.Kind.SIMURAIL).downwardGravityMps2());
            values.set("simurailDownwardGravityMps2", 7D);
            values.set("loconauticsDownwardGravityMps2", 5D);
            LkjConfig.SPEC.afterReload();
            var sim = LkjConfig.gradeModel(MonitorEquipmentBlock.Kind.SIMURAIL);
            var loco = LkjConfig.gradeModel(MonitorEquipmentBlock.Kind.LOCONAUTICS);
            assertEquals(7, sim.downwardGravityMps2());
            assertEquals(5, loco.downwardGravityMps2());
            assertTrue(sim.contribution(20) > 0);
            assertEquals(0, loco.contribution(20));
            assertTrue(loco.contribution(-20) < 0);
            assertThrows(IllegalArgumentException.class, () -> LkjConfig.gradeModel(MonitorEquipmentBlock.Kind.HOST));
        } finally { LkjConfig.SPEC.acceptConfig(null); }
    }
}
