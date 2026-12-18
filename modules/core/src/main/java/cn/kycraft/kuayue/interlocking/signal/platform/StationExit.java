package cn.kycraft.kuayue.interlocking.signal.platform;

import cn.kycraft.kuayue.interlocking.signal.ConfiguredSignal;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;

public class StationExit extends ConfiguredSignal {
    public StationExit() {
        super(SignalConfiguration.Preset.EXIT);
    }
}
