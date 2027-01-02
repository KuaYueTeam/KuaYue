package cn.kycraft.kuayue.overhead_line.pantograph.power;

/**
 * Black-box electrical snapshot of a pantograph.
 *
 * <p>When {@link #available()} is {@code false} the supply grid is not connected or has no
 * capacity for this pantograph: every electrical value (voltage, current, maximum supply and
 * return power, accepted power) is exactly zero and {@code availablePowerKilowatts()} is zero.</p>
 *
 * @param available                whether a connected supply reported a capacity
 * @param inContact                mechanical contact with a contact wire
 * @param energized                contact wire reported as energized (electrification data)
 * @param voltageVolts             line voltage, V (0 when unavailable)
 * @param currentAmps              current equivalent of the net accepted power, A (0 when unavailable)
 * @param maxSupplyKilowatts       available draw power, kW (0 when unavailable)
 * @param maxReturnKilowatts       available return power, kW (0 when unavailable)
 * @param requestedDrawKilowatts   requested draw, kW
 * @param requestedReturnKilowatts requested return, kW
 * @param acceptedDrawKilowatts    accepted draw, kW
 * @param acceptedReturnKilowatts  accepted return, kW
 */
public record PowerState(
        boolean available,
        boolean inContact,
        boolean energized,
        double voltageVolts,
        double currentAmps,
        double maxSupplyKilowatts,
        double maxReturnKilowatts,
        double requestedDrawKilowatts,
        double requestedReturnKilowatts,
        double acceptedDrawKilowatts,
        double acceptedReturnKilowatts) {

    public PowerState {
        requireFinite(voltageVolts, "voltageVolts");
        requireFinite(currentAmps, "currentAmps");
        requireFiniteNonNegative(maxSupplyKilowatts, "maxSupplyKilowatts");
        requireFiniteNonNegative(maxReturnKilowatts, "maxReturnKilowatts");
        requireFiniteNonNegative(requestedDrawKilowatts, "requestedDrawKilowatts");
        requireFiniteNonNegative(requestedReturnKilowatts, "requestedReturnKilowatts");
        requireFiniteNonNegative(acceptedDrawKilowatts, "acceptedDrawKilowatts");
        requireFiniteNonNegative(acceptedReturnKilowatts, "acceptedReturnKilowatts");
        if (!available && (voltageVolts != 0.0 || currentAmps != 0.0 || maxSupplyKilowatts != 0.0
                || maxReturnKilowatts != 0.0 || acceptedDrawKilowatts != 0.0
                || acceptedReturnKilowatts != 0.0)) {
            throw new IllegalArgumentException("unavailable power state must carry zero electrical values");
        }
        if (acceptedDrawKilowatts > requestedDrawKilowatts + 1.0e-9
                || acceptedReturnKilowatts > requestedReturnKilowatts + 1.0e-9) {
            throw new IllegalArgumentException("accepted power cannot exceed requested power");
        }
    }

    /** State with no connected supply: unavailable and all electrical values, including available power, zero. */
    public static PowerState unavailable(boolean inContact, boolean energized,
                                         double requestedDrawKilowatts, double requestedReturnKilowatts) {
        return new PowerState(false, inContact, energized, 0.0, 0.0, 0.0, 0.0,
                requestedDrawKilowatts, requestedReturnKilowatts, 0.0, 0.0);
    }

    /** Available power for drawing, kW: zero when the supply is unavailable. */
    public double availableSupplyPowerKilowatts() {
        return maxSupplyKilowatts;
    }

    /** Available power for returning, kW: zero when the supply is unavailable. */
    public double availableReturnPowerKilowatts() {
        return maxReturnKilowatts;
    }

    public boolean isCollectingPower() {
        return available && inContact && energized
                && (acceptedDrawKilowatts > 0.0 || acceptedReturnKilowatts > 0.0);
    }

    private static void requireFinite(double value, String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite");
        }
    }

    private static void requireFiniteNonNegative(double value, String name) {
        if (!Double.isFinite(value) || value < 0.0) {
            throw new IllegalArgumentException(name + " must be finite and non-negative");
        }
    }
}
