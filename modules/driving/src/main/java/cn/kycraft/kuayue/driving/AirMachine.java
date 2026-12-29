package cn.kycraft.kuayue.driving;

import static cn.kycraft.lattice.create.content.train.circuit.CircuitLines.*;

import cn.kycraft.lattice.create.content.train.circuit.CircuitLines;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;

import java.util.*;

/** Sealed equipment. An isolated unit remains physically installed, with zero electrical drive. */
final class AirMachine implements DeviceRuntime {
    private final boolean compressor;
    private final CircuitLines.Source source;
    private boolean enabled, high, dirty;
    private CircuitLines lines;
    private CircuitLines.Provider switchContact;
    private CircuitLines.Provider regulator;

    AirMachine(UUID id, boolean compressor, CompoundTag data) {
        source = new CircuitLines.Source(id, compressor ? "空气压缩机" : "空气制动机");
        this.compressor = compressor;
        enabled = !data.getBoolean("Isolated");
        high = data.getBoolean("SixBar");
    }

    @Override
    public void connect(Context context) {
        close();
        lines = context.manager().circuit().lines();
        switchContact =
                lines.provide(compressor ? COMPRESSOR : DISTRIBUTOR, source, () -> enabled ? 1 : 0);
        if (!compressor)
            regulator =
                    lines.provide(
                            PIPE_TARGET, source, () -> enabled ? (high ? 600 : 500) : Double.NaN);
    }

    @Override
    public void close() {
        if (switchContact != null) switchContact.close();
        if (regulator != null) regulator.close();
        lines = null;
    }

    @Override
    public CompoundTag save() {
        var data = new CompoundTag();
        data.putBoolean("Isolated", !enabled);
        data.putBoolean("SixBar", high);
        return data;
    }

    @Override
    public boolean consumePersistenceDirty() {
        boolean result = dirty;
        dirty = false;
        return result;
    }

    @Override
    public String selector() {
        if (!enabled) return "切除";
        if (compressor) return "自动";
        return high ? "600 kPa" : "500 kPa";
    }

    @Override
    public void operate(Player player) {
        if (compressor) enabled = !enabled;
        else if (!enabled) {
            enabled = true;
            high = false;
        } else if (!high) high = true;
        else enabled = false;
        dirty = true;
    }

    @Override
    public Status status() {
        if (lines == null) return Status.offline();
        boolean permitted = lines.read(compressor ? COMPRESSOR_ENABLE : BRAKE_ENABLE) > 0;
        boolean live = enabled && permitted;
        boolean working = lines.read(compressor ? COMPRESSOR_RUNNING : CYLINDER) > 0;
        String state =
                !enabled
                        ? "手动切除"
                        : !permitted
                                ? "许可断开"
                                : compressor
                                        ? (working ? "打风" : "待机")
                                        : lines.read(PIPE_EMERGENCY) > 0 ? "紧急制动" : working ? "制动" : "缓解";
        return new Status(
                !live ? Lamp.OFF : working ? Lamp.ACTIVE : Lamp.READY, state, Long.MIN_VALUE);
    }

    List<String> gauges() {
        if (lines == null) return List.of();
        return List.of(
                "总风缸 "
                        + value(MAIN_RESERVOIR)
                        + "    总风管 "
                        + value(MAIN_PIPE)
                        + "    均衡风缸 "
                        + value(EQUALIZING)
                        + " kPa",
                "列车管 "
                        + value(BRAKE_PIPE)
                        + "    副风缸 "
                        + value(AUXILIARY)
                        + "    制动缸 "
                        + value(CYLINDER)
                        + " kPa");
    }

    private long value(Line line) {
        return Math.round(lines.read(line));
    }
}
