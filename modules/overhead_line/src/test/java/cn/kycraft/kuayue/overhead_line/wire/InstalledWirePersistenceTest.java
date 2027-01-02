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
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData.AddResult.*;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors.*;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind.*;
import static org.junit.jupiter.api.Assertions.*;

class InstalledWirePersistenceTest {
    @Test
    void steelStringUsesSteelRopePresetAndExistingSpansMigrate() {
        var steel = OverheadLineMaterial.STEEL_WIRE;
        assertEquals(0.093, steel.linearDensity(), 1.0e-12);
        assertEquals(9.33e5, steel.axialStiffness(), 1.0);
        assertEquals(1.6, steel.damping(), 1.0e-12);
        assertEquals(steel, STEEL_STRING.primaryMaterial());

        var saved = installedWireSave(5);
        var entry = saved.getList("connections", Tag.TAG_COMPOUND).getCompound(0);
        entry.putString("wire", "steel_string");
        entry.putString("material", OverheadLineMaterial.MESSENGER.id());
        entry.putDouble("wire_dia", WireDiameter.DEFAULT);
        entry.put("refund_stack", new CompoundTag());
        var loaded = OverheadLineSavedData.load(saved, null).connections(Level.OVERWORLD).findFirst().orElseThrow();
        assertEquals(steel, loaded.material());

        var migrated = OverheadLineSavedData.load(
                OverheadLineSavedData.load(saved, null).save(new CompoundTag(), null), null)
                .connections(Level.OVERWORLD).findFirst().orElseThrow();
        assertEquals(steel, migrated.material());
    }

    @Test
    void bSpansUseOnlyContactInEitherDirectionAndSurviveReload() {
        var a = new Resolved(new Vec3(0, 3, 0), Vec3.ZERO, 8);
        var other = new Resolved(new Vec3(21, 3, 0), new Vec3(21, 0, 0), 8);
        var b = Resolved.contactOnly(other.contact(), 8);
        assertEquals(OverheadLineMaterial.STEEL_WIRE,
                Span.between(a, b).material(OverheadLineMaterial.STEEL_WIRE));
        var old = Span.between(a, other).install(OverheadLineMaterial.MESSENGER);
        assertTrue(old.contactLength() > 0);
        assertFalse(old.droppers().isEmpty());
        var single = new Installation(21, 0, List.of());
        for (var span : List.of(Span.between(a, b), Span.between(b, a),
                Span.between(Resolved.contactOnly(Vec3.ZERO, 8), b))) {
            assertTrue(span.contactOnly());
            assertFalse(span.pins().railway());
            assertEquals(OverheadLineMaterial.CONTACT, span.material(OverheadLineMaterial.MESSENGER));
            assertEquals(single, span.install(OverheadLineMaterial.MESSENGER));
            assertEquals(single, span.restore(old));
        }
        var rail = new OverheadLineConnection(endpoint(5, MESSENGER_BONE, CONTACT_BONE),
                endpoint(26, MESSENGER_BONE, CONTACT_BONE), OVERHEAD_LINE_WIRE,
                OverheadLineMaterial.MESSENGER, false, single);
        var data = new OverheadLineSavedData();
        assertEquals(ADDED, data.add(rail, 8, 8));
        var loaded = OverheadLineSavedData.load(data.save(new CompoundTag(), null), null);
        assertEquals(List.of(rail.inDimension(Level.NETHER)), loaded.connections(Level.NETHER).toList());
    }

    @Test
    void namedEndpointsLengthsAndPerWireDiametersSurviveSaveAndClientSnapshot() {
        var a = endpoint(5, MESSENGER_BONE, CONTACT_BONE);
        var b = endpoint(26, MESSENGER_BONE, CONTACT_BONE);
        var rail = new OverheadLineConnection(b, a, OVERHEAD_LINE_WIRE, OverheadLineMaterial.MESSENGER, false,
                configuredWireDia(0.016), new Installation(21.25, 21.5,
                        List.of(new Dropper(0.25, 1), new Dropper(0.625, 1.25))));
        assertEquals(a, rail.from());
        assertEquals(0.016, rail.wireDia());
        assertEquals(List.of(new Dropper(0.375, 1.25), new Dropper(0.75, 1)), rail.installation().droppers());
        var straight = new OverheadLineConnection(endpoint(5, ELECTRONIC_BONE, null),
                endpoint(26, ELECTRONIC_BONE, null), ELECTRONIC_WIRE, OverheadLineMaterial.ELECTRONIC, true,
                configuredWireDia(0.006), new Installation(22, 0, List.of()));
        assertEquals(0.006, straight.wireDia());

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
    void discardsVersionOneConnectionsOnLoad() {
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
        assertTrue(loaded.isDirty());
        assertTrue(loaded.connections(Level.NETHER).findAny().isEmpty());
        var current = loaded.save(new CompoundTag(), null);
        assertTrue(current.getList("connections", Tag.TAG_COMPOUND).isEmpty());
        assertFalse(OverheadLineSavedData.load(current, null).isDirty());
    }

    @Test
    void mixedSaveOnlyDropsLegacy() {
        var tag = installedWireSave(2);
        var entries = tag.getList("connections", Tag.TAG_COMPOUND);
        var legacy = entries.getCompound(0).copy();
        legacy.putBoolean("installed", false);
        entries.add(0, legacy);
        var data = OverheadLineSavedData.load(tag, null);
        assertTrue(data.isReadable());
        assertTrue(data.isDirty());
        assertEquals(1, data.connections(Level.OVERWORLD).count());
        assertNotNull(data.connections(Level.OVERWORLD).findFirst().orElseThrow().installation());
    }

    @Test
    void versionTwoInstalledWireUsesDefaultWireDiameter() {
        var loaded = OverheadLineSavedData.load(installedWireSave(2), null);
        var migrated = loaded.connections(Level.OVERWORLD).findFirst().orElseThrow();
        assertEquals(endpoint(5, ELECTRONIC_BONE, null), migrated.from());
        assertEquals(new Installation(22.0, 0.0, List.of()), migrated.installation());
        assertEquals(WireDiameter.DEFAULT, migrated.wireDia());
    }

    @Test
    void transitionalSchemaThreeCubeSizeIsIgnored() {
        var v3 = installedWireSave(3);
        v3.getList("connections", Tag.TAG_COMPOUND).getCompound(0).putDouble("cube_size", 0.023);

        var loaded = OverheadLineSavedData.load(v3, null);
        var migrated = loaded.connections(Level.OVERWORLD).findFirst().orElseThrow();
        assertEquals(WireDiameter.DEFAULT, migrated.wireDia());

        var saved = loaded.save(new CompoundTag(), null);
        assertEquals(5, saved.getInt("schema_version"));
        var entry = saved.getList("connections", Tag.TAG_COMPOUND).getCompound(0);
        assertEquals(WireDiameter.DEFAULT, entry.getDouble("wire_dia"));
        assertFalse(entry.contains("cube_size"));
    }

    @Test
    void schemaFourInstalledWireKeepsItsWireDiameter() {
        var v4 = installedWireSave(4);
        v4.getList("connections", Tag.TAG_COMPOUND).getCompound(0).putDouble("wire_dia", 0.023);

        var loaded = OverheadLineSavedData.load(v4, null);
        var migrated = loaded.connections(Level.OVERWORLD).findFirst().orElseThrow();
        assertEquals(0.023, migrated.wireDia());

        var saved = loaded.save(new CompoundTag(), null);
        assertEquals(5, saved.getInt("schema_version"));
        var entry = saved.getList("connections", Tag.TAG_COMPOUND).getCompound(0);
        assertEquals(0.023, entry.getDouble("wire_dia"));
        assertFalse(entry.contains("cube_size"));
        assertEquals(List.of(migrated), OverheadLineSavedData.load(saved, null).connections(Level.OVERWORLD).toList());
    }

    private static CompoundTag installedWireSave(int version) {
        var entry = new CompoundTag();
        entry.putString("wire", "electronic_wire");
        entry.putBoolean("installed", true);
        entry.putLong("from_pos", new BlockPos(5, 64, 0).asLong());
        entry.putString("from_bone", ELECTRONIC_BONE);
        entry.putLong("to_pos", new BlockPos(26, 64, 0).asLong());
        entry.putString("to_bone", ELECTRONIC_BONE);
        entry.putString("material", OverheadLineMaterial.ELECTRONIC.id());
        entry.putBoolean("straight", true);
        entry.putDouble("primary_length", 22.0);
        entry.putDouble("contact_length", 0.0);
        var droppers = new ListTag();
        entry.put("droppers", droppers);
        var connections = new ListTag();
        connections.add(entry);
        var saved = new CompoundTag();
        saved.putInt("schema_version", version);
        saved.put("connections", connections);
        return saved;
    }

    @Test
    void wireDiameterParamsDefaultWhenOmittedAndIgnoreCubeSize() {
        assertEquals(WireDiameter.DEFAULT, WireDiameter.fromParams(null));
        var params = new JsonObject();
        assertEquals(WireDiameter.DEFAULT, WireDiameter.fromParams(params));
        params.addProperty("cube_size", 0.015);
        assertEquals(WireDiameter.DEFAULT, WireDiameter.fromParams(params));
        params.addProperty("wire_dia", 0.02);
        assertEquals(0.02, WireDiameter.fromParams(params));
        params.addProperty("wire_dia", "0.01");
        assertThrows(IllegalArgumentException.class, () -> WireDiameter.fromParams(params));
        for (double invalid : new double[] {0.0, 0.00001, 1.1, Double.POSITIVE_INFINITY, Double.NaN}) {
            params.addProperty("wire_dia", invalid);
            assertThrows(IllegalArgumentException.class, () -> WireDiameter.fromParams(params));
        }
    }

    private static double configuredWireDia(double size) {
        var params = new JsonObject();
        params.addProperty("wire_dia", size);
        return WireDiameter.fromParams(params);
    }

    private static OverheadLineEndpoint endpoint(int x, String bone, String contactBone) {
        return new OverheadLineEndpoint(Level.OVERWORLD, new BlockPos(x, 64, 0), bone, contactBone);
    }
}
