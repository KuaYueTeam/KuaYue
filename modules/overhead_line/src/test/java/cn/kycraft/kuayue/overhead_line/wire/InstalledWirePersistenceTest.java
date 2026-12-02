package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation.Dropper;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation.Installation;
import cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData.AddResult.*;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors.*;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind.*;
import static org.junit.jupiter.api.Assertions.*;

class InstalledWirePersistenceTest {
    @Test
    void namedEndpointsAndLengthsSurviveSaveAndClientSnapshot() {
        var a = endpoint(5, MESSENGER_BONE, CONTACT_BONE);
        var b = endpoint(26, MESSENGER_BONE, CONTACT_BONE);
        var rail = new OverheadLineConnection(b, a, OVERHEAD_LINE_WIRE, OverheadLineMaterial.MESSENGER, false,
                new Installation(21.25, 21.5, List.of(new Dropper(0.25, 1), new Dropper(0.625, 1.25))));
        assertEquals(a, rail.from());
        assertEquals(List.of(new Dropper(0.375, 1.25), new Dropper(0.75, 1)), rail.installation().droppers());
        var straight = new OverheadLineConnection(endpoint(5, ELECTRONIC_BONE, null),
                endpoint(26, ELECTRONIC_BONE, null), ELECTRONIC_WIRE, OverheadLineMaterial.ELECTRONIC, true,
                new Installation(22, 0, List.of()));

        var data = new OverheadLineSavedData();
        assertEquals(ADDED, data.add(rail, 8, 8));
        assertEquals(ADDED, data.add(straight, 8, 8));
        assertEquals(DUPLICATE, data.add(new OverheadLineConnection(a, b, rail.kind(), rail.material(), false,
                new Installation(23, 23.5, rail.installation().droppers())), 8, 8));
        var loaded = OverheadLineSavedData.load(data.save(new CompoundTag(), null), null);
        var snapshot = new OverheadLineBatch(OverheadLineBatch.Action.APPEND,
                loaded.connections(Level.NETHER).toList());
        assertEquals(List.of(rail.inDimension(Level.NETHER), straight.inDimension(Level.NETHER)), snapshot.links());

        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.NEOFORGE);
        try {
            OverheadLineBatch.STREAM_CODEC.encode(buffer, snapshot);
            assertEquals(snapshot, OverheadLineBatch.STREAM_CODEC.decode(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    @Test
    void readsActualVersionOneLayoutWithoutReinterpretingLegacyIndicesAsBones() {
        var entry = new CompoundTag();
        entry.putString("wire", "overhead_line_wire");
        entry.putLong("from_pos", new BlockPos(5, 64, 0).asLong());
        entry.putInt("from_index", 1);
        entry.putLong("to_pos", new BlockPos(26, 64, 0).asLong());
        entry.putInt("to_index", 0);
        var list = new ListTag();
        list.add(entry);
        var v1 = new CompoundTag();
        v1.putInt("schema_version", 1);
        v1.put("connections", list);

        var loaded = OverheadLineSavedData.load(v1, null);
        var migrated = loaded.connections(Level.NETHER).findFirst().orElseThrow();
        assertEquals(new OverheadLineEndpoint(Level.NETHER, new BlockPos(5, 64, 0), 1), migrated.from());
        assertFalse(migrated.to().named());
        assertNull(migrated.installation());
        var v2 = loaded.save(new CompoundTag(), null);
        assertEquals(2, v2.getInt("schema_version"));
        assertEquals(List.of(migrated), OverheadLineSavedData.load(v2, null).connections(Level.NETHER).toList());
    }

    private static OverheadLineEndpoint endpoint(int x, String bone, String contactBone) {
        return new OverheadLineEndpoint(Level.OVERWORLD, new BlockPos(x, 64, 0), bone, contactBone);
    }
}
