package cn.kycraft.kuayue.interlocking.signal;

import cn.kycraft.kuayue.GameTestPlayers;
import cn.kycraft.kuayue.parts.core.panel.TrainPanelBlock;
import cn.kycraft.kuayue.parts.core.panel.proxy.TrainPanelProxyBlockEntity;
import cn.kycraft.kuayue.parts.core.panel.signage.PanelSignage;
import cn.kycraft.kuayue.parts.core.panel.signage.TrainPanelSignageBlockEntity;
import cn.kycraft.kuayue.spi.signage.CommitResult;
import cn.kycraft.kuayue.spi.signage.HostSnapshot;
import cn.kycraft.kuayue.spi.signage.SignageDocument;
import cn.kycraft.kuayue.spi.signage.SignageHost;
import cn.kycraft.kuayue.spi.signage.SignageSpi;
import cn.kycraft.kuayue.spi.signage.SignageTypes;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Exercises the station, carriage palette, client update tags and actual disassembly path. */
public final class PanelSignageGameTest {
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 400)
    public static void panelsRetainTheirSignsOnATrain(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos start = RailTestTrack.fixtureOrigin(helper).offset(120, 24, 120);
        Set<ChunkPos> tickets = new HashSet<>();
        for (int x = -18; x <= 18; x++) {
            BlockPos rail = start.east(x).below();
            ChunkPos chunk = new ChunkPos(rail);
            if (level.setChunkForced(chunk.x, chunk.z, true)) tickets.add(chunk);
            level.setBlockAndUpdate(rail.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(rail, AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE, TrackShape.XO));
        }

        BlockPos stationPos = start.south(2);
        helper.startSequence().thenIdle(40).thenExecute(() -> {
            level.setBlockAndUpdate(stationPos, AllBlocks.TRACK_STATION.getDefaultState());
            StationBlockEntity station = (StationBlockEntity) level.getBlockEntity(stationPos);
            RailTestTrack.bind(level, stationPos, start.below(), station.edgePoint, true);
        }).thenIdle(65).thenExecute(() -> {
            StationBlockEntity station = (StationBlockEntity) level.getBlockEntity(stationPos);
            helper.assertTrue(station.enterAssemblyMode(null), "Could not enter assembly mode");
            Direction direction = station.getAssemblyDirection();
            BlockPos bogey = start.relative(direction);
            level.setBlockAndUpdate(bogey, AllBlocks.SMALL_BOGEY.getDefaultState()
                    .setValue(BlockStateProperties.HORIZONTAL_AXIS, Direction.Axis.X));
            level.setBlockAndUpdate(bogey.above(), AllBlocks.TRAIN_CONTROLS.getDefaultState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, direction));
            BlockPos plain = bogey.above().relative(direction);
            BlockPos proxy = plain.relative(direction);
            edit(helper, plain, false);
            edit(helper, proxy, true);
            level.addFreshEntity(new SuperGlueEntity(level, new AABB(bogey).minmax(new AABB(proxy))));
            station.assemble(UUID.randomUUID());
            station.exitAssemblyMode();
        }).thenIdle(45).thenExecute(() -> {
            StationBlockEntity station = (StationBlockEntity) level.getBlockEntity(stationPos);
            Train train = station.getStation().getPresentTrain();
            helper.assertTrue(train != null && train.carriages.size() == 1, "Train did not assemble");
            Contraption carriage = train.carriages.getFirst().anyAvailableEntity().getContraption();
            checkCarriage(helper, carriage);
            Contraption restored = Contraption.fromNBT(level, carriage.writeNBT(level.registryAccess(), false), false);
            checkCarriage(helper, restored);
            checkCarriage(helper, Contraption.fromNBT(level, restored.writeNBT(level.registryAccess(), true), true));
            Direction direction = station.getAssemblyDirection();
            BlockPos plain = start.above().relative(direction, 2);
            BlockPos proxy = plain.relative(direction);
            helper.assertTrue(level.isEmptyBlock(plain) && level.isEmptyBlock(proxy), "Panels never left the world");
            helper.assertTrue(station.tryDisassembleTrain(null), "Station could not disassemble the train");
            checkPanel(helper, plain, false);
            checkPanel(helper, proxy, true);
            for (ChunkPos chunk : tickets) level.setChunkForced(chunk.x, chunk.z, false);
        }).thenSucceed();
    }

    private static BlockState state(boolean proxy) {
        String name = proxy ? "kuayue:new_panel_top_25k" : "kuayue:panel_top_25k";
        return BuiltInRegistries.BLOCK.get(ResourceLocation.parse(name)).defaultBlockState()
                .setValue(TrainPanelBlock.FACING, Direction.SOUTH);
    }

    private static SignageDocument number(String text) {
        CompoundTag tag = new CompoundTag();
        tag.putString("content", text);
        return new SignageDocument(SignageTypes.CARRIAGE_NUMBER, tag);
    }

    private static void edit(GameTestHelper helper, BlockPos pos, boolean proxy) {
        ServerLevel level = helper.getLevel();
        BlockState state = state(proxy);
        level.setBlockAndUpdate(pos, state);
        CompoundTag legacy = new CompoundTag();
        legacy.putString("id", proxy ? "kuayue:editable_panel" : "kuayue:editable_panel_entity");
        legacy.putString("edit_type", "num");
        legacy.put("data", number("03").data());
        BlockEntity host = BlockEntity.loadStatic(pos, state, legacy, level.registryAccess());
        helper.assertTrue(host instanceof PanelSignage.Holder, "Legacy host not restored for " + state);
        level.setBlockEntity(host);
        ServerPlayer player = GameTestPlayers.player(helper, "SignEditor", pos);
        SignageHost editor = SignageSpi.resolveHost(level, pos, state).orElseThrow();
        HostSnapshot before = editor.read();
        helper.assertTrue("03".equals(before.document().data().getString("content")), "Lost legacy sign");
        SignageDocument document = number(proxy ? "05" : "04");
        helper.assertTrue(editor.commit(player, before, document) == CommitResult.ACCEPTED, "Edit failed");
        helper.assertTrue(editor.commit(player, before, number("06")) == CommitResult.STALE_SNAPSHOT,
                "Stale edit accepted");
        helper.assertTrue(host == level.getBlockEntity(pos) && host.getUpdatePacket() != null, "Replaced or unsynced host");
        checkPanel(helper, pos, proxy);
    }

    private static void checkCarriage(GameTestHelper helper, Contraption carriage) {
        int count = 0;
        for (StructureBlockInfo info : carriage.getBlocks().values()) {
            boolean proxy = info.state() == state(true);
            if (!proxy && info.state() != state(false)) continue;
            CompoundTag tag = info.nbt();
            helper.assertTrue(tag != null && !tag.contains("edit_type"), "Missing or legacy panel tag");
            BlockEntity entity = ((TrainPanelBlock) info.state().getBlock()).newBlockEntity(info.pos(), info.state());
            entity.handleUpdateTag(tag, helper.getLevel().registryAccess());
            checkHost(helper, entity, proxy);
            count++;
        }
        helper.assertTrue(count == 2, "Missing panels in the carriage");
    }

    private static void checkPanel(GameTestHelper helper, BlockPos pos, boolean proxy) {
        helper.assertTrue(helper.getLevel().getBlockState(pos) == state(proxy), "Changed state at " + pos);
        checkHost(helper, helper.getLevel().getBlockEntity(pos), proxy);
    }

    private static void checkHost(GameTestHelper helper, BlockEntity entity, boolean proxy) {
        helper.assertTrue(proxy ? entity instanceof TrainPanelProxyBlockEntity : entity instanceof TrainPanelSignageBlockEntity,
                "Wrong host at " + entity);
        HostSnapshot expected = new HostSnapshot(number(proxy ? "05" : "04"), 1);
        helper.assertTrue(expected.equals(((PanelSignage.Holder) entity).signage().snapshot()), "Changed document or revision");
    }
}
