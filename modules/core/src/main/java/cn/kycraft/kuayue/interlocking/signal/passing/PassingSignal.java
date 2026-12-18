package cn.kycraft.kuayue.interlocking.signal.passing;

import cn.kycraft.kuayue.interlocking.signal.ConfiguredSignal;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;

import com.simibubi.create.content.trains.graph.DimensionPalette;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;

/** Static surveyed marker; it supplies neither a signal aspect nor an insulation pulse. */
public final class PassingSignal extends ConfiguredSignal {
    public PassingSignal() {
        super(SignalConfiguration.Preset.PASSING);
    }

    private String number = "";

    public String number() {
        return number;
    }

    public void number(String value) {
        number = value.length() > 32 ? value.substring(0, 32) : value;
    }

    @Override
    public void write(
            CompoundTag tag, HolderLookup.Provider registries, DimensionPalette dimensions) {
        super.write(tag, registries, dimensions);
        tag.putString("SignalNumber", number);
    }

    @Override
    public void read(
            CompoundTag tag,
            HolderLookup.Provider registries,
            boolean migration,
            DimensionPalette dimensions) {
        super.read(tag, registries, migration, dimensions);
        number(tag.getString("SignalNumber"));
    }
}
