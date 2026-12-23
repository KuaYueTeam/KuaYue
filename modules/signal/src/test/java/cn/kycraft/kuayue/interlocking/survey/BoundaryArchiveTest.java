package cn.kycraft.kuayue.interlocking.survey;

import static org.junit.jupiter.api.Assertions.*;

import com.simibubi.create.content.trains.graph.TrackNodeLocation;

import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import java.util.UUID;

class BoundaryArchiveTest {
    @Test
    void saveAndLoadDoNotCrashOrFabricateZeroPosWhenNonOwnedDeviceIsNull() {
        var archive = new BoundaryArchive();
        var owner = new BlockPos(10, 64, 20);
        var from = new TrackNodeLocation(new Vec3(0, 64, 0)).in(Level.OVERWORLD);
        var to = new TrackNodeLocation(new Vec3(10, 64, 0)).in(Level.OVERWORLD);
        var rail = new RailRef(from, to, 10.0, true, "");
        var at = new SurveyRails.Point("e1", 5.0, new Vec3(5, 64, 0), rail.at(5.0).address());
        var signalId = UUID.randomUUID();
        var bindingId = UUID.randomUUID();
        var pointId = UUID.randomUUID();
        var link =
                new BoundaryLinks.Link(
                        bindingId, rail, at, pointId, signalId, null, true, "T1");
        archive.links.index.bind(owner, link);

        var tag = assertDoesNotThrow(() -> archive.save(new CompoundTag(), RegistryAccess.EMPTY));
        var loaded = BoundaryArchive.load(tag, RegistryAccess.EMPTY);
        var targets = loaded.links.index.targets(owner);
        assertEquals(1, targets.size());
        assertFalse(targets.getFirst().owned());
        assertEquals(signalId, targets.getFirst().installation());
        assertNull(targets.getFirst().device());
    }
}
