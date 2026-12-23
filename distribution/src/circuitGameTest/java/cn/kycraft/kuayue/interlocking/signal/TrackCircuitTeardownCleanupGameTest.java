package cn.kycraft.kuayue.interlocking.signal;

import cn.kycraft.kuayue.interlocking.signal.circuit.TrackInsulator;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.create.content.train.graph.RailwayManager;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Verifies that breaking rails and insulators in a live Create graph does not accumulate orphaned
 * {@code TrackCircuitSegment} entries in {@code RailwayData}.
 */
public final class TrackCircuitTeardownCleanupGameTest {
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 400)
    public static void repeatedRailAndInsulatorTeardownDoesNotAccumulateTrackCircuitSegments(
            GameTestHelper helper) {
        var site =
                new StationSurveyGameTest.Site(helper, 48000) {
                    @Override
                    BlockPos rail(int x, int lane) {
                        // Isolated Z lane (+640 blocks south of the shared z=320 test sites).
                        return base.offset(x, 0, lane + 640);
                    }
                };

        AtomicInteger cycleCount = new AtomicInteger();
        int[] builtSizes = new int[3];
        Set<UUID> allCreatedSegments = new LinkedHashSet<>();

        for (int c = 0; c < 3; c++) {
            final int cycle = c;
            int tBuild = 5 + cycle * 110;
            int tIns = tBuild + 30;
            int tCheckBuild = tBuild + 60;
            int tTeardown = tBuild + 70;
            int tCheckTeardown = tBuild + 100;
            Set<UUID> cycleSegments = new LinkedHashSet<>();

            helper.runAtTickTime(
                    tBuild,
                    () -> {
                        for (int x = 0; x <= 40; x++) site.layStraight(x, 0);
                    });
            helper.runAtTickTime(
                    tIns,
                    () -> {
                        for (int i = 0; i < 4; i++) {
                            site.device(
                                    "j_" + cycle + "_" + i,
                                    SignalModule.INSULATOR,
                                    8 + i * 8,
                                    0,
                                    true,
                                    -2);
                        }
                    });
            helper.runAtTickTime(
                    tCheckBuild,
                    () -> {
                        var currentData = Lattice.getBean(RailwayManager.class).getData();
                        site.require(currentData != null, "RailwayData must exist");
                        StringBuilder diag = new StringBuilder();
                        for (int i = 0; i < 4; i++) {
                            var pt = site.point("j_" + cycle + "_" + i);
                            site.require(
                                    pt instanceof TrackInsulator,
                                    "cycle " + cycle + " insulator " + i + " installed");
                            var joint = (TrackInsulator) pt;
                            UUID front = joint.getGroupId(true);
                            UUID back = joint.getGroupId(false);
                            diag.append("j").append(i)
                                    .append("[f=").append(front)
                                    .append("(").append(currentData.hasSegment(SignalModule.INSULATOR_SEGMENT_ID, front)).append(")")
                                    .append(",b=").append(back)
                                    .append("(").append(currentData.hasSegment(SignalModule.INSULATOR_SEGMENT_ID, back)).append(")")
                                    .append("] ");
                            site.require(
                                    front != null && back != null,
                                    "cycle " + cycle + " insulator " + i + " propagated both sides");
                            cycleSegments.add(front);
                            cycleSegments.add(back);
                        }
                        site.require(
                                cycleSegments.size() == 5,
                                "cycle "
                                        + cycle
                                        + " expected 5 segments from 4 insulators, got "
                                        + cycleSegments.size()
                                        + " "
                                        + diag);
                        for (UUID id : cycleSegments) {
                            site.require(
                                    currentData.hasSegment(SignalModule.INSULATOR_SEGMENT_ID, id),
                                    "cycle " + cycle + " segment " + id + " registered: " + diag);
                        }
                        builtSizes[cycle] = cycleSegments.size();
                        allCreatedSegments.addAll(cycleSegments);
                    });
            helper.runAtTickTime(
                    tTeardown,
                    () -> {
                        if (cycle == 0) {
                            // Break insulators first, then rails.
                            for (int i = 0; i < 4; i++) {
                                BlockPos p = site.sites.remove("j_" + cycle + "_" + i);
                                if (p != null) {
                                    site.level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
                                }
                            }
                            for (int x = 0; x <= 40; x++) {
                                site.level.setBlock(
                                        site.rail(x, 0), Blocks.AIR.defaultBlockState(), 3);
                            }
                        } else if (cycle == 1) {
                            // Break rails FIRST (normal gameplay TrackGraph.removeNode path).
                            for (int x = 0; x <= 40; x++) {
                                site.level.setBlock(
                                        site.rail(x, 0), Blocks.AIR.defaultBlockState(), 3);
                            }
                            for (int i = 0; i < 4; i++) {
                                BlockPos p = site.sites.remove("j_" + cycle + "_" + i);
                                if (p != null) {
                                    site.level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
                                }
                            }
                        } else {
                            // Split graph in the middle first, then tear down remaining rails.
                            site.level.setBlock(
                                    site.rail(20, 0), Blocks.AIR.defaultBlockState(), 3);
                            for (int x = 0; x <= 40; x++) {
                                if (x == 20) continue;
                                site.level.setBlock(
                                        site.rail(x, 0), Blocks.AIR.defaultBlockState(), 3);
                            }
                            for (int i = 0; i < 4; i++) {
                                BlockPos p = site.sites.remove("j_" + cycle + "_" + i);
                                if (p != null) {
                                    site.level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
                                }
                            }
                        }
                    });
            helper.runAtTickTime(
                    tCheckTeardown,
                    () -> {
                        var currentData = Lattice.getBean(RailwayManager.class).getData();
                        site.require(currentData != null, "RailwayData must exist after teardown");
                        long leaked =
                                allCreatedSegments.stream()
                                        .filter(
                                                id ->
                                                        currentData.hasSegment(
                                                                SignalModule.INSULATOR_SEGMENT_ID,
                                                                id))
                                        .count();
                        site.require(
                                leaked == 0,
                                "cycle "
                                        + cycle
                                        + " leaked "
                                        + leaked
                                        + " of "
                                        + allCreatedSegments.size()
                                        + " torn-down segments");
                        if (cycleCount.incrementAndGet() == 3) {
                            site.require(
                                    builtSizes[0] == 5 && builtSizes[1] == 5 && builtSizes[2] == 5,
                                    "built segment counts must stay 5/5/5 across cycles");
                            for (var chunk : site.forced)
                                site.level.setChunkForced(chunk.x, chunk.z, false);
                            helper.succeed();
                        }
                    });
        }
    }
}
