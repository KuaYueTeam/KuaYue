package cn.kycraft.kuayue.driving;

import net.minecraft.network.RegistryFriendlyByteBuf;

import java.util.List;
import java.util.UUID;

/** Server-owned switch positions and device roster, separate from LKJ display data. */
public record CircuitPanelState(
        boolean connected,
        boolean latticeTraction,
        boolean master,
        boolean emergency,
        boolean hasSignalBand,
        boolean signalBandUp,
        String signalBandHost,
        String status,
        List<Device> devices) {
    public record Device(
            UUID id,
            String label,
            boolean bypassed,
            boolean master,
            boolean source,
            boolean selected,
            boolean host) {
        public Device(
                UUID id,
                String label,
                boolean bypassed,
                boolean master,
                boolean source,
                boolean selected) {
            this(id, label, bypassed, master, source, selected, false);
        }
    }

    public CircuitPanelState {
        devices = List.copyOf(devices);
    }

    public static CircuitPanelState disconnected() {
        return new CircuitPanelState(false, true, false, false, false, false, "", "未装车", List.of());
    }

    public void write(RegistryFriendlyByteBuf buffer) {
        buffer.writeBoolean(connected);
        buffer.writeBoolean(latticeTraction);
        buffer.writeBoolean(master);
        buffer.writeBoolean(emergency);
        buffer.writeBoolean(hasSignalBand);
        buffer.writeBoolean(signalBandUp);
        buffer.writeUtf(signalBandHost, 64);
        buffer.writeUtf(status, 256);
        buffer.writeVarInt(devices.size());
        for (var device : devices) {
            buffer.writeUUID(device.id());
            buffer.writeUtf(device.label(), 128);
            buffer.writeBoolean(device.bypassed());
            buffer.writeBoolean(device.master());
            buffer.writeBoolean(device.source());
            buffer.writeBoolean(device.selected());
            buffer.writeBoolean(device.host());
        }
    }

    public static CircuitPanelState read(RegistryFriendlyByteBuf buffer) {
        boolean connected = buffer.readBoolean(), lattice = buffer.readBoolean();
        boolean master = buffer.readBoolean(), emergency = buffer.readBoolean();
        boolean hasSignalBand = buffer.readBoolean(), signalBandUp = buffer.readBoolean();
        String signalBandHost = buffer.readUtf(64);
        String status = buffer.readUtf(256);
        int size = buffer.readVarInt();
        if (size < 0 || size > 1024) throw new IllegalArgumentException("device count");
        var devices = new java.util.ArrayList<Device>(size);
        for (int i = 0; i < size; i++)
            devices.add(
                    new Device(
                            buffer.readUUID(),
                            buffer.readUtf(128),
                            buffer.readBoolean(),
                            buffer.readBoolean(),
                            buffer.readBoolean(),
                            buffer.readBoolean(),
                            buffer.readBoolean()));
        return new CircuitPanelState(
                connected,
                lattice,
                master,
                emergency,
                hasSignalBand,
                signalBandUp,
                signalBandHost,
                status,
                devices);
    }
}
