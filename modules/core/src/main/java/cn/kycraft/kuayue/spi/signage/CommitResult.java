package cn.kycraft.kuayue.spi.signage;

/**
 * Result of attempting to commit a {@link SignageDocument} to a {@link SignageHost}.
 */
public enum CommitResult {
    ACCEPTED,
    STALE_SNAPSHOT,
    UNSUPPORTED_TYPE,
    INVALID_DATA,
    DENIED
}
