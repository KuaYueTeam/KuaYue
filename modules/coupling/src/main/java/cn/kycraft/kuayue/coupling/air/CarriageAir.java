package cn.kycraft.kuayue.coupling.air;

import static cn.kycraft.lattice.create.content.train.circuit.CircuitLines.*;

import cn.kycraft.kuayue.coupling.attachment.*;
import cn.kycraft.lattice.create.content.train.circuit.CircuitLines;
import cn.kycraft.lattice.create.content.train.device.*;
import cn.kycraft.lattice.create.content.train.security.CarriageEventBus;
import cn.kycraft.lattice.create.registration.train.CarriageSystemReg;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/** A section of both pipes lives on the CDS even if this car only passes the air through. */
public final class CarriageAir implements CarriageDeviceSystem {
    public static final CarriageSystemReg<CarriageAir> TYPE =
            CarriageSystemReg.create(ResourceLocation.parse("kuayue:air"), CarriageAir::new);

    public record Reading(
            double train,
            double main,
            double cylinder,
            double brake,
            boolean pumping,
            boolean emergency) {}

    public static final CarriageEventBus.Type<Reading> PRESSURES =
            new CarriageEventBus.Type<>(
                    ResourceLocation.parse("kuayue:air_reading"), Reading.class, true);
    private final CarriageEventBus.Port telemetry;
    private final CarriageDeviceManager car;
    private final CircuitLines lines;
    private final CarAir air = new CarAir();
    private CircuitLines.Provider brakeFeedback;
    private CarAir.Control demand;
    private CarriagePorts ports;
    private int mainPaths, brakePaths;
    private long sample = Long.MIN_VALUE;

    private CarriageAir(CarriageDeviceManager car) {
        this.car = car;
        telemetry =
                car.information()
                        .attach(
                                car.location(net.minecraft.core.BlockPos.ZERO),
                                java.util.UUID.nameUUIDFromBytes(
                                        (car.id() + "/air")
                                                .getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                                "空气管路");
        lines = car.circuit().lines();
        lines.provide(MAIN_PIPE, air::mainPipe);
        lines.provide(MAIN_RESERVOIR, air::mainTank);
        lines.provide(BRAKE_PIPE, air::trainPipe);
        lines.provide(EQUALIZING, air::equalizing);
        lines.provide(AUXILIARY, air::auxiliary);
        lines.provide(CYLINDER, air::cylinder);
        lines.provide(PIPE_EMERGENCY, () -> air.emergency() ? 1 : 0);
        lines.provide(COMPRESSOR_RUNNING, () -> air.pumping() ? 1 : 0);
    }

    private boolean nativePorts;

    @Override
    public void scan(net.minecraft.world.level.Level level) {
        if (level == null
                || level.isClientSide
                || !net.neoforged.fml.ModList.get().isLoaded("sable")) return;
        for (var carrier :
                cn.kycraft.lattice.create.compat.drive.ExternalTrainCarriers.carriers(
                        car.trainManager())) {
            if (carrier.carriage() != car.carriage() || carrier.level() != level) continue;
            var fittings =
                    carrier.blockEntities().stream()
                            .filter(FittingEntity.class::isInstance)
                            .map(FittingEntity.class::cast)
                            .toList();
            if (!nativePorts && fittings.isEmpty()) return;
            CarriagePorts.TYPE
                    .get(car)
                    .nativeFittings(fittings, carrier.origin(), carrier.forward());
            nativePorts = !fittings.isEmpty();
            return;
        }
    }

    @Override
    public void prepareActuation(long tick) {
        ports = car.getSystem(CarriagePorts.TYPE);
        mainPaths = brakePaths = 0;
        if (ports != null)
            for (var mount : ports.all()) {
                if (mount.port().line().valve()) mount.port().recordTransfer(0);
                if (mount.port().line().equals(TrainLine.BRAKE)) brakePaths++;
                if (mount.port().line().equals(TrainLine.RESERVOIR)) mainPaths++;
            }
        brakeFeedback = syncBrakeFeedback(lines, brakeFeedback, air);
        demand =
                new CarAir.Control(
                        lines.read(COMPRESSOR_ENABLE) > 0 ? lines.count(COMPRESSOR) : 0,
                        lines.read(BRAKE_ENABLE) > 0 && lines.read(DISTRIBUTOR) > 0,
                        lines.read(MASTER) > 0,
                        lines.read(MAIN_TARGET),
                        lines.read(PIPE_TARGET),
                        lines.read(TRAIN_BRAKE),
                        lines.read(INDEPENDENT_BRAKE),
                        lines.read(EMERGENCY) > 0);
        sample = tick;
    }

    static CircuitLines.Provider syncBrakeFeedback(
            CircuitLines lines, CircuitLines.Provider current, CarAir air) {
        boolean fitted = lines.driven(DISTRIBUTOR);
        if (fitted && current == null) return lines.provide(APPLIED_BRAKE, air::force);
        if (!fitted && current != null) {
            current.close();
            return null;
        }
        return current;
    }

    private CarAir.Chamber chamber(EndPort port) {
        if (port.line().equals(TrainLine.BRAKE)) return air.pipe;
        if (port.line().equals(TrainLine.RESERVOIR)) return air.main;
        return null;
    }

    private int branches(CarAir.Chamber chamber) {
        // Bound the total fraction leaving a pipe even with several duplicate fittings.
        return Math.max(1, ((chamber == air.pipe ? brakePaths : mainPaths) + 1) / 2);
    }

    @Override
    public void exchange(long tick) {
        if (sample != tick || ports == null || mainPaths + brakePaths == 0) return;
        for (var mount : ports.all()) {
            var end = mount.port();
            var local = chamber(end);
            if (local == null || !end.open()) continue;
            var next = car.neighbour(mount.leading());
            var peer = next == null ? null : next.getSystem(TYPE);
            if (peer != null && peer.sample != tick) continue;
            var mate = peer == null || peer.ports == null ? null : peer.ports.mateOf(mount);
            if (mate == null) end.recordTransfer(local.vent(branches(local)));
            else if (end.passes(mate.port())) {
                var other = peer.chamber(mate.port());
                if (other != null)
                    end.recordTransfer(
                            local.connect(other, Math.max(branches(local), peer.branches(other))));
            }
        }
    }

    @Override
    public void actuate(long tick) {
        if (sample == tick) {
            air.tick(demand);
            if (tick % 10 == 0)
                telemetry.emit(
                        PRESSURES,
                        new Reading(
                                air.trainPipe(),
                                air.mainPipe(),
                                air.cylinder(),
                                air.force(),
                                air.pumping(),
                                air.emergency()),
                        tick);
        }
        sample = Long.MIN_VALUE;
    }

    @Override
    public void rerouted() {
        telemetry.relocate(car.location(net.minecraft.core.BlockPos.ZERO));
    }

    @Override
    public void suspended() {
        if (ports != null) for (var mount : ports.all()) mount.port().recordTransfer(0);
        ports = null;
        sample = Long.MIN_VALUE;
    }

    @Override
    public void saveCarriage(CompoundTag data) {
        air.write(data);
    }

    @Override
    public void loadCarriage(CompoundTag data) {
        air.read(data);
    }
}
