package cn.kycraft.kuayue.interlocking.signal;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.track.TrackTargetingBehaviour;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.*;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;

/** The placed block owns the configuration; the TEP keeps its survey snapshot when unloaded. */
public final class SignalConfigurationBehaviour extends BlockEntityBehaviour {
    public static final BehaviourType<SignalConfigurationBehaviour> TYPE = new BehaviourType<>();
    private final TrackTargetingBehaviour<? extends ConfiguredSignal> target;
    public final SignalConfiguration.Preset preset;
    private SignalConfiguration configuration;

    public SignalConfigurationBehaviour(
            SmartBlockEntity be,
            TrackTargetingBehaviour<? extends ConfiguredSignal> target,
            SignalConfiguration.Preset preset) {
        super(be);
        this.target = target;
        this.preset = preset;
        configuration = preset.configuration();
    }

    @Override
    public BehaviourType<?> getType() {
        return TYPE;
    }

    public SignalConfiguration configuration() {
        return configuration;
    }

    private java.util.Map<String, Integer> levels = java.util.Map.of();

    public java.util.Map<String, Integer> levels() {
        return levels;
    }

    ConfiguredSignal signal() {
        return target.getEdgePoint();
    }

    public void apply(SignalConfiguration value) {
        if (value.division() && preset != SignalConfiguration.Preset.PASSING)
            throw new IllegalArgumentException("仅通过信号机允许分管");
        if (!preset.exit() && value.indicator() != SignalConfiguration.AUTO)
            throw new IllegalArgumentException("仅出站信号机允许安装进路表示器");
        configuration = java.util.Objects.requireNonNull(value);
        tick();
        blockEntity.setChanged();
        blockEntity.sendData();
    }

    @Override
    public void tick() {
        if (getWorld().isClientSide) return;
        var signal = target.getEdgePoint();
        var actual = signal == null ? java.util.Map.<String, Integer>of() : signal.levels();
        if (!levels.equals(actual)) {
            levels = actual;
            blockEntity.sendData();
        }
        if (signal != null && !configuration.equals(signal.configuration())) {
            signal.configuration(configuration);
            Create.RAILWAYS.markTracksDirty();
        }
    }

    @Override
    public void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        if (clientPacket) {
            var state = new CompoundTag();
            levels.forEach(state::putInt);
            tag.put("Levels", state);
        }
        tag.put("Installation", SignalConfigurationCodec.write(configuration));
    }

    @Override
    public void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        if (clientPacket) {
            var values = new java.util.HashMap<String, Integer>();
            var state = tag.getCompound("Levels");
            for (String key : state.getAllKeys()) values.put(key, state.getInt(key));
            levels = java.util.Map.copyOf(values);
        }
        configuration =
                tag.contains("Installation")
                        ? SignalConfigurationCodec.read(tag.getCompound("Installation"))
                        : preset.configuration();
    }
}
