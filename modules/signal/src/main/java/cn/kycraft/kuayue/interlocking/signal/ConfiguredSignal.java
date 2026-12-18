package cn.kycraft.kuayue.interlocking.signal;

import com.simibubi.create.content.trains.graph.DimensionPalette;
import com.simibubi.create.content.trains.signal.SingleBlockEntityEdgePoint;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;

/** Survey-readable installation metadata on an independent signal TEP. */
public abstract class ConfiguredSignal extends SingleBlockEntityEdgePoint {
    private SignalConfiguration configuration;
    public final Filaments filaments = new Filaments();
    private java.util.Map<String, Integer> levels = java.util.Map.of();

    public java.util.Map<String, Integer> levels() {
        return levels;
    }

    public void levels(java.util.Map<String, Integer> values) {
        levels = java.util.Map.copyOf(values);
    }

    protected ConfiguredSignal(SignalConfiguration.Preset preset) {
        configuration = preset.configuration();
    }

    public SignalConfiguration configuration() {
        return configuration;
    }

    public void configuration(SignalConfiguration value) {
        configuration = java.util.Objects.requireNonNull(value);
        filaments.retain(configuration);
    }

    @Override
    public boolean canCoexistWith(
            com.simibubi.create.content.trains.graph.EdgePointType<?> other, boolean front) {
        return other == SignalModule.INSULATOR.getEdgePoint().getEntry();
    }

    @Override
    public void write(
            CompoundTag tag, HolderLookup.Provider registries, DimensionPalette dimensions) {
        super.write(tag, registries, dimensions);
        tag.put("Installation", SignalConfigurationCodec.write(configuration));
        tag.put("Filaments", filaments.save());
    }

    @Override
    public void read(
            CompoundTag tag,
            HolderLookup.Provider registries,
            boolean migration,
            DimensionPalette dimensions) {
        super.read(tag, registries, migration, dimensions);
        if (tag.contains("Installation"))
            configuration = SignalConfigurationCodec.read(tag.getCompound("Installation"));
        filaments.load(tag.getCompound("Filaments"));
    }
}
