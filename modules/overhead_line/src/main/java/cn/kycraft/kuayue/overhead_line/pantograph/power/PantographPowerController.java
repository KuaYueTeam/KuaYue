package cn.kycraft.kuayue.overhead_line.pantograph.power;

import cn.kycraft.kuayue.overhead_line.pantograph.entity.PantographIdentity;
import org.jetbrains.annotations.Nullable;

/**
 * Default {@link PantographPowerPort} implementation. It is a pure state machine: no grid, no
 * hardcoded locomotive power and no dual-pantograph assumptions. Without a source it reports an
 * unavailable state whose electrical values — including available power — are all zero.
 */
public final class PantographPowerController implements PantographPowerPort {
    private final PantographIdentity identity;
    private PowerSource source;
    private PowerSupplyResolver resolver = PowerSupplyResolver.SINGLE_CAR;
    private boolean inContact;
    private boolean energized;
    private double requestedDrawKilowatts;
    private double requestedReturnKilowatts;
    private double acceptedDrawKilowatts;
    private double acceptedReturnKilowatts;
    private PowerState state;

    public PantographPowerController(PantographIdentity identity) {
        this(identity, PowerSource.NONE, PowerSupplyResolver.SINGLE_CAR);
    }

    public PantographPowerController(PantographIdentity identity, @Nullable PowerSource source) {
        this(identity, source, PowerSupplyResolver.SINGLE_CAR);
    }

    public PantographPowerController(PantographIdentity identity, @Nullable PowerSource source,
                                     PowerSupplyResolver resolver) {
        if (identity == null) {
            throw new IllegalArgumentException("identity is required");
        }
        this.identity = identity;
        this.source = source;
        this.resolver = resolver == null ? PowerSupplyResolver.SINGLE_CAR : resolver;
        recompute();
    }

    @Override
    public PantographIdentity identity() {
        return identity;
    }

    @Override
    public PowerState state() {
        return state;
    }

    /** The currently resolved capacity, or {@code null} when unavailable. */
    @Nullable
    public PowerCapacity capacity() {
        return resolver.resolve(identity, source);
    }

    @Override
    public void updateContact(boolean inContact, boolean energized) {
        if (this.inContact == inContact && this.energized == energized) {
            return;
        }
        this.inContact = inContact;
        this.energized = energized;
        recompute();
    }

    @Override
    public void requestPower(double requestedDrawKilowatts, double requestedReturnKilowatts) {
        double draw = sanitize(requestedDrawKilowatts);
        double ret = sanitize(requestedReturnKilowatts);
        if (this.requestedDrawKilowatts == draw && this.requestedReturnKilowatts == ret) {
            return;
        }
        this.requestedDrawKilowatts = draw;
        this.requestedReturnKilowatts = ret;
        recompute();
    }

    @Override
    public void applyControl(double control) {
        PowerCapacity capacity = capacity();
        PowerDemand demand = PowerDemand.fromControl(control, capacity);
        requestPower(demand.requestedDrawKilowatts(), demand.requestedReturnKilowatts());
    }

    @Override
    public void attachSource(@Nullable PowerSource source) {
        if (this.source == source) {
            return;
        }
        this.source = source;
        recompute();
    }

    @Override
    public void setSupplyResolver(PowerSupplyResolver resolver) {
        this.resolver = resolver == null ? PowerSupplyResolver.SINGLE_CAR : resolver;
        recompute();
    }

    /**
     * Recomputes availability and accepted power. Accepting power requires an available supply, a
     * collecting pantograph (contact and energized) and a non-zero request; every other case
     * accepts zero so stale values never leak across a contact loss, chunk reload or re-tracking.
     */
    public void recompute() {
        PowerCapacity capacity = resolver.resolve(identity, source);
        if (capacity == null) {
            acceptedDrawKilowatts = 0.0;
            acceptedReturnKilowatts = 0.0;
            state = PowerState.unavailable(inContact, energized, requestedDrawKilowatts, requestedReturnKilowatts);
            return;
        }
        boolean collecting = inContact && energized;
        double acceptedDraw = collecting
                ? Math.min(requestedDrawKilowatts, capacity.maxSupplyKilowatts()) : 0.0;
        double acceptedReturn = collecting
                ? Math.min(requestedReturnKilowatts, capacity.maxReturnKilowatts()) : 0.0;
        acceptedDrawKilowatts = acceptedDraw;
        acceptedReturnKilowatts = acceptedReturn;
        double netKilowatts = acceptedDraw - acceptedReturn;
        double currentAmps = capacity.nominalVoltageVolts() > 0.0
                ? netKilowatts * 1000.0 / capacity.nominalVoltageVolts() : 0.0;
        state = new PowerState(true, inContact, energized,
                capacity.nominalVoltageVolts(), currentAmps,
                capacity.maxSupplyKilowatts(), capacity.maxReturnKilowatts(),
                requestedDrawKilowatts, requestedReturnKilowatts,
                acceptedDraw, acceptedReturn);
    }

    /** Resets contact, request and accepted power; used when a chunk unloads or tracking restarts. */
    public void clearTransient() {
        inContact = false;
        energized = false;
        requestedDrawKilowatts = 0.0;
        requestedReturnKilowatts = 0.0;
        acceptedDrawKilowatts = 0.0;
        acceptedReturnKilowatts = 0.0;
        recompute();
    }

    private static double sanitize(double value) {
        if (!Double.isFinite(value) || value < 0.0) {
            return 0.0;
        }
        return value;
    }
}
