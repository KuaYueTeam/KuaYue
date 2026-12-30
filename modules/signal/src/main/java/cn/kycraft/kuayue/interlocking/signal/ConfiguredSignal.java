package cn.kycraft.kuayue.interlocking.signal;

import com.simibubi.create.content.trains.graph.DimensionPalette;
import com.simibubi.create.content.trains.signal.SingleBlockEntityEdgePoint;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;

/** Survey-readable installation metadata on an independent signal TEP. */
public abstract class ConfiguredSignal extends SingleBlockEntityEdgePoint {
    private SignalConfiguration configuration;
    private net.minecraft.nbt.Tag invalidInstallation;
    private final SignalConfiguration.Preset preset;
    private String number = "";
    public final Filaments filaments = new Filaments();
    private java.util.Map<String, Integer> levels = java.util.Map.of();

    public java.util.Map<String, Integer> levels() {
        return levels;
    }

    public void levels(java.util.Map<String, Integer> values) {
        levels = installationValid() ? java.util.Map.copyOf(values) : java.util.Map.of();
    }

    protected ConfiguredSignal(SignalConfiguration.Preset preset) {
        this.preset = preset;
        configuration = preset.configuration();
    }

    public SignalConfiguration configuration() {
        return configuration;
    }

    public void configuration(SignalConfiguration value) {
        var next = java.util.Objects.requireNonNull(value);
        boolean changed = !installationValid() || !next.sameInstallation(configuration);
        invalidInstallation = null;
        configuration = next;
        filaments.retain(configuration);
        if (changed) levels = java.util.Map.of();
    }

    /** A corrupt installation is retained until the player explicitly refits this head. */
    public boolean installationValid() {
        return invalidInstallation == null;
    }

    void invalidateInstallation(net.minecraft.nbt.Tag raw) {
        invalidInstallation = raw.copy();
        levels = java.util.Map.of();
    }

    public String number() {
        return number;
    }

    public void number(String value) {
        String clean = value == null ? "" : value.strip();
        number = clean.length() > 32 ? clean.substring(0, 32) : clean;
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
        tag.put("Installation", invalidInstallation == null
                ? SignalConfigurationCodec.write(configuration) : invalidInstallation.copy());
        tag.put("Filaments", filaments.save());
        if (!number.isEmpty()) tag.putString("SignalNumber", number);
    }

    @Override
    public void read(
            CompoundTag tag,
            HolderLookup.Provider registries,
            boolean migration,
            DimensionPalette dimensions) {
        super.read(tag, registries, migration, dimensions);
        invalidInstallation = null;
        configuration = preset.configuration();
        if (tag.contains("Installation")) {
            var raw = tag.get("Installation");
            var parsed = SignalConfigurationCodec.decode(raw);
            if (parsed.isPresent()) configuration = parsed.get();
            else invalidInstallation = raw.copy();
        }
        levels = java.util.Map.of();
        filaments.load(tag.getCompound("Filaments"));
        number(tag.getString("SignalNumber"));
    }
}
