package cn.kycraft.kuayue.coupling.diagnostics;

import static cn.kycraft.lattice.create.content.train.circuit.CircuitLines.*;

import cn.kycraft.kuayue.coupling.air.CarriageAir;
import cn.kycraft.kuayue.coupling.attachment.*;
import cn.kycraft.lattice.create.content.train.circuit.*;
import cn.kycraft.lattice.create.content.train.device.CarriageDeviceManager;
import cn.kycraft.lattice.create.content.train.security.*;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

import java.util.*;
import java.util.function.*;

/**
 * Registration of a vehicle bus, its physical line (if any) and its read-only inspector. Component
 * factories are installed during client setup. No client classes on the server.
 */
public final class VehicleBus {
    public record Terminal(
            UUID id,
            BlockPos pos,
            boolean front,
            boolean open,
            boolean exposed,
            boolean linked,
            boolean passes,
            ResourceLocation peer,
            EndPort.Flow flow) {
        /** The front is on the left. Positive is rightward on the diagram. */
        public int arrowDirection() {
            return switch (flow) {
                case STILL -> 0;
                case IN -> front ? 1 : -1;
                case OUT -> front ? -1 : 1;
            };
        }
    }

    public record Device(UUID id, String label, String state) {}

    public record Reading(String key, double value, int drivers) {}

    public record Sample(
            ResourceLocation id, List<Terminal> ends, List<Device> devices, List<Reading> values) {
        public Sample {
            ends = List.copyOf(ends);
            devices = List.copyOf(devices);
            values = List.copyOf(values);
        }

        public double value(String key) {
            for (var v : values) if (v.key.equals(key)) return v.value;
            return Double.NaN;
        }
    }

    public static final class Builder {
        private final Map<UUID, Device> devices = new LinkedHashMap<>();
        private final List<Reading> values = new ArrayList<>();

        public void device(UUID id, String label, String state) {
            devices.put(id, new Device(id, label, state));
        }

        public void value(String key, double value, int providers) {
            values.add(new Reading(key, value, providers));
        }
    }

    private static final Map<ResourceLocation, VehicleBus> TYPES = new LinkedHashMap<>();
    public static final VehicleBus TCS =
            register(
                    TrainCircuitSystem.TYPE.id(),
                    "TCS",
                    "控制电路",
                    TrainLine.CONTROL,
                    VehicleBus::circuit);
    public static final VehicleBus TSS =
            register(TrainSecuritySystem.TYPE.id(), "TSS", "安全监控", null, VehicleBus::security)
                    .events(car -> car.security().localEvents());
    public static final VehicleBus TIS =
            register(
                            ResourceLocation.parse("lattice:train_information"),
                            "TIS",
                            "车辆信息",
                            TrainLine.INFORMATION,
                            null)
                    .events(CarriageDeviceManager::information);
    public static final VehicleBus BRAKE =
            register(
                    TrainLine.BRAKE.id(),
                    "BP",
                    "列车管",
                    TrainLine.BRAKE,
                    (car, b) -> air(car, b, true));
    public static final VehicleBus MAIN =
            register(
                    TrainLine.RESERVOIR.id(),
                    "MR",
                    "总风管",
                    TrainLine.RESERVOIR,
                    (car, b) -> air(car, b, false));
    public static final VehicleBus POWER =
            register(TrainLine.POWER.id(), "PWR", "列车供电", TrainLine.POWER, null);
    public static final VehicleBus HOOK =
            register(TrainLine.COUPLER.id(), "MC", "机械车钩", TrainLine.COUPLER, null);

    public final ResourceLocation id;
    public final String code, name;
    public final TrainLine line;
    private final BiConsumer<CarriageDeviceManager, Builder> reader;
    private Function<CarriageDeviceManager, CarriageEventBus> events;
    private BiFunction<VehicleMonitor, VehicleBus, UIElement> component;

    private VehicleBus(
            ResourceLocation id,
            String code,
            String name,
            TrainLine line,
            BiConsumer<CarriageDeviceManager, Builder> reader) {
        this.id = Objects.requireNonNull(id);
        this.name = name;
        this.code = code;
        this.line = line;
        this.reader = reader;
    }

    public static synchronized VehicleBus register(
            ResourceLocation id,
            String code,
            String name,
            TrainLine line,
            BiConsumer<CarriageDeviceManager, Builder> reader) {
        var type = new VehicleBus(id, code, name, line, reader);
        if (TYPES.putIfAbsent(id, type) != null)
            throw new IllegalArgumentException("Duplicate vehicle bus " + id);
        return type;
    }

    public VehicleBus events(Function<CarriageDeviceManager, CarriageEventBus> source) {
        events = source;
        return this;
    }

    public VehicleBus preview(BiFunction<VehicleMonitor, VehicleBus, UIElement> factory) {
        component = Objects.requireNonNull(factory);
        return this;
    }

    public UIElement createPreview(VehicleMonitor menu) {
        return component == null ? null : component.apply(menu, this);
    }

    public static Collection<VehicleBus> types() {
        // Physical lines supplied by addons also get a terminal-only view by default.
        for (var line : TrainLine.types()) {
            if (!TYPES.containsKey(line.id())
                    && TYPES.values().stream().noneMatch(t -> line.equals(t.line)))
                register(line.id(), "EXT", line.id().getPath(), line, null);
        }
        return Collections.unmodifiableCollection(TYPES.values());
    }

    public CarriageEventBus eventBus(CarriageDeviceManager car) {
        return events == null ? null : events.apply(car);
    }

    /** Null means this type has no instance on the inspected carriage. */
    public Sample sample(CarriageDeviceManager car) {
        var b = new Builder();
        var ends = new ArrayList<Terminal>();
        var mounts = car.getSystem(CarriagePorts.TYPE);
        if (line != null && mounts != null)
            for (var mount : mounts.all()) {
                var p = mount.port();
                if (!line.equals(p.line())) continue;
                var next = car.neighbour(mount.leading());
                var other = next == null ? null : next.getSystem(CarriagePorts.TYPE);
                var mate = other == null ? null : other.mateOf(mount);
                boolean passes = mate != null && p.passes(mate.port());
                ends.add(
                        new Terminal(
                                p.id(),
                                mount.pos(),
                                mount.leading(),
                                p.open(),
                                p.exposed(),
                                p.mate() != null,
                                passes,
                                mate == null ? null : mate.port().line().id(),
                                p.open() && (mate == null || passes)
                                        ? p.flow()
                                        : EndPort.Flow.STILL));
            }
        ends.sort(Comparator.comparing(Terminal::front).reversed().thenComparing(Terminal::pos));
        var stream = eventBus(car);
        if (stream != null)
            for (var endpoint : stream.endpoints())
                b.device(
                        endpoint.id(),
                        endpoint.name().isBlank() ? "设备" : endpoint.name(),
                        endpoint.position().toShortString());
        if (reader != null) reader.accept(car, b);
        if (stream == null && ends.isEmpty() && b.values.isEmpty() && b.devices.isEmpty())
            return null;
        return new Sample(id, ends, List.copyOf(b.devices.values()), b.values);
    }

    private static void security(CarriageDeviceManager car, Builder b) {
        for (var p : car.security().providers())
            b.device(p.id(), p.label(), p.bypassed() ? "旁路" : p.selected() ? "选用" : "备用");
    }

    private static void circuit(CarriageDeviceManager car, Builder b) {
        for (var device : car.circuit().devices()) {
            b.device(
                    device.id(),
                    device.label(),
                    !device.connected()
                            ? "离线"
                            : device.bypassed() ? "旁路" : device.selected() ? "主控" : "在线");
        }
        var lines = car.circuit().lines();
        for (var line : lines.contacts()) {
            for (var src : lines.sources(line)) b.device(src.id(), src.name(), "已接入");
            b.value(line.name(), lines.read(line), lines.providerCount(line));
        }
    }

    private static void air(CarriageDeviceManager car, Builder b, boolean brake) {
        if (car.getSystem(CarriageAir.TYPE) == null) return;
        var lines = car.circuit().lines();
        for (var machine : List.of(COMPRESSOR, DISTRIBUTOR)) {
            if (brake && machine == COMPRESSOR) continue;
            for (var src : lines.sources(machine))
                b.device(src.id(), src.name(), machine == COMPRESSOR ? "供风" : "制动");
        }
        for (var line :
                List.of(
                        BRAKE_PIPE,
                        MAIN_PIPE,
                        EQUALIZING,
                        AUXILIARY,
                        CYLINDER,
                        MAIN_RESERVOIR,
                        PIPE_TARGET,
                        MAIN_TARGET,
                        PIPE_EMERGENCY,
                        COMPRESSOR_RUNNING,
                        APPLIED_BRAKE,
                        DISTRIBUTOR,
                        COMPRESSOR))
            b.value(line.name(), lines.read(line), lines.providerCount(line));
        if (car.equipment() != null && !car.equipment().axles().isEmpty()) {
            double rating =
                    car.equipment().axles().stream().mapToDouble(a -> a.brakeNewtons()).sum();
            b.value("brake_kn", rating * car.circuit().carriageBrake(car.id()) / 1000, 1);
        }
    }
}
