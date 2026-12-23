package cn.kycraft.kuayue.interlocking.signal.passing;

import cn.kycraft.kuayue.interlocking.signal.ConfiguredSignal;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;

import com.simibubi.create.content.trains.graph.DimensionPalette;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;

import java.util.UUID;

/** Static surveyed marker; it supplies neither a signal aspect nor an insulation pulse. */
public final class PassingSignal extends ConfiguredSignal {
    // Survives Create's migration to another graph edge. A new installation gets a new id.
    private UUID installation = UUID.randomUUID();
    private boolean managed;

    public UUID installation() {
        return installation;
    }

    public boolean managed() {
        return managed;
    }

    public void managed(boolean value) {
        managed = value;
    }

    @Override
    public void write(
            CompoundTag tag, HolderLookup.Provider registries, DimensionPalette dimensions) {
        super.write(tag, registries, dimensions);
        tag.putUUID("InstallationId", installation);
        tag.putBoolean("Managed", managed);
    }

    @Override
    public void read(
            CompoundTag tag,
            HolderLookup.Provider registries,
            boolean migration,
            DimensionPalette dimensions) {
        super.read(tag, registries, migration, dimensions);
        if (tag.hasUUID("InstallationId")) installation = tag.getUUID("InstallationId");
        managed = tag.getBoolean("Managed");
    }

    public PassingSignal() {
        super(SignalConfiguration.Preset.PASSING);
    }
}
