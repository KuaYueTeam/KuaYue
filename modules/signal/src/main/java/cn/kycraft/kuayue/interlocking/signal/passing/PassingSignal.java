package cn.kycraft.kuayue.interlocking.signal.passing;

import cn.kycraft.kuayue.interlocking.signal.ConfiguredSignal;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;
import cn.kycraft.kuayue.interlocking.survey.BoundaryArchive;
import cn.kycraft.kuayue.interlocking.survey.BoundaryOwner;

import com.simibubi.create.content.trains.graph.DimensionPalette;
import com.simibubi.create.content.trains.graph.TrackGraph;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;

import java.util.UUID;

/** Static surveyed marker; it supplies neither a signal aspect nor an insulation pulse. */
public final class PassingSignal extends ConfiguredSignal {
    // Survives Create's migration to another graph edge. A new installation gets a new id.
    private UUID installation = UUID.randomUUID();
    private boolean managed;
    private BoundaryOwner owner;
    private boolean checkAfterLoad;

    public UUID installation() {
        return installation;
    }

    public boolean managed() {
        return managed;
    }

    /** Identifies the sign managing this installation, when assigned. */
    public BoundaryOwner boundaryOwner() {
        return owner;
    }

    /** Sets or clears survey ownership while leaving this signal and its equipment intact. */
    public void boundaryOwner(BoundaryOwner value) {
        owner = value;
        managed = value != null;
    }

    @Override
    public void tick(TrackGraph graph, boolean preTrains) {
        super.tick(graph, preTrains);
        if (checkAfterLoad) {
            checkAfterLoad = false;
            BoundaryOwner.changed(graph, this);
        }
    }

    @Override
    public void onRemoved(TrackGraph graph) {
        super.onRemoved(graph);
        checkAfterLoad = managed;
        if (managed) BoundaryOwner.changed(graph, this);
    }

    @Override
    public void write(
            CompoundTag tag, HolderLookup.Provider registries, DimensionPalette dimensions) {
        super.write(tag, registries, dimensions);
        tag.putUUID("InstallationId", installation);
        tag.putBoolean("Managed", managed);
        BoundaryArchive.writeOwner(tag, owner);
    }

    @Override
    public void read(
            CompoundTag tag,
            HolderLookup.Provider registries,
            boolean migration,
            DimensionPalette dimensions) {
        super.read(tag, registries, migration, dimensions);
        if (tag.hasUUID("InstallationId")) installation = tag.getUUID("InstallationId");
        owner = BoundaryArchive.readOwner(tag);
        managed = owner != null || tag.getBoolean("Managed");
        checkAfterLoad = migration || managed;
    }

    public PassingSignal() {
        super(SignalConfiguration.Preset.PASSING);
    }
}
