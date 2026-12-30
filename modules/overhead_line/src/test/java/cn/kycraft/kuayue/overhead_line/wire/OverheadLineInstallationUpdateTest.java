package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation.Dropper;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation.Installation;
import cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData;
import com.google.gson.JsonObject;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData.AddResult.ADDED;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors.CONTACT_BONE;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors.MESSENGER_BONE;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind.OVERHEAD_LINE_WIRE;
import static org.junit.jupiter.api.Assertions.*;

class OverheadLineInstallationUpdateTest {
    @Test
    void replacesOnlyInstallationKeepsRefundAndRoundTripsSchemaFive() {
        var from = new OverheadLineEndpoint(Level.OVERWORLD, new BlockPos(5, 64, 0), MESSENGER_BONE, CONTACT_BONE);
        var to = new OverheadLineEndpoint(Level.OVERWORLD, new BlockPos(26, 64, 0), MESSENGER_BONE, CONTACT_BONE);
        var oldInstallation = new Installation(21.25, 21.5,
                List.of(new Dropper(0.25, 1), new Dropper(0.625, 1.25)));
        var original = new OverheadLineConnection(from, to, OVERHEAD_LINE_WIRE, OverheadLineMaterial.MESSENGER,
                false, configuredWireDia(0.016), oldInstallation);
        var refund = new ItemStack(Items.STONE);
        var data = new OverheadLineSavedData();
        assertEquals(ADDED, data.add(original, refund, 8, 8));
        var before = data.save(new CompoundTag(), null);
        var beforeRefund = before.getList("connections", Tag.TAG_COMPOUND).getCompound(0)
                .getCompound("refund_stack").copy();

        var updatedInstallation = new Installation(30.5, 31.25,
                List.of(new Dropper(0.2, 1.5), new Dropper(0.5, 2.25), new Dropper(0.8, 1.1)));
        var replacement = new OverheadLineConnection(from, to, OVERHEAD_LINE_WIRE,
                OverheadLineMaterial.MESSENGER, false, configuredWireDia(0.016), updatedInstallation);
        assertTrue(data.replaceInstallations(List.of(replacement)));
        assertTrue(data.isDirty());

        var saved = data.save(new CompoundTag(), null);
        assertEquals(5, saved.getInt("schema_version"));
        var entry = saved.getList("connections", Tag.TAG_COMPOUND).getCompound(0);
        assertEquals(beforeRefund, entry.getCompound("refund_stack"));
        assertEquals(30.5, entry.getDouble("primary_length"), 1e-9);
        assertEquals(31.25, entry.getDouble("contact_length"), 1e-9);
        assertEquals(3, entry.getList("droppers", Tag.TAG_COMPOUND).size());
        assertEquals(0.016, entry.getDouble("wire_dia"), 1e-9);

        var loaded = OverheadLineSavedData.load(saved, null);
        var restored = loaded.connections(Level.NETHER).findFirst().orElseThrow();
        assertEquals(replacement.inDimension(Level.NETHER), restored);
        assertEquals(0.016, restored.wireDia());
        assertEquals(OverheadLineMaterial.MESSENGER, restored.material());
        assertFalse(restored.straight());
    }

    @Test
    void failedReplacementLeavesTableOrderAndDirtyFlagUntouched() {
        var from = new OverheadLineEndpoint(Level.OVERWORLD, new BlockPos(5, 64, 0), MESSENGER_BONE, CONTACT_BONE);
        var to = new OverheadLineEndpoint(Level.OVERWORLD, new BlockPos(26, 64, 0), MESSENGER_BONE, CONTACT_BONE);
        var original = new OverheadLineConnection(from, to, OVERHEAD_LINE_WIRE, OverheadLineMaterial.MESSENGER,
                false, configuredWireDia(0.016), new Installation(21.25, 21.5, List.of(new Dropper(0.5, 1))));
        var data = new OverheadLineSavedData();
        assertEquals(ADDED, data.add(original, 8, 8));
        var clean = OverheadLineSavedData.load(data.save(new CompoundTag(), null), null);
        var replacement = new OverheadLineConnection(from, to, OVERHEAD_LINE_WIRE, OverheadLineMaterial.MESSENGER,
                false, configuredWireDia(0.016), new Installation(30, 30, List.of()));
        var unknown = new OverheadLineConnection(
                new OverheadLineEndpoint(Level.OVERWORLD, new BlockPos(5, 64, 0), MESSENGER_BONE, CONTACT_BONE),
                new OverheadLineEndpoint(Level.OVERWORLD, new BlockPos(40, 64, 0), MESSENGER_BONE, CONTACT_BONE),
                OVERHEAD_LINE_WIRE, OverheadLineMaterial.MESSENGER, false, configuredWireDia(0.016),
                new Installation(35, 35, List.of()));
        assertFalse(clean.replaceInstallations(List.of(replacement, unknown)));
        assertFalse(clean.isDirty());
        assertEquals(List.of(original.inDimension(Level.OVERWORLD)),
                clean.connections(Level.OVERWORLD).toList());

        var legacyData = new OverheadLineSavedData();
        var legacyFrom = new OverheadLineEndpoint(Level.OVERWORLD, new BlockPos(5, 64, 0), 0);
        var legacyTo = new OverheadLineEndpoint(Level.OVERWORLD, new BlockPos(26, 64, 0), 1);
        var legacy = new OverheadLineConnection(legacyFrom, legacyTo, OVERHEAD_LINE_WIRE);
        assertEquals(ADDED, legacyData.add(legacy, 8, 8));
        var cleanLegacy = OverheadLineSavedData.load(legacyData.save(new CompoundTag(), null), null);
        var legacyReplacement = new OverheadLineConnection(legacyFrom, legacyTo, OVERHEAD_LINE_WIRE);
        assertFalse(cleanLegacy.replaceInstallations(List.of(legacyReplacement)));
        assertTrue(cleanLegacy.isDirty());
        assertEquals(0, cleanLegacy.connections(Level.OVERWORLD).count());

        var unreadableTag = new CompoundTag();
        unreadableTag.putInt("schema_version", 99);
        var unreadable = OverheadLineSavedData.load(unreadableTag, null);
        assertFalse(unreadable.replaceInstallations(List.of(replacement)));
    }

    @Test
    void clientReplacementRemovesOldRecordAndInvalidatesCache() {
        var from = new OverheadLineEndpoint(Level.OVERWORLD, new BlockPos(5, 64, 11), MESSENGER_BONE, CONTACT_BONE);
        var to = new OverheadLineEndpoint(Level.OVERWORLD, new BlockPos(26, 64, 11), MESSENGER_BONE, CONTACT_BONE);
        var previous = new OverheadLineConnection(from, to, OVERHEAD_LINE_WIRE, OverheadLineMaterial.MESSENGER,
                false, configuredWireDia(0.016), new Installation(21.25, 21.5, List.of(new Dropper(0.5, 1))));
        var replacement = new OverheadLineConnection(from, to, OVERHEAD_LINE_WIRE, OverheadLineMaterial.MESSENGER,
                false, configuredWireDia(0.016), new Installation(28, 28.5, List.of(new Dropper(0.5, 1.5))));
        try {
            OverheadLineSync.clearClient();
            OverheadLineSync.upsertClient(previous);
            var invalidated = new ArrayList<OverheadLineConnection>();
            OverheadLineSync.onReplaced(invalidated::add);
            OverheadLineSync.applyBatch(new OverheadLineBatch(OverheadLineBatch.Action.REPLACE,
                    List.of(previous, replacement)));
            assertEquals(Set.of(replacement), OverheadLineSync.clientConnections());
            assertFalse(OverheadLineSync.clientConnections().contains(previous));
            assertEquals(List.of(previous), invalidated);
        } finally {
            OverheadLineSync.onReplaced(ignored -> {});
            OverheadLineSync.clearClient();
        }
    }

    @Test
    void replacementBatchCodecRoundTripsAndRejectsOddPairs() {
        var from = new OverheadLineEndpoint(Level.OVERWORLD, new BlockPos(5, 64, 12), MESSENGER_BONE, CONTACT_BONE);
        var to = new OverheadLineEndpoint(Level.OVERWORLD, new BlockPos(26, 64, 12), MESSENGER_BONE, CONTACT_BONE);
        var previous = new OverheadLineConnection(from, to, OVERHEAD_LINE_WIRE, OverheadLineMaterial.MESSENGER,
                false, configuredWireDia(0.016), new Installation(21.25, 21.5, List.of(new Dropper(0.5, 1))));
        var replacement = new OverheadLineConnection(from, to, OVERHEAD_LINE_WIRE, OverheadLineMaterial.MESSENGER,
                false, configuredWireDia(0.016), new Installation(28, 28.5, List.of(new Dropper(0.5, 1.5))));
        assertThrows(IllegalArgumentException.class, () -> new OverheadLineBatch(OverheadLineBatch.Action.REPLACE,
                List.of(previous)));
        var batch = new OverheadLineBatch(OverheadLineBatch.Action.REPLACE, List.of(previous, replacement));
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.NEOFORGE);
        try {
            OverheadLineBatch.STREAM_CODEC.encode(buffer, batch);
            assertEquals(batch, OverheadLineBatch.STREAM_CODEC.decode(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    private static double configuredWireDia(double size) {
        var params = new JsonObject();
        params.addProperty("wire_dia", size);
        return WireDiameter.fromParams(params);
    }
}
