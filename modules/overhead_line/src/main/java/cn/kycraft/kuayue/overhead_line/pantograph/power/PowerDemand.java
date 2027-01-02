package cn.kycraft.kuayue.overhead_line.pantograph.power;

/**
 * Bidirectional power request of one pantograph, split into a draw and a return component.
 * Both values are non-negative kilowatts and are linear in the caller's control value: a control
 * of {@code 0..1} in the draw direction maps continuously and linearly to
 * {@code 0..maxSupplyKilowatts}, and the same in the return direction to
 * {@code 0..maxReturnKilowatts}.
 *
 * @param requestedDrawKilowatts power requested from the supply, kW
 * @param requestedReturnKilowatts power requested to be returned to the supply, kW
 */
public record PowerDemand(double requestedDrawKilowatts, double requestedReturnKilowatts) {
    public static final PowerDemand ZERO = new PowerDemand(0.0, 0.0);

    public PowerDemand {
        requireFiniteNonNegative(requestedDrawKilowatts, "requestedDrawKilowatts");
        requireFiniteNonNegative(requestedReturnKilowatts, "requestedReturnKilowatts");
    }

    /**
     * Continuous linear control mapping: a positive control requests a draw of
     * {@code clamp(control, 0, 1) * capacity.maxSupplyKilowatts()}, a negative control requests a
     * return of {@code clamp(-control, 0, 1) * capacity.maxReturnKilowatts()}. {@code NaN} or a
     * {@code null} capacity yields {@link #ZERO}.
     */
    public static PowerDemand fromControl(double control, PowerCapacity capacity) {
        if (capacity == null || Double.isNaN(control)) {
            return ZERO;
        }
        if (control >= 0.0) {
            double fraction = Math.min(control, 1.0);
            return new PowerDemand(fraction * capacity.maxSupplyKilowatts(), 0.0);
        }
        double fraction = Math.min(-control, 1.0);
        return new PowerDemand(0.0, fraction * capacity.maxReturnKilowatts());
    }

    /** Draw-only linear mapping of a {@code 0..1} fraction to {@code maxKilowatts}. */
    public static PowerDemand fromDrawFraction(double fraction, double maxKilowatts) {
        if (maxKilowatts <= 0.0 || Double.isNaN(fraction)) {
            return ZERO;
        }
        double clamped = Math.max(0.0, Math.min(fraction, 1.0));
        return new PowerDemand(clamped * maxKilowatts, 0.0);
    }

    /** Return-only linear mapping of a {@code 0..1} fraction to {@code maxKilowatts}. */
    public static PowerDemand fromReturnFraction(double fraction, double maxKilowatts) {
        if (maxKilowatts <= 0.0 || Double.isNaN(fraction)) {
            return ZERO;
        }
        double clamped = Math.max(0.0, Math.min(fraction, 1.0));
        return new PowerDemand(0.0, clamped * maxKilowatts);
    }

    public boolean isZero() {
        return requestedDrawKilowatts == 0.0 && requestedReturnKilowatts == 0.0;
    }

    private static void requireFiniteNonNegative(double value, String name) {
        if (!Double.isFinite(value) || value < 0.0) {
            throw new IllegalArgumentException(name + " must be finite and non-negative");
        }
    }
}
