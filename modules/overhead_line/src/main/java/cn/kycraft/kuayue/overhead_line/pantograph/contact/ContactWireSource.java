package cn.kycraft.kuayue.overhead_line.pantograph.contact;

import cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Adapter boundary between the existing overhead-line data model and the pantograph contact
 * query.
 *
 * <p>Implementations translate stored overhead-line connections into world-space contact-wire
 * polylines. The real implementation is {@link OverheadLineContactWireSource}; tests use
 * in-memory implementations. The contact package never interprets
 * {@code OverheadLineSavedData} itself, so the overhead-line system is reused instead of
 * reimplemented.</p>
 */
public interface ContactWireSource {
    /**
     * Whether the underlying data can be read right now. Returning {@code false} makes a query
     * {@link ContactQueryResult.Kind#UNAVAILABLE} instead of {@code ABSENT}.
     */
    boolean isAvailable();

    /**
     * Whether the chunk at the given chunk coordinates is already loaded. Implementations must
     * never load a chunk. The default is suitable only for in-memory sources that have no chunks.
     */
    default boolean isChunkLoaded(int chunkX, int chunkZ) {
        return true;
    }

    /**
     * Identity of the world/data instance this source reads. A change tells the spatial index to
     * rebuild immediately (world reload or explicit data invalidation). The default {@code 0}
     * means the source has no change signal and the index falls back to its low-frequency rebuild.
     */
    default long revision() {
        return 0L;
    }

    /** Whether this point is on an insulating runner. Mechanical contact continues over its length. */
    default boolean insulated(ContactWire wire, Vec3 point) {
        return false;
    }

    /** Reads the current connection data. May be called from the index rebuild only. */
    WireSnapshot snapshot();

    /**
     * One snapshot of the overhead-line data.
     *
     * @param wires         translated connections (both contact wires and recognised non-contact
     *                      kinds, with {@link ContactWire#validContactWire()} telling them apart)
     * @param pendingChunks chunks covered by a wire whose geometry could not be resolved because
     *                      an endpoint or interior chunk was not loaded, or the existing simulation
     *                      rejected the stored span
     */
    record WireSnapshot(List<ContactWire> wires, Set<ChunkPos> pendingChunks) {
        public WireSnapshot {
            wires = List.copyOf(Objects.requireNonNull(wires, "wires"));
            pendingChunks = Set.copyOf(Objects.requireNonNull(pendingChunks, "pendingChunks"));
        }
    }

    /**
     * One translated overhead-line connection.
     *
     * @param wireRef           stable reference of the source connection, used by
     *                          {@link ContactQueryResult#wireRef()}
     * @param kind              existing {@link OverheadLineWireKind} of the connection
     * @param validContactWire  whether this connection currently defines a valid contact wire
     *                          (the existing rule: {@code kind == OVERHEAD_LINE_WIRE},
     *                          installation present and both contact bones resolved,
     *                          including spans without a messenger)
     * @param samples           world-space contact-wire polyline samples, ordered along the span;
     *                          required (at least two) only for valid contact wires
     * @param bounds            world AABB of {@code samples}; required only for valid contact wires
     * @param electricalState   electrical state, or {@link ElectricalState#UNAVAILABLE}
     */
    record ContactWire(
            String wireRef,
            OverheadLineWireKind kind,
            boolean validContactWire,
            List<Vec3> samples,
            @Nullable AABB bounds,
            ElectricalState electricalState) {
        public ContactWire {
            Objects.requireNonNull(wireRef, "wireRef");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(samples, "samples");
            Objects.requireNonNull(electricalState, "electricalState");
            samples = List.copyOf(samples);
            for (Vec3 sample : samples) {
                Objects.requireNonNull(sample, "sample");
                if (!Double.isFinite(sample.x) || !Double.isFinite(sample.y) || !Double.isFinite(sample.z)) {
                    throw new IllegalArgumentException("wire samples must be finite");
                }
            }
            if (validContactWire) {
                if (samples.size() < 2) {
                    throw new IllegalArgumentException("a valid contact wire needs at least two samples");
                }
                if (bounds == null) {
                    throw new IllegalArgumentException("a valid contact wire needs bounds");
                }
            }
        }

        /** Creates a valid contact wire and derives its world AABB from the samples. */
        public static ContactWire of(String wireRef, OverheadLineWireKind kind, List<Vec3> samples,
                                     ElectricalState electricalState) {
            List<Vec3> copy = List.copyOf(Objects.requireNonNull(samples, "samples"));
            return new ContactWire(wireRef, kind, true, copy, boundsOf(copy), electricalState);
        }

        /** Creates an entry for a resolved connection that is not a valid contact wire. */
        public static ContactWire invalid(String wireRef, OverheadLineWireKind kind, ElectricalState electricalState) {
            return new ContactWire(wireRef, kind, false, List.of(), null, electricalState);
        }

        private static AABB boundsOf(List<Vec3> samples) {
            if (samples.size() < 2) {
                throw new IllegalArgumentException("at least two samples are required");
            }
            double minX = Double.POSITIVE_INFINITY;
            double minY = Double.POSITIVE_INFINITY;
            double minZ = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY;
            double maxY = Double.NEGATIVE_INFINITY;
            double maxZ = Double.NEGATIVE_INFINITY;
            for (Vec3 sample : samples) {
                minX = Math.min(minX, sample.x);
                minY = Math.min(minY, sample.y);
                minZ = Math.min(minZ, sample.z);
                maxX = Math.max(maxX, sample.x);
                maxY = Math.max(maxY, sample.y);
                maxZ = Math.max(maxZ, sample.z);
            }
            return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
        }
    }
}
