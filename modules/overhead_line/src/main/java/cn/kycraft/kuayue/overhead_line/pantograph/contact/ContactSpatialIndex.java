package cn.kycraft.kuayue.overhead_line.pantograph.contact;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.jetbrains.annotations.Nullable;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Chunk-keyed spatial index over the contact wires translated by a {@link ContactWireSource}.
 *
 * <h2>Build and lookup</h2>
 * <p>The index is built lazily from {@link ContactWireSource#snapshot()} and only registers a
 * wire under the chunks covered by that wire's world AABB. A query looks up only the chunks the
 * bow can possibly touch, so it never walks the complete overhead-line connection list. Chunks
 * are never loaded: a wire whose AABB covers an unloaded chunk is not indexed and every chunk it
 * covers is marked pending, and a lookup into an unloaded chunk answers
 * {@link UnavailableReason#CHUNK_UNLOADED}.</p>
 *
 * <h2>Invalidation strategy</h2>
 * <p>The existing overhead-line data exposes no change notification and
 * The index combines saved connection revisions with periodic geometry refresh:</p>
 * <ul>
 *   <li>a low-frequency rebuild every {@value #DEFAULT_REBUILD_INTERVAL_TICKS} ticks, performed
 *       only while a pantograph is present ({@code pantographPresent == true}); with no
 *       pantograph nothing is rebuilt;</li>
 *   <li>an immediate rebuild when the source {@linkplain ContactWireSource#revision() revision}
 *       changes (world/data reload or explicit invalidation by the source);</li>
 *   <li>an immediate rebuild when the world identity object changes (normally the {@code Level}
 *       instance: a world reload, a dimension change, or a new server), or when the game time
 *       moves backwards (a new world time line);</li>
 *   <li>an optional per-chunk {@link ChunkRevisionSource}: when supplied, the 3x3 chunk
 *       neighbourhood around the query position is polled, and a changed chunk revision triggers
 *       a rebuild immediately. The real overhead-line adapter supplies none (no signal exists);
 *       it relies on the 200-tick rebuild, world reload and {@link #invalidate()}.</li>
 * </ul>
 *
 * <p>Instances are not thread-safe and are expected to be used from the server tick / server
 * query thread.</p>
 */
public final class ContactSpatialIndex {
    /** Low-frequency rebuild cadence while at least one pantograph exists. */
    public static final int DEFAULT_REBUILD_INTERVAL_TICKS = 200;

    /**
     * Optional external per-chunk change signal. Return {@code 0} when no signal exists for the
     * chunk; any change of the returned value triggers an index rebuild.
     */
    @FunctionalInterface
    public interface ChunkRevisionSource {
        long revisionAt(long chunkPos);

        ChunkRevisionSource NONE = chunkPos -> 0L;
    }

    /** Result of one chunk lookup. */
    public record Lookup(List<ContactWireSource.ContactWire> wires, UnavailableReason unavailableReason) {
        public Lookup {
            wires = List.copyOf(wires);
        }

        public boolean isAvailable() {
            return unavailableReason == null;
        }
    }

    private record Snapshot(Map<Long, List<ContactWireSource.ContactWire>> byChunk,
                            Set<Long> pendingChunks) {
        static Snapshot empty() {
            return new Snapshot(Map.of(), Set.of());
        }

        List<ContactWireSource.ContactWire> wiresAt(long chunkPos) {
            return byChunk.getOrDefault(chunkPos, List.of());
        }
    }

    private final ContactWireSource source;
    private final ChunkRevisionSource chunkRevisions;
    private final int rebuildIntervalTicks;

    private final Map<Long, Long> observedChunkRevisions = new HashMap<>();

    private Snapshot snapshot = Snapshot.empty();
    /**
     * Whether a valid (successfully completed) snapshot is currently available. A failed or
     * unavailable build leaves this false and records {@link #buildFailure}, so an empty snapshot
     * can never be mistaken for a successfully built, wire-free world.
     */
    private boolean built;
    /** Reason the most recent build failed, or {@code null} when the last build succeeded. */
    private @Nullable UnavailableReason buildFailure;
    /** True when the last {@link #ensureFresh} call successfully rebuilt after a failed build. */
    private boolean recoveredDuringEnsure;
    private long builtSourceRevision;
    private long lastRebuildGameTime = Long.MIN_VALUE;
    private WeakReference<Object> lastWorld;
    private int buildCount;

    public ContactSpatialIndex(ContactWireSource source) {
        this(source, ChunkRevisionSource.NONE, DEFAULT_REBUILD_INTERVAL_TICKS);
    }

    public ContactSpatialIndex(ContactWireSource source, ChunkRevisionSource chunkRevisions, int rebuildIntervalTicks) {
        this.source = Objects.requireNonNull(source, "source");
        this.chunkRevisions = Objects.requireNonNull(chunkRevisions, "chunkRevisions");
        if (rebuildIntervalTicks <= 0) {
            throw new IllegalArgumentException("rebuildIntervalTicks must be positive");
        }
        this.rebuildIntervalTicks = rebuildIntervalTicks;
    }

    /**
     * Brings the index up to date. Called by the contact query before a lookup.
     *
     * @param worldIdentity     stable identity object of the world/level being queried (normally the
     *                          {@code Level} instance); a different identity means a reload
     * @param center            query position; only its 3x3 chunk neighbourhood is polled through
     *                          the optional {@link ChunkRevisionSource}
     * @param gameTime          current game time
     * @param pantographPresent whether a pantograph exists; the periodic rebuild runs only then
     */
    public void ensureFresh(Object worldIdentity, BlockPos center, long gameTime, boolean pantographPresent) {
        Objects.requireNonNull(worldIdentity, "worldIdentity");
        Objects.requireNonNull(center, "center");

        boolean wasFailed = buildFailure != null;
        recoveredDuringEnsure = false;
        long sourceRevision = source.revision();
        Object previousWorld = lastWorld == null ? null : lastWorld.get();

        boolean worldChanged = lastWorld != null && previousWorld != worldIdentity;
        boolean timeRewound = built && gameTime < lastRebuildGameTime;
        boolean sourceChanged = !built || builtSourceRevision != sourceRevision;
        boolean chunkChanged = chunkNeighbourhoodChanged(center);
        boolean periodicDue = built && pantographPresent
                && gameTime - lastRebuildGameTime >= rebuildIntervalTicks;

        if (sourceChanged || worldChanged || timeRewound || chunkChanged || periodicDue) {
            rebuild(worldIdentity, center, gameTime);
            recoveredDuringEnsure = wasFailed && built;
        } else if (lastWorld == null) {
            lastWorld = new WeakReference<>(worldIdentity);
        }
    }

    /**
     * Records that the source has become unavailable. Any snapshot built from earlier data is
     * discarded and the index is left not-built with an explicit failure reason, so the next
     * available call rebuilds instead of serving stale wires until the periodic rebuild is due.
     */
    void markSourceUnavailable() {
        snapshot = Snapshot.empty();
        built = false;
        buildFailure = UnavailableReason.SOURCE_UNAVAILABLE;
        recoveredDuringEnsure = false;
    }

    /**
     * True when the {@link #ensureFresh} call that just ran successfully rebuilt the index after
     * a prior failed/unavailable build. The contact query reports that one observation as
     * unavailable and uses the rebuilt snapshot on the following query.
     */
    boolean recoveredDuringEnsure() {
        return recoveredDuringEnsure;
    }

    /**
     * Rebuilds unconditionally. Wires covering unloaded chunks are skipped. An unavailable source
     * or a snapshot failure leaves the index not-built with an explicit failure reason; the empty
     * snapshot is never treated as a successful wire-free build.
     */
    public void rebuild(Object worldIdentity, BlockPos center, long gameTime) {
        Objects.requireNonNull(worldIdentity, "worldIdentity");
        Objects.requireNonNull(center, "center");
        buildCount++;
        built = false;
        buildFailure = null;
        builtSourceRevision = source.revision();
        lastRebuildGameTime = gameTime;
        lastWorld = new WeakReference<>(worldIdentity);
        observedChunkRevisions.clear();

        if (!source.isAvailable()) {
            snapshot = Snapshot.empty();
            buildFailure = UnavailableReason.SOURCE_UNAVAILABLE;
            return;
        }

        ContactWireSource.WireSnapshot raw;
        try {
            raw = source.snapshot();
        } catch (RuntimeException ex) {
            // The data became unreadable between the availability check and the snapshot.
            snapshot = Snapshot.empty();
            buildFailure = UnavailableReason.INDEX_UNAVAILABLE;
            return;
        }

        Map<Long, List<ContactWireSource.ContactWire>> byChunk = new HashMap<>();
        Set<Long> pending = new HashSet<>();
        for (ChunkPos chunk : raw.pendingChunks()) {
            pending.add(chunk.toLong());
        }

        for (ContactWireSource.ContactWire wire : raw.wires()) {
            if (!wire.validContactWire()) {
                continue;
            }
            var bounds = wire.bounds();
            if (bounds == null) {
                continue;
            }
            int minChunkX = floorToChunk(bounds.minX);
            int maxChunkX = floorToChunk(bounds.maxX);
            int minChunkZ = floorToChunk(bounds.minZ);
            int maxChunkZ = floorToChunk(bounds.maxZ);

            boolean allLoaded = true;
            for (int chunkX = minChunkX; chunkX <= maxChunkX && allLoaded; chunkX++) {
                for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                    if (!source.isChunkLoaded(chunkX, chunkZ)) {
                        allLoaded = false;
                        break;
                    }
                }
            }
            if (!allLoaded) {
                // Skip the wire and leave every chunk it could be queried from pending, so the
                // query answers UNAVAILABLE rather than ABSENT near the unloaded span.
                for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
                    for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                        pending.add(ChunkPos.asLong(chunkX, chunkZ));
                    }
                }
                continue;
            }
            for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
                for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                    long key = ChunkPos.asLong(chunkX, chunkZ);
                    byChunk.computeIfAbsent(key, unused -> new ArrayList<>()).add(wire);
                }
            }
        }

        Map<Long, List<ContactWireSource.ContactWire>> immutable = new HashMap<>();
        for (Map.Entry<Long, List<ContactWireSource.ContactWire>> entry : byChunk.entrySet()) {
            immutable.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        snapshot = new Snapshot(Map.copyOf(immutable), Set.copyOf(pending));
        built = true;
        buildFailure = null;

        // Record the current chunk signal for the neighbourhood so that the next poll detects
        // changes relative to this build.
        pollChunkNeighbourhood(center);
    }

    /**
     * Looks up the wires registered for one chunk. Does not build and never loads a chunk.
     */
    public Lookup lookup(int chunkX, int chunkZ) {
        if (!source.isChunkLoaded(chunkX, chunkZ)) {
            return new Lookup(List.of(), UnavailableReason.CHUNK_UNLOADED);
        }
        if (!built) {
            return new Lookup(List.of(), buildFailure != null
                    ? buildFailure : UnavailableReason.INDEX_UNAVAILABLE);
        }
        long key = ChunkPos.asLong(chunkX, chunkZ);
        if (snapshot.pendingChunks().contains(key)) {
            return new Lookup(List.of(), UnavailableReason.PENDING_CHUNK);
        }
        return new Lookup(snapshot.wiresAt(key), null);
    }

    /** Forces a rebuild on the next {@link #ensureFresh} call. */
    public void invalidate() {
        built = false;
        buildFailure = null;
        recoveredDuringEnsure = false;
        builtSourceRevision = 0L;
        lastRebuildGameTime = Long.MIN_VALUE;
        lastWorld = null;
        observedChunkRevisions.clear();
    }

    /** The source this index was built from. */
    public ContactWireSource source() {
        return source;
    }

    /** Number of successful or attempted builds since construction. */
    public int buildCount() {
        return buildCount;
    }

    /** Whether a valid snapshot is currently available (false after failure or invalidation). */
    public boolean isBuilt() {
        return built;
    }

    /** Reason the most recent build failed, or {@code null} when a valid snapshot exists. */
    public @Nullable UnavailableReason buildFailure() {
        return buildFailure;
    }

    /** Number of valid contact wires currently indexed. */
    public int indexedWireCount() {
        Set<String> refs = new HashSet<>();
        for (List<ContactWireSource.ContactWire> wires : snapshot.byChunk().values()) {
            for (ContactWireSource.ContactWire wire : wires) {
                refs.add(wire.wireRef());
            }
        }
        return refs.size();
    }

    /** Number of chunks that currently hold at least one indexed wire. */
    public int indexedChunkCount() {
        return snapshot.byChunk().size();
    }

    /** Number of chunks marked pending because a covering wire/chunk was unloaded at build time. */
    public int pendingChunkCount() {
        return snapshot.pendingChunks().size();
    }

    /** Game time of the last rebuild, or {@link Long#MIN_VALUE} if never built. */
    public long lastRebuildGameTime() {
        return lastRebuildGameTime;
    }

    private boolean chunkNeighbourhoodChanged(BlockPos center) {
        if (chunkRevisions == ChunkRevisionSource.NONE || !built) {
            return false;
        }
        int baseChunkX = center.getX() >> 4;
        int baseChunkZ = center.getZ() >> 4;
        boolean changed = false;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                long key = ChunkPos.asLong(baseChunkX + dx, baseChunkZ + dz);
                long current = chunkRevisions.revisionAt(key);
                Long observed = observedChunkRevisions.get(key);
                if (observed == null) {
                    observedChunkRevisions.put(key, current);
                } else if (observed.longValue() != current) {
                    changed = true;
                }
            }
        }
        return changed;
    }

    private void pollChunkNeighbourhood(BlockPos center) {
        if (chunkRevisions == ChunkRevisionSource.NONE) {
            return;
        }
        int baseChunkX = center.getX() >> 4;
        int baseChunkZ = center.getZ() >> 4;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                long key = ChunkPos.asLong(baseChunkX + dx, baseChunkZ + dz);
                observedChunkRevisions.put(key, chunkRevisions.revisionAt(key));
            }
        }
    }

    private static int floorToChunk(double coordinate) {
        return ((int) Math.floor(coordinate)) >> 4;
    }
}
