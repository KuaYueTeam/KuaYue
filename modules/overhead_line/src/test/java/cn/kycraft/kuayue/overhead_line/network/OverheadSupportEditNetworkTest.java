package cn.kycraft.kuayue.overhead_line.network;

import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportAdjustment;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportAdjustments;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType;
import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.block.support.variants.NormalOverheadSupportBlock;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class OverheadSupportEditNetworkTest {
    @Test
    void openAndApplyCodecsCarryBothHangerAdjustments() {
        var block = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.C.blockId());
        var state = block.defaultBlockState().setValue(NormalOverheadSupportBlock.FACING, Direction.SOUTH);
        var pair = new OverheadSupportAdjustments(
                new OverheadSupportAdjustment(.1f, .2f, .03f, -.04f, .25f, -.1f, .2f, 30f),
                new OverheadSupportAdjustment(-.1f, .15f, .02f, .05f, -.2f, .1f, -.15f, -35f));
        var pos = new BlockPos(11, 64, -7);
        var dimension = Level.OVERWORLD.location();
        var open = new OverheadSupportEditNetwork.Open(pos, dimension, OverheadSupportType.C.blockId(), pair, state,
                7L);
        var apply = new OverheadSupportEditNetwork.Apply(pos, dimension, OverheadSupportType.C.blockId(), pair,
                state, 7L, UUID.fromString("01234567-89ab-cdef-0123-456789abcdef"));
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.NEOFORGE);
        try {
            OverheadSupportEditNetwork.Open.CODEC.encode(buffer, open);
            assertEquals(open, OverheadSupportEditNetwork.Open.CODEC.decode(buffer));
            assertEquals(0, buffer.readableBytes());

            OverheadSupportEditNetwork.Apply.CODEC.encode(buffer, apply);
            assertEquals(apply, OverheadSupportEditNetwork.Apply.CODEC.decode(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    @Test
    void diagonalSupportStateRoundTripsThroughOpenAndApplyCodecsForEveryTypedSupport() {
        for (var type : OverheadSupportType.singleArmTypes()) {
            var block = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(type.blockId());
            var state = block.defaultBlockState()
                    .setValue(NormalOverheadSupportBlock.FACING, Direction.WEST)
                    .setValue(ModelledOverheadSupportBlock.DIAGONAL, true);
            var pair = new OverheadSupportAdjustments(
                    new OverheadSupportAdjustment(.1f, .2f, .03f, -.04f, .25f, -.1f, .2f, 30f),
                    OverheadSupportAdjustment.ZERO);
            var pos = new BlockPos(11, 64, -7);
            var dimension = Level.OVERWORLD.location();
            var open = new OverheadSupportEditNetwork.Open(pos, dimension, type.blockId(), pair, state, 11L);
            var apply = new OverheadSupportEditNetwork.Apply(pos, dimension, type.blockId(), pair,
                    state, 11L, UUID.fromString("01234567-89ab-cdef-0123-456789abcdef"));
            var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.NEOFORGE);
            try {
                OverheadSupportEditNetwork.Open.CODEC.encode(buffer, open);
                var decodedOpen = OverheadSupportEditNetwork.Open.CODEC.decode(buffer);
                assertEquals(open, decodedOpen);
                assertTrue(decodedOpen.state().getValue(ModelledOverheadSupportBlock.DIAGONAL));
                assertEquals(11L, decodedOpen.revision());
                assertEquals(0, buffer.readableBytes());

                OverheadSupportEditNetwork.Apply.CODEC.encode(buffer, apply);
                var decodedApply = OverheadSupportEditNetwork.Apply.CODEC.decode(buffer);
                assertEquals(apply, decodedApply);
                assertTrue(decodedApply.state().getValue(ModelledOverheadSupportBlock.DIAGONAL));
                assertEquals(11L, decodedApply.revision());
                assertEquals(0, buffer.readableBytes());
            } finally {
                buffer.release();
            }
        }
    }

    @Test
    void resultCodecStillRoundTrips() {
        var result = new OverheadSupportEditNetwork.Result(UUID.randomUUID(), false, "invalid_parameters");
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.NEOFORGE);
        try {
            OverheadSupportEditNetwork.Result.CODEC.encode(buffer, result);
            assertEquals(result, OverheadSupportEditNetwork.Result.CODEC.decode(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }
}
