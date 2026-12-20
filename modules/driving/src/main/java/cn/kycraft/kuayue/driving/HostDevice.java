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

    public Status status() {
        return new Status(
                switch (host.status()) {
                    case OFFLINE -> Lamp.OFF;
                    case FAULT -> Lamp.FAULT;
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
}
