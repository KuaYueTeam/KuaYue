package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.lattice.content.line.Line;
import cn.kycraft.lattice.content.line.LineNetwork;
import cn.kycraft.lattice.content.line.LinePath;
import cn.kycraft.lattice.content.line.LinePreset;
import cn.kycraft.lattice.content.line.Section;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ContactIceTest {
    private static final long WEST = ChunkPos.asLong(-1, 0);
    private final LineNetwork net = new LineNetwork();
    private final ContactIce ice = new ContactIce();
    private final Line span = span(.5);
    private final String ref = ContactLines.reference(span.id());

    ContactIceTest() {
        ice.bind(net);
        ice.enter(WEST);
        net.install(span, List.of(new LinePreset(0, LinePreset.Mode.FIXED,
                path -> Line.create(ContactLines.TRACTION, 0, path))));
        ice.enter(0);
    }

    private Line span(double z) {
        return Line.create(ContactLines.CARRIER, .025, List.of(new Section.Run(ContactLines.CARRIER,
                List.of(new Vec3(-16, 64, z), new Vec3(16, 64, z))))).withSlots(1);
    }

    private static Vec3 x(double x) { return new Vec3(x, 63.975, .5); }

    private void freeze() {
        ice.flush((chunk, entries) -> {});
        for (long t = 0; t < 544; t++) ice.weather(t, true, p -> true);
        ice.flush((chunk, entries) -> {});
    }

    @Test void fullWordsCoverBothSidesAndSweepOnlyClearsCrossedRoots() {
        var other = span(1.5);
        net.install(other);
        freeze();
        assertEquals(-1, ice.word(WEST, span.id()));
        assertEquals(-1, ice.word(0, span.id()));
        assertEquals(12, ice.sweep(ref, x(-2), x(2)));
        assertEquals(0x0fffffff, ice.word(WEST, span.id()));
        assertEquals(0xfffffff0, ice.word(0, span.id()));
        assertEquals(-1, ice.word(0, other.id()));
        assertEquals(0, ice.sweep(ref, x(2), x(-2)));
        assertEquals(84, ice.sweep(ref, x(16), x(-16)));
        assertEquals(0, ice.word(0, span.id()));
        freeze();
        assertEquals(-1, ice.word(0, span.id()));
    }

    @Test void twoPassesShareOneUpdateAndSnowCannotRegrowSweptRootsThatTick() {
        freeze();
        var path = net.path(span.id());
        var strip = IceStrip.of(span.id(), path, path.chunkIntervals().getLast());
        long step = 17;
        while (strip.weather(0, step, site -> true) == 0) step++;
        assertEquals(24, ice.sweep(ref, x(0), x(8)));
        assertEquals(24, ice.sweep(ref, x(16), x(8)));
        ice.weather(step * 32, true, p -> true);
        var batches = new ArrayList<List<IceUpdate.Entry>>();
        ice.flush((chunk, entries) -> {
            assertEquals(0L, chunk.longValue());
            batches.add(entries);
        });
        assertEquals(List.of(List.of(new IceUpdate.Entry(span.id(), 0, 0xffff))), batches);
        ice.flush((chunk, entries) -> fail("Repeated a one-shot break"));
        assertTrue(ice.snapshot(0).isEmpty());
        freeze();
        assertEquals(-1, ice.word(0, span.id()));
    }

    @Test void fittingARunnerAcrossTheBoundaryClearsOnlyItsFootprint() {
        freeze();
        ice.leave(WEST);
        PhaseInsulator.install(net, span, 16);
        assertEquals(0x3fffffff, ice.word(WEST, span.id()));
        assertEquals(0xfffffffc, ice.word(0, span.id()));
        ice.flush((chunk, entries) -> assertEquals(0, entries.getFirst().broken()));
    }

    @Test void randomRootNotCellEdgeTriggersBreak() {
        freeze();
        var path = net.path(span.id());
        var strip = IceStrip.of(span.id(), path, path.chunkIntervals().getLast());
        var root = strip.sites().get(15);
        assertEquals(15, root.slot());
        assertEquals(0, ice.sweep(ref, x(15), x(root.point().x - .001)));
        assertEquals(3, ice.sweep(ref, x(root.point().x - .001), x(root.point().x + .001)));
        assertEquals(0x3fffffff, ice.word(0, span.id()));
        assertEquals(0, ice.sweep(ref, x(16), x(15)));
    }

    @Test void savedGradesSurviveUnloadWithoutReplayingBreaksAndRemovalClearsThem() {
        freeze();
        ice.sweep(ref, x(2), x(5));
        ice.leave(0);
        for (long t = 0; t < 1100; t++) ice.weather(t, false, p -> false);
        assertEquals(0, ice.word(WEST, span.id()));
        int remaining = ice.word(0, span.id());
        assertNotEquals(0, remaining);
        var copy = ContactIce.load(ice.save(new CompoundTag(), RegistryAccess.EMPTY), RegistryAccess.EMPTY);
        copy.bind(net);
        copy.enter(0);
        assertEquals(List.of(new IceUpdate.Entry(span.id(), remaining, 0)), copy.snapshot(0));
        net.remove(span.id(), span.revision());
        assertTrue(copy.snapshot(0).isEmpty());
        assertTrue(ice.snapshot(0).isEmpty());
    }

    @Test void shelterAndInsulatorRemainClearAndThawIsGradual() {
        PhaseInsulator.install(net, span, 20);
        for (long t = 0; t < 544; t++) ice.weather(t, true, p -> p.x >= 0);
        assertEquals(0, ice.word(WEST, span.id()));
        assertEquals(0xfffffc3f, ice.word(0, span.id()));
        for (long t = 544; t < 864; t++) ice.weather(t, false, p -> false);
        assertNotEquals(0, ice.word(0, span.id()));
        assertNotEquals(0xfffffc3f, ice.word(0, span.id()));
        for (long t = 864; t < 1700; t++) ice.weather(t, false, p -> false);
        assertTrue(ice.snapshot(0).isEmpty());
    }

    @Test void shortCornersDoNotConcentrateSixteenRootsAndClientUsesSameSeed() {
        var path = new LinePath(List.of(x(15.99999), x(26)));
        var key = new UUID(12345, 67890);
        var ranges = path.chunkIntervals();
        assertTrue(IceStrip.of(key, path, ranges.getFirst()).sites().isEmpty());
        var part = IceStrip.of(key, path, ranges.getLast());
        assertFalse(part.sites().isEmpty());
        assertEquals(part, IceStrip.of(key, path, ranges.getLast()));
        assertNotEquals(part, IceStrip.of(new UUID(12345, 67891), path, ranges.getLast()));
    }

    @Test void networkRoundTripIncludesZeroAndHighestSlot() {
        var update = new IceUpdate(ResourceLocation.parse("minecraft:overworld"), WEST, List.of(
                new IceUpdate.Entry(span.id(), 0, 0x8000), new IceUpdate.Entry(UUID.randomUUID(), -1, 0)));
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.NEOFORGE);
        try {
            IceUpdate.CODEC.encode(buffer, update);
            assertEquals(update, IceUpdate.CODEC.decode(buffer));
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }
}
