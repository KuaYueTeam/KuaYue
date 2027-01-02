package cn.kycraft.kuayue.overhead_line.pantograph.power;

import cn.kycraft.kuayue.overhead_line.pantograph.entity.PantographIdentity;
import org.jetbrains.annotations.Nullable;

/**
 * Black-box bidirectional electrical interface of one pantograph. External power systems talk to
 * this interface only; they never touch mechanical state.
 *
 * <p>Contract:</p>
 * <ul>
 *     <li>the identity is stable across ticks, reloads, assembly and disassembly;</li>
 *     <li>contact, energized and every electrical value are reported through {@link #state()};</li>
 *     <li>without a connected supply the state is unavailable and all electrical values,
 *     including available power, are zero;</li>
 *     <li>requests are non-negative kilowatts; accepted power never exceeds requested power,
 *     available capacity, and is zero while not collecting;</li>
 *     <li>{@link #applyControl(double)} maps a control value continuously and linearly to the
 *     power request.</li>
 * </ul>
 */
public interface PantographPowerPort {
    PantographIdentity identity();

    /** Current electrical snapshot. Never {@code null}. */
    PowerState state();

    /** Updates the mechanical contact / energization inputs and recomputes the snapshot. */
    void updateContact(boolean inContact, boolean energized);

    /**
     * Requests power. Negative or non-finite values are rejected; values above the available
     * capacity are accepted only up to the capacity.
     */
    void requestPower(double requestedDrawKilowatts, double requestedReturnKilowatts);

    /** Replaces the request with the linear mapping of {@code control} (see {@link PowerDemand}). */
    void applyControl(double control);

    /** Connects or disconnects the supply source; {@code null} means no grid. */
    void attachSource(@Nullable PowerSource source);

    /** Installs the supply resolver (single-car default, cross-car extension point). */
    void setSupplyResolver(PowerSupplyResolver resolver);
}
