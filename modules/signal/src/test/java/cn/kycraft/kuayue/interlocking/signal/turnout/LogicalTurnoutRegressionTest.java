package cn.kycraft.kuayue.interlocking.signal.turnout;

import static org.junit.jupiter.api.Assertions.*;

import com.simibubi.create.content.trains.graph.DimensionPalette;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;

import net.createmod.catnip.data.Couple;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import java.util.UUID;

class LogicalTurnoutRegressionTest {
    @Test
    void malformedInsideUuidIsIgnoredAndStalePassingIsPruned() {
        var turnout = new LogicalTurnout();
        turnout.setId(UUID.randomUUID());
        turnout.blockEntityPos = BlockPos.ZERO;
        turnout.blockEntityDimension = Level.OVERWORLD;
        var site = new TrackNodeLocation(new Vec3(0, 64, 0)).in(Level.OVERWORLD);
        var stem = new TrackNodeLocation(new Vec3(-10, 64, 0)).in(Level.OVERWORLD);
        turnout.setLocation(Couple.create(site, stem), 0.5);
        var dimensions = new DimensionPalette();
        var tag = new CompoundTag();
        turnout.write(tag, null, dimensions);
        tag.putInt("Pairs", 1);
        tag.putInt("Normal", 0);
        tag.put("Site", site.write(dimensions));
        tag.putInt("Slot", 0);

        UUID staleTrainId = UUID.randomUUID();
        var inside = new CompoundTag();
        inside.putInt("not-a-uuid", 0);
        inside.putInt(staleTrainId.toString(), 0);
        tag.put("Inside", inside);

        assertDoesNotThrow(() -> turnout.read(tag, null, false, dimensions));
        assertEquals(1, turnout.passingCount());
        assertTrue(turnout.isPassing(staleTrainId));

        var graph = new TrackGraph();
        turnout.prunePassing(graph);
        assertEquals(0, turnout.passingCount());
        assertFalse(turnout.isPassing(staleTrainId));
    }
}
