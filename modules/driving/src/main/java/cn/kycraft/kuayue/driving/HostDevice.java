package cn.kycraft.kuayue.driving;

import net.minecraft.nbt.CompoundTag;

import java.util.UUID;

public final class HostDevice implements DeviceRuntime {
    private final LkjMonitorHost host;

    public HostDevice(UUID id, CompoundTag data) {
        host = new LkjMonitorHost(id, data);
    }

    public LkjMonitorHost host() {
        return host;
    }

    public void connect(Context context) {
        host.trainManager(context.manager().trainManager());
        host.connect(context.manager().circuit(), context.manager().security(), context.location());
    }

    public void updateMonitors(long tick) {
        host.tick(tick);
    }

    public CompoundTag save() {
        return host.save();
    }

    public boolean consumePersistenceDirty() {
        return host.consumePersistenceDirty();
    }

    @Override
    public String selector() {
        return switch (host.dutyPosition()) {
            case MAIN -> "本务";
            case HELPER -> "补机";
            case ISOLATED -> "隔离";
        };
    }

    @Override
    public void operate(net.minecraft.world.entity.player.Player player) {
        host.cycleDuty();
    }

    public Status status() {
        return new Status(
                switch (host.status()) {
                    case OFFLINE -> Lamp.OFF;
                    case FAULT, INPUT_UNAVAILABLE -> Lamp.FAULT;
                    case BRAKING -> Lamp.ACTIVE;
                    case MONITORING -> Lamp.READY;
                    default -> Lamp.OFF;
                },
                host.displayStatus(),
                Long.MIN_VALUE);
    }

    public void close() {
        host.close();
    }

    public void detach() {
        host.detach();
    }

    @Override
    public void refresh(Context context) {
        connect(context);
    }
}
