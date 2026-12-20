package cn.kycraft.kuayue.interlocking.signal.axle;

import static org.junit.jupiter.api.Assertions.*;

import com.simibubi.create.content.trains.graph.DimensionPalette;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;

import net.createmod.catnip.data.Couple;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import java.util.UUID;

class AxleCounterTest {
    @Test
    void resetClearsForwardAndReverseCounters() {
        var counter = new AxleCounter();
        counter.setId(UUID.randomUUID());
        counter.blockEntityPos = BlockPos.ZERO;
        counter.blockEntityDimension = Level.OVERWORLD;
        counter.setLocation(
                Couple.create(
                        new TrackNodeLocation(new Vec3(0, 64, 0)).in(Level.OVERWORLD),
                        new TrackNodeLocation(new Vec3(10, 64, 0)).in(Level.OVERWORLD)),
                0.5);
        var palette = new DimensionPalette();
        var tag = new CompoundTag();
        counter.write(tag, null, palette);
        tag.putLong("Forward", 14L);
        tag.putLong("Reverse", 7L);
        counter.read(tag, null, false, palette);
        assertEquals(14L, counter.forward());
        assertEquals(7L, counter.reverse());

        counter.reset();
        assertEquals(0L, counter.forward());
        assertEquals(0L, counter.reverse());

        var saved = new CompoundTag();
        counter.write(saved, null, palette);
        assertEquals(0L, saved.getLong("Forward"));
        assertEquals(0L, saved.getLong("Reverse"));
    }
}
