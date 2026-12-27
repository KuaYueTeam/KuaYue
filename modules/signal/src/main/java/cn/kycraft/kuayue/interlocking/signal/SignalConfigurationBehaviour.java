package cn.kycraft.kuayue.interlocking.signal;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.track.TrackTargetingBehaviour;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.*;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/** The placed block owns the configuration; the TEP keeps its survey snapshot when unloaded. */
public final class SignalConfigurationBehaviour extends BlockEntityBehaviour {
    public static final BehaviourType<SignalConfigurationBehaviour> TYPE = new BehaviourType<>();
    private final TrackTargetingBehaviour<? extends ConfiguredSignal> target;
    public final SignalConfiguration.Preset preset;
    private SignalConfiguration configuration;
    private net.minecraft.nbt.Tag invalidInstallation;
    private String number = "";
    private boolean numberCommitted;
    private java.util.Map<String, Integer> levels = java.util.Map.of();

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

    public String number() {
        return number;
    }

    public java.util.Map<String, Integer> levels() {
        return levels;
    }

    public void setClientLevels(java.util.Map<String, Integer> next) {
        levels = java.util.Map.copyOf(next);
    }

    ConfiguredSignal signal() {
        return target.getEdgePoint();
    }

    public void apply(SignalConfiguration value) {
        var current = signal();
        apply(value, !numberCommitted && number.isEmpty() && current != null ? current.number() : number);
    }

    public void apply(SignalConfiguration value, String signalNumber) {
        if (value.division() && preset != SignalConfiguration.Preset.PASSING)
            throw new IllegalArgumentException("仅通过信号机允许分管");
        if (!preset.exit() && value.indicator() != SignalConfiguration.AUTO)
            throw new IllegalArgumentException("仅出站信号机允许安装进路表示器");
        configuration = java.util.Objects.requireNonNull(value);
        invalidInstallation = null;
        String clean = signalNumber == null ? "" : signalNumber.strip();
        number = clean.length() > 32 ? clean.substring(0, 32) : clean;
        numberCommitted = true;
        var signal = target.getEdgePoint();
        if (signal != null) {
            var previous = signal.configuration();
            boolean layoutChanged = !signal.installationValid() || !configuration.sameInstallation(previous);
            signal.configuration(configuration);
            signal.number(number);
            if (Create.RAILWAYS != null) Create.RAILWAYS.markTracksDirty();
            if (layoutChanged && getWorld() instanceof ServerLevel serverLevel) {
                NeoForge.EVENT_BUS.post(
                        new SignalConfigurationChangedEvent(
                                serverLevel, signal, previous, configuration));
            }
        }
        tick();
        blockEntity.setChanged();
        blockEntity.sendData();
    }

    @Override
    public void tick() {
        var world = getWorld();
        if (world == null || world.isClientSide) return;
        var signal = target.getEdgePoint();
        if (signal != null) {
            boolean dirty = false;
            if (invalidInstallation != null && signal.installationValid()) {
                signal.invalidateInstallation(invalidInstallation);
                dirty = true;
                if (world instanceof ServerLevel serverLevel)
                    NeoForge.EVENT_BUS.post(new SignalConfigurationChangedEvent(
                            serverLevel, signal, signal.configuration(), configuration));
            } else if (invalidInstallation == null && signal.installationValid()
                    && !configuration.equals(signal.configuration())) {
                var previous = signal.configuration();
                signal.configuration(configuration);
                dirty = true;
                if (!configuration.sameInstallation(previous) && world instanceof ServerLevel serverLevel) {
                    NeoForge.EVENT_BUS.post(
                            new SignalConfigurationChangedEvent(
                                    serverLevel, signal, previous, configuration));
                }
            }
            if (!number.equals(signal.number())) {
                if (!numberCommitted && number.isEmpty() && !signal.number().isEmpty()) {
                    number = signal.number();
                    numberCommitted = true;
                    blockEntity.setChanged();
                    blockEntity.sendData();
                } else {
                    signal.number(number);
                    numberCommitted = true;
                    dirty = true;
                }
            }
            if (dirty && Create.RAILWAYS != null) Create.RAILWAYS.markTracksDirty();
        }
        var actual = signal == null ? java.util.Map.<String, Integer>of() : signal.levels();
        if (!levels.equals(actual)) {
            levels = actual;
            if (world instanceof ServerLevel serverLevel) {
                PacketDistributor.sendToPlayersTrackingChunk(
                        serverLevel,
                        new ChunkPos(blockEntity.getBlockPos()),
                        new SignalConfigurationPackets.Levels(blockEntity.getBlockPos(), levels));
            }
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
        tag.put("Installation", invalidInstallation == null
                ? SignalConfigurationCodec.write(configuration) : invalidInstallation.copy());
        if (!number.isEmpty()) tag.putString("SignalNumber", number);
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
        invalidInstallation = null;
        configuration = preset.configuration();
        if (tag.contains("Installation")) {
            var raw = tag.get("Installation");
            var parsed = SignalConfigurationCodec.decode(raw);
            if (parsed.isPresent()) configuration = parsed.get();
            else invalidInstallation = raw.copy();
        }
        if (tag.contains("SignalNumber")) {
            String rawNum = tag.getString("SignalNumber");
            number = rawNum.length() > 32 ? rawNum.substring(0, 32) : rawNum;
            numberCommitted = true;
        } else {
            number = "";
            numberCommitted = tag.contains("Installation");
        }
    }
}
