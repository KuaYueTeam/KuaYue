package cn.kycraft.kuayue.overhead_line.pantograph.contact;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation;
import cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors;
import cn.kycraft.kuayue.overhead_line.wire.ContactLines;
import cn.kycraft.lattice.content.line.LineNetwork;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineEndpoint;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineMaterial;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * {@link ContactWireSource} backed by the existing overhead-line data and geometry system.
 *
 * <ul>
 *   <li>Connections come from {@link OverheadLineSavedData#connections(ResourceKey)} for the
 *       configured dimension.</li>
 *   <li>Installed carriers supply the authoritative settled samples even after a remote
 *       support unloads. Conductor occupancy is resolved separately at the point of contact.</li>
 *   <li>Other world anchors are resolved through {@link OverheadLineAnchors#resolveLoaded(Level,
 *       OverheadLineEndpoint, OverheadLineWireKind)}, which only reads loaded chunks.</li>
 *   <li>The contact-wire polyline is the settled geometry of the existing
 *       {@link WireSpanSimulation} (the same sag/catenary model the renderer and physics use),
 *       advanced with {@link WireSpanSimulation#tick(WireSpanSimulation.Endpoints)} until the
 *       span reports {@link WireSpanSimulation#isSleeping()}. This matches the state the client
 *       renderer settles a visible span into instead of the still-unconverged constructor
 *       snapshot (which only runs two initial settle ticks). Settled geometries are cached until
 *       the span inputs change, so a query never re-simulates the same span. No geometry is
 *       reimplemented here.</li>
 *   <li>Contact anchors on independent electric wires and installed combined spans supply samples.</li>
 *   <li>Conductors report {@link ElectricalState#UNAVAILABLE}. The overhead-line data
 *       carries no live electrification information and the {@code power_network} package is an
 *       unused skeleton.</li>
 * </ul>
 *
 * <p>The source guards every data access: an unloaded server/level, a dimension that is not
 * loaded, or unreadable saved data yields {@link #isAvailable()} {@code false} instead of an
 * exception. No chunk is ever loaded explicitly.</p>
 */
public final class OverheadLineContactWireSource implements ContactWireSource {
    private static final String WIRE_REF_PREFIX = "overhead_line:";

    /**
     * Hard bound on settling ticks for one span. Normal spans sleep after the simulation has
     * been at rest for its quiet-tick count; this guard only prevents a pathological input from
     * blocking the server tick. A span that does not settle within the bound is treated as not
     * available instead of exposing half-settled geometry.
     */
    private static final int MAX_SETTLE_TICKS = 1200;

    // Pin the working set of the current snapshot. A fixed-size LRU thrashes on cyclic scans.
    private static final int MAX_NEW_SPANS_PER_TICK = 8;
    private long budgetTick = Long.MIN_VALUE;
    private int remaining;
    private boolean deferred;
    private long batchRevision;
    private long requestedTick = Long.MIN_VALUE;
    private final Set<SpanKey> live = new HashSet<>();
    private final Set<SpanKey> failed = new HashSet<>();

    private final ResourceKey<Level> dimension;
    private final Map<SpanKey, WireSpanSimulation.Geometry> settledSpans = new HashMap<>();

    private record SpanKey(WireSpanSimulation.Endpoints endpoints, WireSpanSimulation.Installation installation,
                           OverheadLineMaterial material, boolean straight) {}

    public OverheadLineContactWireSource(ResourceKey<Level> dimension) {
        this.dimension = Objects.requireNonNull(dimension, "dimension");
    }

    public ResourceKey<Level> dimension() {
        return dimension;
    }

    @Override
    public boolean isAvailable() {
        ServerLevel level = currentLevel();
        if (level == null) {
            return false;
        }
        OverheadLineSavedData data = readableData(level);
        return data != null && data.isReadable();
    }

    @Override
    public boolean isChunkLoaded(int chunkX, int chunkZ) {
        ServerLevel level = currentLevel();
        return level != null && level.getChunkSource().getChunkNow(chunkX, chunkZ) != null;
    }

    /**
     * Changes when the server level instance or the saved-data instance is replaced (world
     * reload, dimension reload) and on saved connection edits.
     */
    @Override
    public long revision() {
        ServerLevel level = currentLevel();
        if (level == null) {
            return 0L;
        }
        OverheadLineSavedData data = dataOrNull(level);
        long revision = 0x9E3779B97F4A7C15L;
        revision = revision * 31L + System.identityHashCode(level);
        revision = revision * 31L + System.identityHashCode(data);
        revision = revision * 31L + (data == null ? 0L : data.lineRevision());
        // The index samples revision before snapshot(). Request exactly one continuation
        // per subsequent tick, even when multiple pantographs query the same dimension.
        if (deferred && level.getGameTime() != budgetTick && requestedTick != level.getGameTime()) {
            requestedTick = level.getGameTime();
            batchRevision++;
        }
        return revision * 31L + batchRevision;
    }

    @Override
    public boolean insulated(ContactWire wire, Vec3 point) {
        var level = currentLevel();
        return level != null && ContactLines.insulated(LineNetwork.get(level), wire.wireRef(), point);
    }

    @Override
    public WireSnapshot snapshot() {
        ServerLevel level = currentLevel();
        if (level == null) {
            return new WireSnapshot(List.of(), Set.of());
        }
        OverheadLineSavedData data = readableData(level);
        if (data == null || !data.isReadable()) {
            return new WireSnapshot(List.of(), Set.of());
        }

        if (budgetTick != level.getGameTime()) {
            budgetTick = level.getGameTime();
            remaining = MAX_NEW_SPANS_PER_TICK;
        }
        deferred = false;
        live.clear();
        List<ContactWire> wires = new ArrayList<>();
        Set<ChunkPos> pending = new HashSet<>();
        List<OverheadLineConnection> connections = data.connections(dimension).toList();
        for (OverheadLineConnection connection : connections) {
            translate(level, connection, wires, pending);
        }
        settledSpans.keySet().retainAll(live);
        failed.retainAll(live);
        return new WireSnapshot(wires, pending);
    }

    private void translate(ServerLevel level, OverheadLineConnection connection, List<ContactWire> wires,
                           Set<ChunkPos> pending) {
        OverheadLineEndpoint from = connection.from();
        OverheadLineEndpoint to = connection.to();
        OverheadLineWireKind kind = connection.kind();
        String wireRef = wireRef(connection);
        boolean single = cn.kycraft.kuayue.overhead_line.wire.WirePairs.contact(connection);
        boolean contactKind = single || from.contactBone() != null;

        if (contactKind && connection.installation() != null) {
            var net = LineNetwork.get(level);
            var carrier = net.find(ContactLines.id(connection));
            if (carrier.isPresent()) {
                var id = carrier.get().id();
                wires.add(ContactWire.of(ContactLines.reference(id), kind,
                        underside(net.path(id).points(), carrier.get().radius()), ElectricalState.UNAVAILABLE));
                return;
            }
        }
        boolean fromLoaded = isChunkLoadedAt(level, from.blockPos());
        boolean toLoaded = isChunkLoadedAt(level, to.blockPos());
        if (!fromLoaded || !toLoaded) {
            if (contactKind) {
                // The wire may be a contact wire; we cannot tell until its endpoint chunks load.
                markCoveredChunksPending(pending, from, to);
            }
            return;
        }

        OverheadLineAnchors.Resolved fromResolved;
        OverheadLineAnchors.Resolved toResolved;
        try {
            fromResolved = OverheadLineAnchors.resolveLoaded(level, from, kind);
            toResolved = OverheadLineAnchors.resolveLoaded(level, to, kind);
        } catch (RuntimeException ex) {
            // A broken support model must not crash the tick/query thread. A contact-kind span is
            // reported as pending so its chunks answer UNAVAILABLE instead of a false ABSENT.
            if (contactKind) {
                markCoveredChunksPending(pending, from, to);
            } else {
                wires.add(ContactWire.invalid(wireRef, kind, ElectricalState.UNAVAILABLE));
            }
            return;
        }

        if (!contactKind) {
            // Recognised non-contact connection (electronic wire): never a contact
            // wire for the pantograph, but kept in the snapshot for completeness.
            wires.add(ContactWire.invalid(wireRef, kind, ElectricalState.UNAVAILABLE));
            return;
        }

        WireSpanSimulation.Installation installation = connection.installation();
        boolean valid = installation != null && fromResolved != null && toResolved != null
                && (single || (fromResolved.contact() != null && toResolved.contact() != null));
        if (!valid) {
            wires.add(ContactWire.invalid(wireRef, kind, ElectricalState.UNAVAILABLE));
            return;
        }

        WireSpanSimulation.Geometry geometry;
        try {
            var span = OverheadLineAnchors.Span.between(fromResolved, toResolved);
            var key = new SpanKey(span.pins(), span.restore(installation),
                    span.material(connection.material()), connection.straight());
            live.add(key);
            geometry = settledSpans.get(key);
            if (geometry == null) {
                if (failed.contains(key) || remaining == 0) {
                    if (!failed.contains(key)) deferred = true;
                    markCoveredChunksPending(pending, from, to);
                    return;
                }
                remaining--;
                try {
                    geometry = settledGeometry(key.endpoints(), key.installation(), key.material(), key.straight());
                } catch (RuntimeException failure) {
                    failed.add(key);
                    throw failure;
                }
            }
        } catch (RuntimeException ex) {
            // The stored span cannot be simulated (for example an out-of-range or degenerate
            // span) or did not settle within the bound. Report the covered chunks as pending
            // rather than silently dropping the wire from the ABSENT/available answer.
            markCoveredChunksPending(pending, from, to);
            return;
        }

        List<net.minecraft.world.phys.Vec3> samples = single || fromResolved.contactOnly() || toResolved.contactOnly()
                ? geometry.primary() : geometry.contact();
        if (samples.size() < 2) {
            markCoveredChunksPending(pending, from, to);
            return;
        }
        wires.add(ContactWire.of(wireRef, kind, underside(samples, connection.wireDia() / 2), ElectricalState.UNAVAILABLE));
    }

    // Rendered paths describe the wire axis. The carbon touches the lower face.
    static List<Vec3> underside(List<Vec3> axis, double radius) {
        return axis.stream().map(point -> point.add(0, -radius, 0)).toList();
    }

    /**
     * Returns the settled geometry of a span, using the same lifecycle as the client renderer:
     * construct the simulation, then call {@link WireSpanSimulation#tick} with unchanged pins
     * until it reports sleeping. Only exact inputs reused by the latest snapshot remain cached.
     * Package-visible so the contact tests can compare the adapter's
     * settled shape with an independently advanced simulation without touching the renderer.
     */
    WireSpanSimulation.Geometry settledGeometry(WireSpanSimulation.Endpoints endpoints,
                                                 WireSpanSimulation.Installation installation,
                                                 OverheadLineMaterial material, boolean straight) {
        SpanKey key = new SpanKey(endpoints, installation, material, straight);
        WireSpanSimulation.Geometry cached = settledSpans.get(key);
        if (cached != null) {
            return cached;
        }
        WireSpanSimulation.Geometry geometry = settledSimulationGeometry(endpoints, installation, material, straight);
        settledSpans.put(key, geometry);
        return geometry;
    }

    /**
     * Advances one span from the constructor state to the sleeping state and returns its current
     * geometry. A span whose simulation does not sleep within {@value #MAX_SETTLE_TICKS} ticks is
     * rejected instead of returning half-settled geometry.
     */
    public static WireSpanSimulation.Geometry settledSimulationGeometry(WireSpanSimulation.Endpoints endpoints,
                                                                  WireSpanSimulation.Installation installation,
                                                                  OverheadLineMaterial material, boolean straight) {
        WireSpanSimulation simulation = new WireSpanSimulation(endpoints, installation, material, straight);
        int ticks = 0;
        while (!simulation.isSleeping() && ticks < MAX_SETTLE_TICKS) {
            simulation.tick(endpoints);
            ticks++;
        }
        if (!simulation.isSleeping()) {
            throw new IllegalStateException("Wire span did not settle within " + MAX_SETTLE_TICKS + " ticks");
        }
        return simulation.current();
    }

    /**
     * Marks every chunk covered by the horizontal extent of the span as pending. The geometry
     * cannot be resolved while an endpoint is unloaded or the existing simulation rejects the
     * span, so a query anywhere under the span must answer UNAVAILABLE instead of ABSENT.
     */
    private static void markCoveredChunksPending(Set<ChunkPos> pending, OverheadLineEndpoint from,
                                                 OverheadLineEndpoint to) {
        int minBlockX = Math.min(from.blockPos().getX(), to.blockPos().getX());
        int maxBlockX = Math.max(from.blockPos().getX(), to.blockPos().getX());
        int minBlockZ = Math.min(from.blockPos().getZ(), to.blockPos().getZ());
        int maxBlockZ = Math.max(from.blockPos().getZ(), to.blockPos().getZ());
        for (int chunkX = minBlockX >> 4; chunkX <= maxBlockX >> 4; chunkX++) {
            for (int chunkZ = minBlockZ >> 4; chunkZ <= maxBlockZ >> 4; chunkZ++) {
                pending.add(new ChunkPos(chunkX, chunkZ));
            }
        }
    }

    private static boolean isChunkLoadedAt(ServerLevel level, net.minecraft.core.BlockPos pos) {
        return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null;
    }

    private String wireRef(OverheadLineConnection connection) {
        return WIRE_REF_PREFIX
                + dimension.location()
                + ":" + connection.from().blockPos().asLong()
                + ":" + String.valueOf(connection.from().bone())
                + "->" + connection.to().blockPos().asLong()
                + ":" + String.valueOf(connection.to().bone())
                + ":" + connection.kind().name();
    }

    private @Nullable ServerLevel currentLevel() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server == null ? null : server.getLevel(dimension);
    }

    private @Nullable OverheadLineSavedData readableData(ServerLevel level) {
        OverheadLineSavedData data = dataOrNull(level);
        return data != null && data.isReadable() ? data : null;
    }

    /**
     * {@link OverheadLineSavedData#STORAGE} throws while the level/server is not ready or the
     * dimension is not loaded; those states mean "data not readable".
     */
    private @Nullable OverheadLineSavedData dataOrNull(ServerLevel level) {
        try {
            return OverheadLineSavedData.STORAGE.get(dimension);
        } catch (IllegalStateException | IllegalArgumentException ex) {
            return null;
        }
    }
}
