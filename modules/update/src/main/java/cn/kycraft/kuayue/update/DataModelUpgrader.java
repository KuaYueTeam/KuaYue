package cn.kycraft.kuayue.update;

/**
 * Contract for upgrading a KuaYue 1.0 (NeoKuayue) data model into its KuaYue 2.0 representation.
 *
 * @param <S> legacy 1.0 source model or NBT payload
 * @param <T> upgraded 2.0 target model or NBT payload
 */
public interface DataModelUpgrader<S, T> {

    /**
     * Stable identifier used for logging and idempotency tracking in {@link UpdateHistorySavedData}.
     */
    String id();

    /**
     * Human-readable summary of what this upgrader converts.
     */
    String description();

    /**
     * Converts a 1.0 source object into its 2.0 representation.
     */
    T upgrade(S legacy);
}
