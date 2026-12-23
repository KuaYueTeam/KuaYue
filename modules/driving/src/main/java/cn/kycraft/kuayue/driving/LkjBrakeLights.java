package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem;

/** Indications of this host's commands. Driver brakes and other TCS sources are independent. */
public record LkjBrakeLights(
        boolean unload, boolean service, boolean emergency, boolean releaseAllowed) {
    public LkjBrakeLights(boolean unload, boolean service, boolean emergency) {
        this(unload, service, emergency, false);
    }

    public static final LkjBrakeLights OFF = new LkjBrakeLights(false, false, false);

    static LkjBrakeLights from(TrainCircuitSystem.MonitorOutput output, boolean releaseAllowed) {
        return new LkjBrakeLights(
                output.tractionBlocked(),
                output.minimumBrake() > 0 && !output.emergency(),
                output.emergency(),
                releaseAllowed);
    }

    int packed() {
        return (unload ? 1 : 0)
                | (service ? 2 : 0)
                | (emergency ? 4 : 0)
                | (releaseAllowed ? 8 : 0);
    }

    static LkjBrakeLights unpack(int value) {
        return new LkjBrakeLights(
                (value & 1) != 0, (value & 2) != 0, (value & 4) != 0, (value & 8) != 0);
    }
}
