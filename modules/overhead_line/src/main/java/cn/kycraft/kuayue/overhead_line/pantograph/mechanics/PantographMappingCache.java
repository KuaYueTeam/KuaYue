package cn.kycraft.kuayue.overhead_line.pantograph.mechanics;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Shared cache of read-only height/angle mapping tables.
 *
 * <p>The key is {@link MechanismParameters}, which contains every value that
 * affects the geometry solution (model id, part models, all three joints, all
 * link lengths, angle limits, height limits and bow-head offset). Changing any
 * of them therefore produces a different key automatically. Entries are
 * immutable; invalidation removes them so the next access rebuilds the table.</p>
 */
public final class PantographMappingCache {
    private static final PantographMappingCache SHARED = new PantographMappingCache();

    private final ConcurrentHashMap<MechanismParameters, PantographMechanism> entries = new ConcurrentHashMap<>();
    private final AtomicLong hits = new AtomicLong();
    private final AtomicLong misses = new AtomicLong();

    public PantographMappingCache() {
    }

    public static PantographMappingCache shared() {
        return SHARED;
    }

    /**
     * Returns the cached mechanism for the given parameters, building it on a
     * miss. Construction validates the joints/closure/monotonicity; an invalid
     * parameter set throws and is not cached.
     */
    public PantographMechanism get(MechanismParameters parameters) {
        Objects.requireNonNull(parameters, "parameters");
        PantographMechanism existing = entries.get(parameters);
        if (existing != null) {
            hits.incrementAndGet();
            return existing;
        }
        PantographMechanism created = new PantographMechanism(parameters);
        // Runtime references remain valid even if a rarely reused parameter set is evicted.
        if (entries.size() >= 128) {
            var keys = entries.keySet().iterator();
            if (keys.hasNext()) entries.remove(keys.next());
        }
        PantographMechanism raced = entries.putIfAbsent(parameters, created);
        if (raced != null) {
            hits.incrementAndGet();
            return raced;
        }
        misses.incrementAndGet();
        return created;
    }

    /** Removes the entry for exactly these parameters. */
    public void invalidate(MechanismParameters parameters) {
        if (parameters != null) {
            entries.remove(parameters);
        }
    }

    /** Removes every entry. */
    public void invalidateAll() {
        entries.clear();
    }

    public int size() {
        return entries.size();
    }

    public long hitCount() {
        return hits.get();
    }

    public long missCount() {
        return misses.get();
    }

    /** Resets hit/miss statistics (does not clear entries). */
    public void resetStatistics() {
        hits.set(0);
        misses.set(0);
    }
}
