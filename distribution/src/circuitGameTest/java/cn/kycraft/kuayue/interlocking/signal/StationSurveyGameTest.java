package cn.kycraft.kuayue.interlocking.signal;

import cn.kycraft.kuayue.interlocking.survey.*;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.trains.graph.*;
import com.simibubi.create.content.trains.signal.TrackEdgePoint;
import com.simibubi.create.content.trains.track.*;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;

import net.createmod.catnip.data.Couple;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public class StationSurveyGameTest {
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 1900)
    public static void verifyReopenedWorld(GameTestHelper helper) {
        var level = helper.getLevel();
        try {
            var atlasPos =
                    BlockPos.of(
                            Long.parseLong(
                                    Files.readString(Path.of("v2-survey", "checkpoint.txt"))
                                            .trim()));
            level.getChunkAt(atlasPos);
            var chest =
                    (net.minecraft.world.level.block.entity.ChestBlockEntity)
                            level.getBlockEntity(atlasPos);
            var key = cn.kycraft.lattice.core.saved.SavedSystem.ITEM_SAVE_ID.getEntry();
            var atlas = chest.getItem(0);
            var documents =
                    cn.kycraft.kuayue.interlocking.survey.PaperArchive.contents(
                                    level, atlas.get(key))
                            .orElseThrow();
            helper.assertTrue(!documents.isEmpty(), "server-only cold import of the saved atlas");
            for (var document : documents) {
                var sheet =
                        cn.kycraft.kuayue.interlocking.survey.PaperArchive.read(
                                        level, document.get(key))
                                .orElseThrow();
                helper.assertTrue(
                        sheet.id() != null && sheet.map() != null, "cold station import by UUID");
                helper.assertTrue(
                        !document.has(net.minecraft.core.component.DataComponents.CUSTOM_DATA),
                        "station item carries no sheet body");
            }
            helper.assertTrue(
                    cn.kycraft.kuayue.interlocking.survey.PaperArchive.read(
                                    level, UUID.randomUUID())
                            .isEmpty(),
                    "missing document lookup keeps the reference unresolved");
            var retained =
                    UUID.fromString(
                            Files.readString(Path.of("v2-survey", "retained-archive.txt")).strip());
            var original =
                    cn.kycraft.kuayue.interlocking.survey.PaperArchive.read(level, retained)
                            .orElseThrow();
            helper.assertTrue(
                    original.map() != null && original.routes().getFirst().mileage().size() == 2,
                    "discarded sheet reference retains both original calibrations");
            System.out.println("RETAINED SURVEY COLD IMPORT " + retained);
            System.out.println(
                    "EXTERNAL SURVEY COLD IMPORT "
                            + documents.size()
                            + " sheets, dedicated server");
            helper.succeed();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static class Site {
        final GameTestHelper test;
        final ServerLevel level;
        final BlockPos base;
        final Set<ChunkPos> forced = new HashSet<>();
        final Map<String, BlockPos> sites = new LinkedHashMap<>();
        final int[] centres = {22, 88, 139};

        Site(GameTestHelper test, int offset) {
            this.test = test;
            level = test.getLevel();
            base = RailTestTrack.fixtureOrigin(test).offset(offset, 12, 320);
        }

        BlockPos rail(int x, int lane) {
            return base.offset(x, 0, lane + (x >= 66 ? 4 : 0));
        }

        void lay() {
            for (int x = -8; x <= 164; x++)
                for (int lane : new int[] {0, 10}) {
                    if (x > 52 && x < 66) continue;
                    var pos = rail(x, lane);
                    var chunk = new ChunkPos(pos);
                    if (level.setChunkForced(chunk.x, chunk.z, true)) forced.add(chunk);
                    level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
                    level.setBlockAndUpdate(
                            pos,
                            AllBlocks.TRACK
                                    .getDefaultState()
                                    .setValue(TrackBlock.SHAPE, TrackShape.XO));
                }
            for (int x = -8; x <= 50; x++) if (x <= 14 || x >= 26) layStraight(x, 34);
            for (int x = 80; x <= 85; x++) {
                var pos = rail(x, -8);
                level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(
                        pos,
                        AllBlocks.TRACK
                                .getDefaultState()
                                .setValue(TrackBlock.SHAPE, TrackShape.XO));
            }
            curve(rail(68, 0), rail(80, -8));
            curve(rail(85, -8), rail(99, 0));
            for (int lane : new int[] {0, 10}) curve(rail(52, lane), rail(66, lane));
            for (int x : centres) curve(rail(x - 10, 0), rail(x + 4, 10));
        }

        void layStraight(int x, int lane) {
            var pos = rail(x, lane);
            var chunk = new ChunkPos(pos);
            if (level.setChunkForced(chunk.x, chunk.z, true)) forced.add(chunk);
            level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(
                    pos,
                    AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE, TrackShape.XO));
        }

        void curve(BlockPos a, BlockPos b) {
            Vec3 axis = new Vec3(1, 0, 0);
            var start = Vec3.atBottomCenterOf(a).add(axis.scale(.5));
            var end = Vec3.atBottomCenterOf(b).subtract(axis.scale(.5));
            var curve =
                    new BezierConnection(
                            Couple.create(a, b),
                            Couple.create(start, end),
                            Couple.create(axis, axis.scale(-1)),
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

        void device(
                String label, SignalDeviceRegistry<?, ?, ?> type, int x, int lane, boolean east) {
            device(label, type, x, lane, east, lane == 0 ? -2 : 2);
        }

        void device(
                String label,
                SignalDeviceRegistry<?, ?, ?> type,
                int x,
                int lane,
                boolean east,
                int offset) {
            var r = rail(x, lane);
            var pos = r.offset(0, 1, offset);
            sites.put(label, pos);
            level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(pos, type.getBlock().getEntry().defaultBlockState());
            var t = target(label);
            RailTestTrack.bind(level, pos, r, t, true);
            var loc = t.determineGraphLocation();
            require(loc != null, "target " + label);
            boolean positiveEast = loc.edge.getSecond().getX() > loc.edge.getFirst().getX();
            if (east != positiveEast) RailTestTrack.bind(level, pos, r, t, false);
        }

        TrackTargetingBehaviour<?> target(String id) {
            return ((SmartBlockEntity) level.getBlockEntity(sites.get(id)))
                    .getBehaviour(TrackTargetingBehaviour.TYPE);
        }

        TrackEdgePoint point(String id) {
            return target(id).getEdgePoint();
        }

        void require(boolean ok, String message) {
            test.assertTrue(ok, message);
        }
    }
}
