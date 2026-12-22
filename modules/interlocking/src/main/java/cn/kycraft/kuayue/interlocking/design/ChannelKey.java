package cn.kycraft.kuayue.interlocking.design;

/**
 * Structured cross-project channel address. Never embeds UUID ordering or magic prefixes.
 *
 * <p>{@code boundary} uses physical survey keys: {@code local->remote} for directed channels,
 * {@code local->?} for single-ended trials awaiting a peer sheet, {@code min<->max} for undirected
 * shared channels, or a single physical point key for device-level field feedback.
 */
public record ChannelKey(String dimension, String boundary, String slot) {
    public ChannelKey {
        if (dimension == null
                || dimension.isBlank()
                || boundary == null
                || boundary.isBlank()
                || slot == null
                || slot.isBlank()) {
            throw new IllegalArgumentException("ChannelKey fields must be non-blank");
        }
    }

    /** Directed station-to-station channel ({@code localKey -> remoteKey}). Rejects self-loops. */
    public static ChannelKey directed(
            String dimension, String localKey, String remoteKey, String slot) {
        if (localKey == null || localKey.isBlank())
            throw new IllegalArgumentException("localKey must be non-blank");
        if (remoteKey == null || remoteKey.isBlank())
            throw new IllegalArgumentException("remoteKey must be non-blank");
        if (localKey.equals(remoteKey))
            throw new IllegalArgumentException(
                    "Directed channel cannot form a self-loop: " + localKey);
        return new ChannelKey(dimension, localKey + "->" + remoteKey, slot);
    }

    /** Single-ended trial channel when the remote boundary has not yet been surveyed. */
    public static ChannelKey pendingDirected(String dimension, String localKey, String slot) {
        if (localKey == null || localKey.isBlank())
            throw new IllegalArgumentException("localKey must be non-blank");
        return new ChannelKey(dimension, localKey + "->?", slot);
    }

    /** Undirected shared-bus channel normalized by physical boundary keys. */
    public static ChannelKey shared(String dimension, String a, String b, String slot) {
        if (a == null || a.isBlank() || b == null || b.isBlank())
            throw new IllegalArgumentException("Shared channel boundary keys must be non-blank");
        String boundary = a.compareTo(b) <= 0 ? a + "<->" + b : b + "<->" + a;
        return new ChannelKey(dimension, boundary, slot);
    }

    /** Device-scoped channel carrying a single physical equipment port. */
    public static ChannelKey device(String dimension, String pointKey, String port) {
        if (pointKey == null || pointKey.isBlank() || port == null || port.isBlank())
            throw new IllegalArgumentException("Device channel fields must be non-blank");
        return new ChannelKey(dimension, pointKey, "field:" + port);
    }

    public boolean pending() {
        return boundary.endsWith("->?");
    }
}
