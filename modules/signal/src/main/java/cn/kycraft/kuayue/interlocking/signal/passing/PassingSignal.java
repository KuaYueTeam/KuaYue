package cn.kycraft.kuayue.interlocking.signal.passing;

import cn.kycraft.kuayue.interlocking.signal.ConfiguredSignal;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;

/** Static surveyed marker; it supplies neither a signal aspect nor an insulation pulse. */
public final class PassingSignal extends ConfiguredSignal {
    public PassingSignal() {
        super(SignalConfiguration.Preset.PASSING);
    }
}
