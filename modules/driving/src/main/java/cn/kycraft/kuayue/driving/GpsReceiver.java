package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.create.compat.drive.ActualTrainSpeed;
import cn.kycraft.lattice.create.compat.drive.ReferenceRailContact;
import cn.kycraft.lattice.create.content.train.security.CarriageEventBus;
import cn.kycraft.lattice.create.content.train.security.TrainInputEvents.CabReference;
import cn.kycraft.lattice.create.content.train.security.TrainInputEvents.MotionFrame;
import cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.UUID;

/** Creative GPS unit on the carriage CAN bus. The receiver exports coordinates only. */
final class GpsReceiver implements DeviceRuntime {
    record Fix(String dimension, Vec3 point) {}

    /** Each end can be independently outside, in a tunnel, or on a different carriage. */
    record Reading(MotionFrame frame, Fix forward, Fix reverse) {
        Fix at(CabReference reference, UUID carriage) {
            if (reference == null || !frame.equals(reference.frame())
                    || !carriage.equals(reference.leadingCarriageId())) return null;
            return reference.direction() > 0 ? forward : reverse;
        }
    }

    static final CarriageEventBus.Type<Reading> POSITION = new CarriageEventBus.Type<>(
            ResourceLocation.parse("kuayue:can/gps2000"), Reading.class, false);

    private final UUID id;
    private Context context;
    private TrainSecuritySystem.DeviceConnection port;
    private Status status = Status.offline();

    GpsReceiver(UUID id) {
        this.id = id;
    }

    @Override
    public void connect(Context next) {
        context = next;
        if (port != null && port.active() && port.location().sameRouting(next.location())) return;
        if (port != null) port.close();
        port = next.manager().security().register(next.location(), id,
                TrainSecuritySystem.Capability.endpoint("GPS2000"));
    }

    @Override
    public void refresh(Context next) {
        connect(next);
    }

    @Override
    public void updateInputs(long tick) {
        var train = context.manager().getTrain();
        var location = context.location();
        var circuit = context.manager().circuit();
        var backend = SignalCollector.carrier(train).name();
        var motion = ActualTrainSpeed.input(train, location, backend, circuit.selectedCab(location),
                circuit.cabPlacements(location)).orElse(null);
        status = new Status(Lamp.OFF, "未定位", Long.MIN_VALUE);
        if (motion == null || motion.frame() == null) return;
        var frame = motion.frame();
        var forward = ReferenceRailContact.find(train, location, backend, frame, true);
        var reverse = ReferenceRailContact.find(train, location, backend, frame, false);
        var reading = new Reading(frame, forward.map(GpsReceiver::locate).orElse(null),
                reverse.map(GpsReceiver::locate).orElse(null));
        if (reading.forward() != null || reading.reverse() != null)
            status = new Status(Lamp.ACTIVE, "卫星定位有效", tick);
        port.emit(POSITION, reading, tick);
    }

    private static Fix locate(ReferenceRailContact contact) {
        var point = contact.point();
        var edge = point.edge;
        if (edge.isInterDimensional() || !(edge.getLength() > 0)) return null;
        var dimension = edge.node1.getLocation().dimension;
        var server = ServerLifecycleHooks.getCurrentServer();
        var level = server == null ? null : server.getLevel(dimension);
        if (level == null || !level.dimensionType().hasSkyLight() || level.dimensionType().hasCeiling())
            return null;
        // Use the surveyed rail centre, without Create's visual bogie offset or vertical smoothing.
        var xyz = edge.getPosition(null, point.position / edge.getLength());
        var sky = BlockPos.containing(xyz).above();
        if (!level.hasChunkAt(sky) || !level.canSeeSky(sky)) return null;
        return new Fix(dimension.location().toString(), xyz);
    }

    @Override
    public Status status() {
        return status;
    }

    @Override
    public void close() {
        if (port != null) port.close();
        port = null;
        context = null;
        status = Status.offline();
    }
}
