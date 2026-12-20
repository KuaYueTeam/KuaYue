package cn.kycraft.kuayue.interlocking.signal;

import com.simibubi.create.content.trains.track.TrackTargetingBehaviour;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;

final class RailTestTrack {
    private RailTestTrack() {}

    static BlockPos fixtureOrigin(GameTestHelper helper) {
        // The GameTest server scatters templates up to 15 million blocks away. Keep the
        // real rigid bodies within the precision range of the physics engine.
        var pos = helper.absolutePos(BlockPos.ZERO);
        return new BlockPos(
                Math.floorMod(pos.getX(), 160) * 64, 80, Math.floorMod(pos.getZ(), 160) * 128);
    }

    static void bind(
            ServerLevel level,
            BlockPos pos,
            BlockPos rail,
            TrackTargetingBehaviour<?> target,
            boolean direction) {
        var tag = new CompoundTag();
        target.write(tag, level.registryAccess(), false);
        tag.put("TargetTrack", NbtUtils.writeBlockPos(rail.subtract(pos)));
        tag.putBoolean("TargetDirection", direction);
        target.read(tag, level.registryAccess(), false);
    }
}
