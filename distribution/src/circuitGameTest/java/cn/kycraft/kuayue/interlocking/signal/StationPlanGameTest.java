package cn.kycraft.kuayue.interlocking.signal;

import cn.kycraft.kuayue.interlocking.survey.ExtremePaperAcceptance;
import cn.kycraft.kuayue.interlocking.survey.IntervalPaperAcceptance;
import cn.kycraft.kuayue.interlocking.survey.JunctionPaperAcceptance;
import cn.kycraft.kuayue.interlocking.survey.PaperAcceptance;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.trains.track.*;

import net.createmod.catnip.data.Couple;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

public class StationPlanGameTest {
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 600)
    public static void stableRailAddresses(GameTestHelper helper) {
        var site =
                new StationSurveyGameTest.Site(helper, 24000) {
                    @Override
                    BlockPos rail(int x, int lane) {
                        return base.offset(x, 0, lane);
                    }
                };
        for (int x = 0; x <= 85; x++) site.layStraight(x, 0);
        for (int x = 40; x <= 50; x++) site.layStraight(x, -8);
        for (int x = 75; x <= 82; x++) site.layStraight(x, 10);
        site.curve(site.rail(20, 0), site.rail(40, -8));
        var checks =
                new cn.kycraft.kuayue.interlocking.survey.RailAddressAcceptance(
                        helper, site::rail, site.sites::get, site::target);
        helper.runAtTickTime(
                60,
                () -> {
                    site.device("west", SignalModule.STATION_ENTRY, 5, 0, true);
                    site.device("east", SignalModule.STATION_ENTRY, 50, 0, false);
                    site.device("exit", SignalModule.STATION_EXIT, 10, 0, false);
                    site.device("next", SignalModule.STATION_ENTRY, 80, 0, false);
                    site.device("last", SignalModule.STATION_ENTRY, 84, 0, false);
                });
        helper.runAtTickTime(120, checks::beforeSubdivision);
        helper.runAtTickTime(150, () -> site.curve(site.rail(55, 0), site.rail(75, 10)));
        helper.runAtTickTime(240, checks::afterSubdivision);
        helper.runAtTickTime(270, () -> site.level.destroyBlock(site.sites.get("east"), false));
        helper.runAtTickTime(
                300, () -> site.device("east", SignalModule.STATION_ENTRY, 50, 0, false));
        helper.runAtTickTime(
                370,
                () -> {
                    checks.afterReplacement();
                    for (var cp : site.forced) site.level.setChunkForced(cp.x, cp.z, false);
                    helper.succeed();
                });
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 1000)
    public static void surveyPapers(GameTestHelper helper) {
        var site =
                new StationSurveyGameTest.Site(helper, 1600) {
                    @Override
                    BlockPos rail(int x, int lane) {
                        return lane == 10 ? base.offset(x, 0, 10) : super.rail(x, lane);
                    }

                    @Override
                    void curve(BlockPos a, BlockPos b) {
                        if (a.equals(rail(52, 10)) && b.equals(rail(66, 10))) {
                            for (int x = 53; x < 66; x++) layStraight(x, 10);
                        } else super.curve(a, b);
                    }
                };
        site.lay();
        helper.runAtTickTime(
                60,
                () -> {
                    site.device("interval-exit", SignalModule.STATION_EXIT, 46, 0, true);
                    for (int i = 0; i < 3; i++)
                        for (int lane : new int[] {0, 10}) {
                            site.device(
                                    "W" + i + "-" + lane,
                                    SignalModule.STATION_ENTRY,
                                    site.centres[i] - 15,
                                    lane,
                                    true);
                            site.device(
                                    "E" + i + "-" + lane,
                                    SignalModule.STATION_ENTRY,
                                    site.centres[i] + 16,
                                    lane,
                                    false);
                            site.device(
                                    "dw" + i + "-" + lane,
                                    SignalModule.STATION_EXIT,
                                    site.centres[i] - 6,
                                    lane,
                                    false);
                            site.device(
                                    "de" + i + "-" + lane,
                                    SignalModule.STATION_EXIT,
                                    site.centres[i] + 9,
                                    lane,
                                    true);
                        }
                });
        helper.runAtTickTime(
                145,
                () -> {
                    PaperAcceptance.run(helper, site::rail, site.sites::get);
                    for (var cp : site.forced) site.level.setChunkForced(cp.x, cp.z, false);
                    helper.succeed();
                });
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 1400)
    public static void extremePaperSurvey(GameTestHelper helper) {
        var site = new ExtremeSite(helper);
        site.build();
        helper.runAtTickTime(
                70,
                () -> {
                    site.device("west", SignalModule.STATION_ENTRY, -3, 0, true);
                    site.device("east", SignalModule.STATION_ENTRY, 377, 0, false);
                    site.device("upperWest", SignalModule.STATION_ENTRY, 10, 80, true);
                    site.device("upperEast", SignalModule.STATION_ENTRY, 108, 80, false);
                    site.device("ringGate", SignalModule.STATION_ENTRY, 20, 96, true);
                    for (int i = 0; i < 8; i++) {
                        int lane = i % 2 == 0 ? 8 : -8;
                        site.device(
                                "sideW" + i, SignalModule.STATION_EXIT, 33 + 44 * i, lane, false);
                        site.device(
                                "sideE" + i, SignalModule.STATION_EXIT, 39 + 44 * i, lane, true);
                    }
                });
        var work = new ExtremePaperAcceptance(helper, site::rail, site.sites::get);
        helper.runAtTickTime(160, work::surveyYard);
        helper.runAtTickTime(
                200,
                () -> {
                    for (var entry : site.sites.entrySet())
                        if (entry.getKey().startsWith("side")
                                || java.util.Set.of("west", "east").contains(entry.getKey()))
                            site.level.removeBlock(entry.getValue(), false);
                    for (int x = -12; x <= 385; x++)
                        for (int z : new int[] {-8, 0, 8}) {
                            var rail = site.rail(x, z);
                            if (site.level.getBlockState(rail).getBlock() instanceof TrackBlock)
                                site.level.removeBlock(rail, false);
                        }
                    site.device("new-limit", SignalModule.STATION_ENTRY, 65, 80, true);
                });
        helper.runAtTickTime(280, work::afterDemolition);
        helper.runAtTickTime(
                305,
                () -> {
                    for (var cp : site.forced) site.level.setChunkForced(cp.x, cp.z, false);
                });
        helper.onEachTick(
                () -> {
                    if (helper.getTick() > 305 && !site.level.hasChunkAt(site.rail(37, 8))) {
                        work.afterUnload();
                        helper.succeed();
                    }
                });
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 1200)
    public static void twoDoubleTrackLines(GameTestHelper helper) {
        var site = new JunctionSite(helper);
        site.build();
        var work = new JunctionPaperAcceptance(helper, site::rail, site.sites::get);
        helper.startSequence()
                .thenIdle(75)
                .thenExecute(site::signals)
                .thenWaitUntil(site::orientTargets)
                .thenWaitUntil(site::requireEdgePoints)
                .thenExecute(work::verify)
                .thenIdle(25)
                .thenExecute(
                        () -> {
                            site.device("inserted", SignalModule.STATION_EXIT, 235, -8, true);
                            site.level.removeBlock(site.sites.get("e224/46"), false);
                            site.targets.remove("e224/46");
                        })
                .thenWaitUntil(site::orientTargets)
                .thenWaitUntil(site::requireEdgePoints)
                .thenExecute(
                        () -> {
                            work.resurvey();
                            for (var cp : site.forced) site.level.setChunkForced(cp.x, cp.z, false);
                        })
                .thenSucceed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 600)
    public static void inferredInterval(GameTestHelper helper) {
        var site =
                new StationSurveyGameTest.Site(helper, 4150) {
                    @Override
                    BlockPos rail(int x, int z) {
                        return base.offset(x, 0, z + 400);
                    }
                };
        for (int x = -4; x <= 26; x++) site.layStraight(x, 80);
        for (int x = -4; x <= 205; x++) {
            site.layStraight(x, 0);
            if (x <= 35 || x >= 75) site.layStraight(x, 40);
        }
        // Keep the first interval unique. Both branches in the second are physically viable.
        for (int z : List.of(8, 32, 48)) {
            int main = z == 8 ? 0 : 40;
            for (int x = 49; x <= 61; x++) site.layStraight(x, z);
            site.curve(site.rail(35, main), site.rail(49, z));
            if (z != 8) site.curve(site.rail(61, z), site.rail(75, main));
        }
        helper.runAtTickTime(
                65,
                () -> {
                    for (int z : List.of(0, 40))
                        for (int x : List.of(0, 20, 100, 120, 180, 200))
                            site.device(
                                    x + "/" + z,
                                    SignalModule.STATION_ENTRY,
                                    x,
                                    z,
                                    x == 0 || x == 100 || x == 180);
                    site.device("middle", SignalModule.STATION_ENTRY, 150, 0, true);
                    site.device("offsetWest", SignalModule.STATION_ENTRY, 0, 80, true, 12);
                    site.device("offsetEast", SignalModule.STATION_ENTRY, 20, 80, true, 2);
                });
        var work = new IntervalPaperAcceptance(helper, site::rail, site.sites::get);
        helper.runAtTickTime(
                150,
                () -> {
                    work.verify();
                    work.beforeReplacement();
                });
        helper.runAtTickTime(
                155,
                () -> {
                    site.level.removeBlock(site.sites.get("100/0"), false);
                    site.level.removeBlock(site.sites.get("offsetWest"), false);
                });
        helper.runAtTickTime(
                185,
                () -> {
                    site.device("100/0", SignalModule.STATION_ENTRY, 100, 0, true);
                    site.device("offsetWest", SignalModule.STATION_ENTRY, 0, 80, true, 12);
                    var mast = site.sites.get("offsetWest");
                    RailTestTrack.bind(
                            site.level, mast, site.rail(1, 80), site.target("offsetWest"), true);
                });
        helper.runAtTickTime(
                240,
                () -> {
                    work.afterReplacement();
                    for (var chunk : site.forced)
                        site.level.setChunkForced(chunk.x, chunk.z, false);
                    helper.succeed();
                });
    }

    static final class JunctionSite extends StationSurveyGameTest.Site {
        static final int[] CENTRES = {64, 224, 384};
        final java.util.Map<String, Target> targets = new java.util.LinkedHashMap<>();
        final java.util.Set<String> pendingOrientation = new java.util.LinkedHashSet<>();

        record Target(BlockPos rail, boolean east) {}

        // A large fixture can still be rebuilding its graph when its scheduled placement
        // tick arrives. Bind the actual track now; wait for its graph before choosing direction.
        @Override
        void device(
                String label,
                SignalDeviceRegistry<?, ?, ?> type,
                int x,
                int lane,
                boolean east,
                int offset) {
            var rail = rail(x, lane);
            var pos = rail.offset(0, 1, offset);
            sites.put(label, pos);
            level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(pos, type.getBlock().getEntry().defaultBlockState());
            RailTestTrack.bind(level, pos, rail, target(label), true);
            targets.put(label, new Target(rail, east));
            pendingOrientation.add(label);
        }

        void orientTargets() {
            // Do not partly flip directions before a retry: determineGraphLocation uses
            // the direction currently stored in the behaviour.
            for (var label : pendingOrientation)
                require(
                        target(label).determineGraphLocation() != null,
                        "Waiting for real track graph target " + label);
            for (var label : pendingOrientation) {
                var target = targets.get(label);
                var behaviour = target(label);
                var location = behaviour.determineGraphLocation();
                boolean positiveEast =
                        location.edge.getSecond().getX() > location.edge.getFirst().getX();
                if (target.east() != positiveEast)
                    RailTestTrack.bind(level, sites.get(label), target.rail(), behaviour, false);
            }
            pendingOrientation.clear();
        }

        void requireEdgePoints() {
            for (var label : targets.keySet())
                require(point(label) != null, "Waiting for real signal track edge point " + label);
        }

        JunctionSite(GameTestHelper helper) {
            super(helper, 3400);
        }

        @Override
        BlockPos rail(int x, int z) {
            return base.offset(x, 0, z);
        }

        void build() {
            for (int z : new int[] {0, 30, 72, 102})
                for (int x = -5; x <= 452; x++) layStraight(x, z);
            for (int c : CENTRES) {
                for (int z : new int[] {-16, -8, 38, 46}) {
                    int main = z < 0 ? 0 : 30;
                    int turnout = Math.abs(z - main) == 16 ? 49 : 38;
                    for (int x = c - 24; x <= c + 24; x++) layStraight(x, z);
                    curve(rail(c - turnout, main), rail(c - 24, z));
                    curve(rail(c + 24, z), rail(c + turnout, main));
                }
                curve(rail(c - 14, 0), rail(c + 17, 30));
                for (int z : new int[] {-12, -4, 34, 42}) platform(c, z);
                if (c == 224) continue;
                curve(rail(c - 54, 30), rail(c + 31, 72));
                if (c == 64) curve(rail(c - 47, 30), rail(c - 18, 72));
                curve(rail(c - 13, 72), rail(c + 18, 102));
                platform(c, 76);
                platform(c, 98);
            }
        }

        void platform(int c, int z) {
            for (int x = c - 16; x <= c + 16; x++)
                for (int dz = -1; dz <= 1; dz++)
                    level.setBlockAndUpdate(
                            rail(x, z + dz), Blocks.SMOOTH_STONE_SLAB.defaultBlockState());
        }

        void signals() {
            for (int c : CENTRES) {
                for (int z : c == 224 ? new int[] {0, 30} : new int[] {0, 30, 72, 102}) {
                    device("W" + c + "/" + z, SignalModule.STATION_ENTRY, c - 60, z, true);
                    device("E" + c + "/" + z, SignalModule.STATION_ENTRY, c + 60, z, false);
                }
                for (int z :
                        c == 224
                                ? new int[] {0, 30, -8, -16, 38, 46}
                                : new int[] {0, 30, -8, -16, 38, 46, 72, 102}) {
                    device("w" + c + "/" + z, SignalModule.STATION_EXIT, c - 20, z, false);
                    device("e" + c + "/" + z, SignalModule.STATION_EXIT, c + 20, z, true);
                }
            }
        }
    }

    static final class ExtremeSite extends StationSurveyGameTest.Site {
        ExtremeSite(GameTestHelper helper) {
            super(helper, 2450);
        }

        @Override
        BlockPos rail(int x, int z) {
            return z == 80 ? base.offset(x, 8, 0) : base.offset(x, 0, z);
        }

        void build() {
            for (int x = -12; x <= 385; x++) layStraight(x, 0);
            for (int j = 0; j < 8; j++) {
                int b = 18 + 44 * j;
                for (int s : new int[] {-1, 1}) {
                    for (int x = b + 14; x <= b + 24; x++) layStraight(x, 8 * s);
                    curve(rail(b + (s > 0 ? 1 : 0), 0), rail(b + 14, 8 * s));
                    curve(rail(b + 24, 8 * s), rail(b + 39 + (s > 0 ? 1 : 0), 0));
                }
            }
            for (int x = 0; x <= 110; x++) layStraight(x, 80);
            for (int x = 0; x <= 60; x++) {
                layStraight(x, 96);
                layStraight(x, 126);
            }
            for (int z = 108; z <= 114; z++) {
                straight(72, z, TrackShape.ZO);
                straight(-12, z, TrackShape.ZO);
            }
            quarter(60, 96, 72, 108, 1, 0, 0, 1);
            quarter(72, 114, 60, 126, 0, 1, -1, 0);
            quarter(0, 126, -12, 114, -1, 0, 0, -1);
            quarter(-12, 108, 0, 96, 0, -1, 1, 0);
        }

        void straight(int x, int z, TrackShape shape) {
            var pos = rail(x, z);
            var chunk = new ChunkPos(pos);
            if (level.setChunkForced(chunk.x, chunk.z, true)) forced.add(chunk);
            level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(
                    pos, AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE, shape));
        }

        void quarter(int x1, int z1, int x2, int z2, int dx1, int dz1, int dx2, int dz2) {
            var a = rail(x1, z1);
            var b = rail(x2, z2);
            var v = new Vec3(dx1, 0, dz1);
            var w = new Vec3(dx2, 0, dz2);
            var curve =
                    new BezierConnection(
                            Couple.create(a, b),
                            Couple.create(
                                    Vec3.atBottomCenterOf(a).add(v.scale(.5)),
                                    Vec3.atBottomCenterOf(b).subtract(w.scale(.5))),
                            Couple.create(v, w.scale(-1)),
                            Couple.create(new Vec3(0, 1, 0), new Vec3(0, 1, 0)),
                            true,
                            false,
                            TrackMaterial.ANDESITE);
            for (var pos : List.of(a, b))
                level.setBlockAndUpdate(
                        pos, level.getBlockState(pos).setValue(TrackBlock.HAS_BE, true));
            ((TrackBlockEntity) level.getBlockEntity(a)).addConnection(curve);
            ((TrackBlockEntity) level.getBlockEntity(b)).addConnection(curve.secondary());
        }
    }
}
