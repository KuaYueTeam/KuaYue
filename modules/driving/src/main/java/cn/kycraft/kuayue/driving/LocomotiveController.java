package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem;
import cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.CabConnection;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** One physical controller per carriage. TCS still arbitrates between coupled locomotives. */
final class LocomotiveController implements DeviceRuntime {
    final CabPresentation.Desk desk = new CabPresentation.Desk();
    private final Map<UUID, CabConnection> ports = new HashMap<>();
    private Context context;

    @Override public void connect(Context context) {
        this.context = context;
    }

    @Override public void refresh(Context context) {
        this.context = context;
    }

    @Override public void updateInputs(long tick) {
        if (context == null) return;
        try {
            var car = context.manager();
            var desks = car.getSystem(CabModule.DEVICE);
            if (desks == null) {
                disconnectDesks();
                return;
            }
            var circuit = car.circuit();
            ports.entrySet().removeIf(entry -> {
                if (desks.state(entry.getKey()) != null && entry.getValue().active()) return false;
                entry.getValue().close();
                return true;
            });

            // Sample both ends after the carriage scan. Never replay handle movements as commands.
            UUID source = null;
            boolean conflict = false;
            int index = 0;
            for (var mount : desks.desks()) {
                var id = mount.id();
                attach(circuit, mount, ++index);
                if (!desks.state(id).keyed()) continue;
                if (source != null) conflict = true;
                source = id;
            }
            if (source == null || conflict) {
                // A bypassed cab can still be selected. Leave third-party selections alone.
                if (!ports.isEmpty() && circuit.devices(context.location()).stream()
                        .anyMatch(device -> device.selected() && ports.containsKey(device.id())))
                    circuit.releaseCab(context.location());
                return;
            }
            var output = ports.get(source);
            output.submit(desks.state(source).input());
            circuit.selectCab(context.location(), source);
        } catch (RuntimeException failure) {
            // A failed controller must not leave its last demand connected.
            disconnectDesks();
            throw failure;
        }
    }

    private void attach(TrainCircuitSystem circuit, MountedCabDevices.Mounted mount, int index) {
        var port = ports.get(mount.id());
        if (port == null || !port.location().position().equals(mount.localPos())) {
            // Register before closing so a moved desk keeps its identity and bypass state.
            var replacement = circuit.registerCab(context.manager().location(mount.localPos()),
                    mount.id(), "驾驶台 " + index);
            ports.put(mount.id(), replacement);
            if (port != null) port.close();
            port = replacement;
        }
        // The block faces its driver. The driving direction is opposite.
        port.placement(mount.state().getValue(CabBlock.FACING).getOpposite());
    }

    private void disconnectDesks() {
        ports.values().forEach(CabConnection::close);
        ports.clear();
    }

    @Override public void close() {
        disconnectDesks();
        context = null;
    }

    @Override public Status status() {
        return context == null ? Status.offline()
                : new Status(Lamp.READY, "机车控制器", Long.MIN_VALUE);
    }
}
