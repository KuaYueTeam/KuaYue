package cn.kycraft.kuayue.overhead_line.wire;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;

/** Local precipitation at a cable, shared by the client ice and the server's contact effects. */
public final class WireWeather {
    private WireWeather() {}

    /** Returns true for active snowfall reaching this loaded block column, including at altitude. */
    public static boolean snowing(Level level, BlockPos pos) {
        return level.isRaining() && level.hasChunkAt(pos)
                && level.getHeight(Heightmap.Types.MOTION_BLOCKING, pos.getX(), pos.getZ()) <= pos.getY()
                && level.getBiome(pos).value().getPrecipitationAt(pos) == Biome.Precipitation.SNOW;
    }
}
