package cn.kycraft.kuayue.interlocking.signal.shunt;

import cn.kycraft.kuayue.interlocking.signal.ConfiguredSignal;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;

public class ShuntSignal extends ConfiguredSignal {
    public ShuntSignal() {
        super(SignalConfiguration.Preset.SHUNT);
    }
}
