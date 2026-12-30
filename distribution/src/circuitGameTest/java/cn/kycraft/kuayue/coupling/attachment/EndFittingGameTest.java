package cn.kycraft.kuayue.coupling.attachment;

import static cn.kycraft.kuayue.GameTestPlayers.player;

import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

public final class EndFittingGameTest {
    private static void click(ServerPlayer player, BlockPos pos, boolean right, boolean high, boolean shift) {
        player.setShiftKeyDown(shift);
        var hit = new BlockHitResult(pos.getCenter().add(right ? .3 : -.3, high ? .06 : -.3, 0),
                Direction.SOUTH, pos, false);
        player.gameMode.useItemOn(player, player.level(), player.getMainHandItem(),
                InteractionHand.MAIN_HAND, hit);
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void ordinaryUseNeverUnplugsEitherHalf(GameTestHelper h) {
        verifyFittings(h, GameType.SURVIVAL);
        verifyFittings(h, GameType.CREATIVE);
        h.succeed();
    }

    private static void verifyFittings(GameTestHelper h, GameType mode) {
        var pos = h.absolutePos(new BlockPos(3, 4, 3));
        var level = h.getLevel();
        var player = player(h, "HoseTest", pos);
        player.setGameMode(mode);
        int cost = mode == GameType.CREATIVE ? 0 : 1;
        player.setItemInHand(InteractionHand.OFF_HAND, Items.STICK.getDefaultInstance());
        for (var line : new TrainLine[] {TrainLine.BRAKE, TrainLine.CONTROL}) {
            var block = EndFittingBlock.of(line);
            level.setBlockAndUpdate(pos.east(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(pos.west(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(pos, block.defaultBlockState().setValue(EndFittingBlock.FACING, Direction.EAST));
            var be = (FittingEntity) level.getBlockEntity(pos);
            var a = new EndPort(line);
            var b = new EndPort(line);
            be.install(Direction.EAST, a, false);
            be.install(Direction.WEST, b, false);
            try {
                click(player, pos, false, true, false);
                if (line.valve()) {
                    h.assertTrue(!a.open() && b.open(), "Unconnected cock did not close independently");
                } else {
                    h.assertTrue(a.exposed() && !b.exposed(), "Opening one cover affected both halves");
                    player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(EndFittings.CABLE.get(), 2));
                }
                click(player, pos, false, !line.valve(), false);
                click(player, pos, true, !line.valve(), false);
                h.assertTrue(a.coupled(b), "Two right clicks did not join " + line.id());
                if (line.electrical())
                    h.assertTrue(player.getMainHandItem().getCount() == 2 - cost, "Cable cost in " + mode);
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                click(player, pos, false, true, false);
                h.assertTrue(a.coupled(b) && a.open(), "Right click removed the connection");
                click(player, pos, true, true, true);
                h.assertTrue(a.mate() == null && b.mate() == null, "Sneak use did not detach");
                if (line.electrical())
                    h.assertTrue(player.getInventory().countItem(EndFittings.CABLE.get()) == cost, "Cable refund in " + mode);
                else {
                    h.assertTrue(a.open() && b.open(), "Removal changed the cock");
                    // A socket request can arrive just before the updated player pose.
                    click(player, pos, false, false, false);
                    click(player, pos, true, false, false);
                    var target = SocketHit.fixed(level, pos, Direction.EAST);
                    player.setShiftKeyDown(true);
                    PortInteraction.operate(player, target, false);
                    h.assertTrue(a.coupled(b) && !a.open() && b.open(),
                            "Ordinary use after releasing sneak must not detach the hose");
                    player.setShiftKeyDown(false);
                    PortInteraction.operate(player, target, true);
                    h.assertTrue(a.mate() == null && b.mate() == null && !a.open() && b.open(),
                            "Sneak use detaches even before the pose update, leaving the cocks alone");
                }
            } finally {
                player.setShiftKeyDown(false);
                level.removeBlock(pos, false);
            }
        }
    }
}
