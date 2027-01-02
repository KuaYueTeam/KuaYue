package cn.kycraft.kuayue.overhead_line.pantograph.contact;

/**
 * Why a contact query or index lookup could not answer.
 *
 * <p>The three-state contract keeps this distinct from {@link ContactQueryResult.Kind#ABSENT}:
 * an absent answer means the loaded world was queried and contains no contact wire at the bow,
 * while an unavailable answer means the query itself could not be trusted.</p>
 */
public enum UnavailableReason {
    /** The contact wire source is not readable (server/level not loaded, data unreadable, wrong side). */
    SOURCE_UNAVAILABLE,
    /** A chunk touched by the bow or its sweep is not loaded; the index never loads chunks. */
    CHUNK_UNLOADED,
    /** The index skipped a wire because one of its endpoint chunks was unloaded at build time. */
    PENDING_CHUNK,
    /** The spatial index has no usable snapshot (never built or the last build failed). */
    INDEX_UNAVAILABLE
}
