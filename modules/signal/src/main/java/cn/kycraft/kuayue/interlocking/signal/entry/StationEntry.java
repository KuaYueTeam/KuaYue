package cn.kycraft.kuayue.interlocking.signal.entry;

import cn.kycraft.kuayue.interlocking.signal.ConfiguredSignal;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;

public class StationEntry extends ConfiguredSignal {
    public StationEntry() {
        super(SignalConfiguration.Preset.ENTRY);
    }
}
