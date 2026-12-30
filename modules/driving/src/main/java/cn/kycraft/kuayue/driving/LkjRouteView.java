package cn.kycraft.kuayue.driving;

import net.minecraft.network.RegistryFriendlyByteBuf;

import java.util.*;

/** A bounded display projection on the host's single continuous route axis, in metres. */
public record LkjRouteView(
        boolean bound,
        boolean authority,
        boolean shunting,
        boolean positioned,
        String status,
        String signalType,
        String signalNumber,
        double kilometre,
        double signalDistance,
        int branch,
        int siding,
        List<Feature> features,
        int correction,
        double trainLengthMeters,
        OperatingState operatingState,
        String inputError,
        boolean branchInputAllowed,
        boolean sidingInputAllowed,
        LkjCabSignal cabSignal,
        LkjBrakeLights brakes) {
    public LkjRouteView(boolean bound, boolean authority, boolean shunting, boolean positioned,
            String status, String signalType, String signalNumber, double kilometre,
            double signalDistance, int branch, int siding, List<Feature> features, int correction,
            double trainLengthMeters, OperatingState operatingState, String inputError,
            boolean branchInputAllowed, boolean sidingInputAllowed, LkjCabSignal cabSignal) {
        this(bound, authority, shunting, positioned, status, signalType, signalNumber, kilometre,
                signalDistance, branch, siding, features, correction, trainLengthMeters, operatingState,
                inputError, branchInputAllowed, sidingInputAllowed, cabSignal, LkjBrakeLights.OFF);
    }

    /** The next signal and the feature are projected from the very same route coordinate. */
    public boolean currentSignal(Feature f) {
        if (!positioned || !(signalDistance > 0) || f.from() != signalDistance
                || !signalNumber.equals(f.label())) return false;
        return switch (f.kind()) {
            case SIGNAL_ENTRY, SIGNAL_EXIT, SIGNAL_BLOCK, SIGNAL_CHAIN -> true;
            default -> false;
        };
    }

    public LkjRouteView(boolean bound, boolean authority, boolean shunting, boolean positioned,
            String status, String signalType, String signalNumber, double kilometre,
            double signalDistance, int branch, int siding, List<Feature> features, int correction,
            double trainLengthMeters, OperatingState operatingState, String inputError,
            boolean branchInputAllowed, boolean sidingInputAllowed) {
        this(bound, authority, shunting, positioned, status, signalType, signalNumber, kilometre,
                signalDistance, branch, siding, features, correction, trainLengthMeters, operatingState,
                inputError, branchInputAllowed, sidingInputAllowed, LkjCabSignal.NONE);
    }

    /** Operation permission is separate from which display currently owns the host. */
    public enum OperatingState {
        UNBOUND,
        DEGRADED,
        SHUNTING,
        AUTHORIZED,
        UNAUTHORIZED
    }

    public enum Kind {
        SIGNAL_ENTRY,
        SIGNAL_EXIT,
        SIGNAL_BLOCK,
        SIGNAL_CHAIN,
        STATION,
        BOUNDARY,
        NEUTRAL,
        NEUTRAL_MARKER,
        GRADE,
        CURVE_LEFT,
        CURVE_RIGHT,
        CROSSING,
        BRIDGE,
        TUNNEL,
        MILEAGE,
        TURNOUT_ENTRY,
        TURNOUT_EXIT
    }

    static final int MAX_FEATURES = 2048;
    private static final int NUMBER = cn.kycraft.kuayue.driving.data.LkjData.MAX_SIGNAL_NUMBER;

    static String clip(String value, int maximum) {
        if (value.length() <= maximum) return value;
        int end = maximum - 1;
        if (Character.isHighSurrogate(value.charAt(end - 1))) end--;
        return value.substring(0, end) + "…";
    }

    public record Feature(Kind kind, double from, double to, double value, String label) {}

    public LkjRouteView {
        features = List.copyOf(features);
    }

    public LkjRouteView(boolean bound, boolean authority, boolean shunting, boolean positioned,
            String status, String signalType, String signalNumber, double kilometre,
            double signalDistance, int branch, int siding, List<Feature> features, int correction,
            double trainLengthMeters, OperatingState operatingState, String inputError) {
        this(bound, authority, shunting, positioned, status, signalType, signalNumber, kilometre,
                signalDistance, branch, siding, features, correction, trainLengthMeters, operatingState,
                inputError, false, false);
    }

    public LkjRouteView(boolean bound, boolean authority, boolean shunting, boolean positioned,
            String status, String signalType, String signalNumber, double kilometre,
            double signalDistance, int branch, int siding, List<Feature> features, int correction,
            double trainLengthMeters, OperatingState operatingState) {
        this(bound, authority, shunting, positioned, status, signalType, signalNumber, kilometre,
                signalDistance, branch, siding, features, correction, trainLengthMeters, operatingState, "");
    }

    public LkjRouteView(
            boolean bound,
            boolean authority,
            boolean shunting,
            boolean positioned,
            String status,
            String signalType,
            String signalNumber,
            double kilometre,
            double signalDistance,
            int branch,
            int siding,
            List<Feature> features) {
        this(
                bound,
                authority,
                shunting,
                positioned,
                status,
                signalType,
                signalNumber,
                kilometre,
                signalDistance,
                branch,
                siding,
                features,
                0,
                Double.NaN,
                OperatingState.UNBOUND);
    }

    /** Display transport faults without overwriting the host's underlying measurements. */
    public LkjRouteView withFault(String error) {
        return new LkjRouteView(bound, authority, shunting, positioned, LkjMonitorHost.Status.FAULT.name(),
                signalType, signalNumber, kilometre, signalDistance, branch, siding, features, correction,
                trainLengthMeters, operatingState, error, branchInputAllowed, sidingInputAllowed, cabSignal, brakes);
    }

    public LkjRouteView withCorrection(int value) {
        return new LkjRouteView(
                bound,
                authority,
                shunting,
                positioned,
                status,
                signalType,
                signalNumber,
                kilometre,
                signalDistance,
                branch,
                siding,
                features,
                value,
                trainLengthMeters,
                operatingState,
                inputError,
                branchInputAllowed,
                sidingInputAllowed, cabSignal, brakes);
    }

    public static LkjRouteView empty() {
        return new LkjRouteView(
                false,
                false,
                false,
                false,
                "未绑定主机",
                "未知",
                "--",
                Double.NaN,
                Double.NaN,
                0,
                0,
                List.of());
    }

    public void write(RegistryFriendlyByteBuf b) {
        b.writeBoolean(bound);
        b.writeBoolean(authority);
        b.writeBoolean(shunting);
        b.writeBoolean(positioned);
        b.writeUtf(status, 256);
        b.writeUtf(signalType, 32);
        b.writeUtf(signalNumber, NUMBER);
        b.writeDouble(kilometre);
        b.writeDouble(signalDistance);
        b.writeVarInt(branch);
        b.writeVarInt(siding);
        b.writeInt(correction);
        b.writeDouble(trainLengthMeters);
        b.writeEnum(operatingState);
        b.writeUtf(clip(inputError, 256), 256);
        b.writeBoolean(branchInputAllowed);
        b.writeBoolean(sidingInputAllowed);
        b.writeEnum(cabSignal);
        b.writeByte(brakes.packed());
        if (features.size() > MAX_FEATURES) throw new IllegalArgumentException("display features");
        b.writeVarInt(features.size());
        for (var f : features) {
            b.writeEnum(f.kind);
            b.writeDouble(f.from);
            b.writeDouble(f.to);
            b.writeDouble(f.value);
            b.writeUtf(clip(f.label, 128), 128);
        }
    }

    public static LkjRouteView read(RegistryFriendlyByteBuf b) {
        boolean bound = b.readBoolean(),
                authority = b.readBoolean(),
                shunting = b.readBoolean(),
                positioned = b.readBoolean();
        String status = b.readUtf(256), type = b.readUtf(32), number = b.readUtf(NUMBER);
        double km = b.readDouble(), distance = b.readDouble();
        int branch = b.readVarInt(), siding = b.readVarInt(), correction = b.readInt();
        double trainLength = b.readDouble();
        var operating = b.readEnum(OperatingState.class);
        String inputError = b.readUtf(256);
        boolean branchAllowed = b.readBoolean(), sidingAllowed = b.readBoolean();
        var signal = b.readEnum(LkjCabSignal.class);
        var lights = LkjBrakeLights.unpack(b.readUnsignedByte());
        int count = b.readVarInt();
        if (count < 0 || count > MAX_FEATURES) throw new IllegalArgumentException("display features");
        var features = new ArrayList<Feature>();
        for (int i = 0; i < count; i++)
            features.add(
                    new Feature(
                            b.readEnum(Kind.class),
                            b.readDouble(),
                            b.readDouble(),
                            b.readDouble(),
                            b.readUtf(128)));
        return new LkjRouteView(
                bound,
                authority,
                shunting,
                positioned,
                status,
                type,
                number,
                km,
                distance,
                branch,
                siding,
                features,
                correction,
                trainLength,
                operating,
                inputError,
                branchAllowed,
                sidingAllowed, signal, lights);
    }
}
