package cn.kycraft.kuayue.driving;

import java.util.UUID;

public final class CollectorDevice implements DeviceRuntime {
    private final SignalCollector collector;
    private Context context;
    private long activity = Long.MIN_VALUE;

    public CollectorDevice(UUID id, MonitorEquipmentBlock.Kind kind) {
        collector = new SignalCollector(id, kind);
    }

    public SignalCollector collector() {
        return collector;
    }

    public void connect(Context context) {
        this.context = context;
        collector.connect(context.manager().security(), context.location());
    }

    public void updateInputs(long tick) {
        collector.publish(context.manager().getTrain(), tick);
        if (collector.inputAvailable()) activity = tick;
    }

    public Status status() {
        return context == null
                ? Status.offline()
                : new Status(
                        collector.inputAvailable() ? Lamp.ACTIVE : Lamp.OFF,
                        collector.inputAvailable() ? collector.label() : "输入不可用",
                        activity);
    }

    public void close() {
        collector.close();
        context = null;
    }

    @Override
    public void refresh(Context context) {
        connect(context);
    }
}
