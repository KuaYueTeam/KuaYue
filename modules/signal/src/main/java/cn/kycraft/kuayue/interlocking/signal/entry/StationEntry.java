package cn.kycraft.kuayue.interlocking.signal.entry;

import cn.kycraft.kuayue.interlocking.signal.ConfiguredSignal;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;

public class StationEntry extends ConfiguredSignal {
    @Override
    public boolean canCoexistWith(
            com.simibubi.create.content.trains.graph.EdgePointType<?> other, boolean front) {
        return other == cn.kycraft.kuayue.interlocking.signal.SignalModule.TERMINAL.getEntry()
                || super.canCoexistWith(other, front);
    }

    public StationEntry() {
        super(SignalConfiguration.Preset.ENTRY);
    }
}
