package cn.kycraft.kuayue.overhead_line.pantograph.power;

/**
 * Capacity of one electrical supply connection. There is intentionally no default, constant or
 * assumed locomotive power here: a capacity only exists when an actual supply reports one.
 *
 * @param maxSupplyKilowatts maximum power that may be drawn from the supply, kW
 * @param maxReturnKilowatts maximum power that may be returned to the supply, kW
 * @param nominalVoltageVolts nominal line voltage, V (strictly positive)
 */
public record PowerCapacity(double maxSupplyKilowatts, double maxReturnKilowatts, double nominalVoltageVolts) {
    public PowerCapacity {
        requireFiniteNonNegative(maxSupplyKilowatts, "maxSupplyKilowatts");
        requireFiniteNonNegative(maxReturnKilowatts, "maxReturnKilowatts");
        if (!Double.isFinite(nominalVoltageVolts) || nominalVoltageVolts <= 0.0) {
            throw new IllegalArgumentException("nominalVoltageVolts must be finite and positive");
        }
    }

    private static void requireFiniteNonNegative(double value, String name) {
        if (!Double.isFinite(value) || value < 0.0) {
            throw new IllegalArgumentException(name + " must be finite and non-negative");
        }
    }
}
