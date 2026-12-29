package cn.kycraft.kuayue.coupling.attachment;

import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.lattice.create.interaction.CarriagePartPicker;

import com.simibubi.create.content.trains.entity.*;

import net.minecraft.core.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;

import java.util.UUID;

/**
 * A mounted socket or one of two facing halves of a stationary fitting.
 * A ray hitting an air cock sets {@code valveHandle}. A hanging hose below it selects the
 * connection point. Coordinates are local to the carriage, or world coordinates for a fixed fitting.
 */
public record SocketHit(
        Level level,
        CarriageContraptionEntity entity,
        CarriagePorts.Mount fitting,
        Direction assembly,
        int index,
        boolean valveHandle) {

    /** Resolves an endpoint by its address, with no aimed valve handle. */
    public SocketHit(Level level, CarriageContraptionEntity entity, CarriagePorts.Mount fitting,
            Direction assembly, int index) {
        this(level, entity, fitting, assembly, index, false);
    }

    // An unconnected hose hangs below the cock. Only its free end starts a connection.
    private SocketHit aimedAt(Vec3 local) {
        boolean handle = port().line().valve() && local.y >= fitting.outlet(assembly).y - .118;
        return new SocketHit(level, entity, fitting, assembly, index, handle);
    }

    public static SocketHit pick(Player player, float partial) {
        var hit =
                CarriagePartPicker.<CarriagePorts.Mount>pick(
                        player,
                        partial,
                        (entity, cc, ray) -> {
                            var car = entity.getCarriage();
                            if (car == null || car.train == null) return;
                            var system = CouplingDeviceSystem.get(car.train);
                            int i = car.train.carriages.indexOf(car);
                            if (system == null || i < 0 || i >= system.getCarriages().size())
                                return;
                            var axis = cc.getAssemblyDirection();
                            for (var mount : system.getCarriages().get(i).ports.all()) {
                                if (mount.port().line().mechanical()) continue;
                                var out = mount.outward(axis);
                                var anchor =
                                        mount.socket() == null
                                                ? mount.pos().getCenter().relative(out, -.5)
                                                : mount.socket().anchor(mount.pos(), out);
                                if (ray.origin()
                                                .subtract(anchor)
                                                .dot(Vec3.atLowerCornerOf(out.getNormal()))
                                        < -.015) continue;
                                var outlet = mount.outlet(axis);
                                ray.box(
                                        mount.pos(),
                                        mount,
                                        new AABB(anchor, outlet)
                                                .inflate(
                                                        mount.port().line().valve() ? .118 : .145));
                                if (mount.port().line().valve() && mount.port().mate() == null) {
                                    // The lower part of the free hose curves sideways beneath the
                                    // tap.
                                    var elbow = outlet.relative(out, .10).add(0, -.30, 0);
                                    var tip =
                                            elbow.relative(out.getClockWise(), .19).add(0, -.25, 0);
                                    ray.box(
                                            mount.pos(),
                                            mount,
                                            new AABB(outlet, elbow).inflate(.069));
                                    ray.box(mount.pos(), mount, new AABB(elbow, tip).inflate(.069));
                                }
                            }
                        });
        if (hit == null) return null;
        var socket = moving(hit.entity(), hit.part());
        return socket == null ? null : socket.aimedAt(hit.local());
    }

    private static SocketHit moving(CarriageContraptionEntity entity, CarriagePorts.Mount fitting) {
        var car = entity.getCarriage();
        if (car == null
                || car.train == null
                || !(entity.getContraption() instanceof CarriageContraption cc)
                || cc.isHiddenInPortal(fitting.pos())
                || entity.isRemoved()) return null;
        int i = car.train.carriages.indexOf(car);
        return i < 0
                ? null
                : new SocketHit(entity.level(), entity, fitting, cc.getAssemblyDirection(), i);
    }

    /** Distinguishes the valve body from a dangling hose on a stationary car. */
    public static SocketHit fixed(Level level, BlockPos pos, Direction out, Vec3 point) {
        var socket = fixed(level, pos, out);
        return socket == null ? null : socket.aimedAt(point);
    }

    public static SocketHit fixed(Level level, BlockPos pos, Direction out) {
        if (!(level.getBlockEntity(pos) instanceof FittingEntity be)) return null;
        var port = be.port(out);
        return port == null || port.line().mechanical()
                ? null
                : new SocketHit(
                        level,
                        null,
                        new CarriagePorts.Mount(pos.immutable(), false, port),
                        out,
                        -1);
    }

    public static SocketHit find(Level level, int entityId, BlockPos pos, UUID id) {
        if (entityId == -1) {
            if (!level.hasChunkAt(pos) || !(level.getBlockEntity(pos) instanceof FittingEntity be))
                return null;
            var dir = be.getBlockState().getValue(EndFittingBlock.FACING);
            for (var out : new Direction[] {dir, dir.getOpposite()}) {
                var port = be.port(out);
                if (port != null && port.id().equals(id)) return fixed(level, pos, out);
            }
        } else if (level.getEntity(entityId) instanceof CarriageContraptionEntity car) {
            var carriage = car.getCarriage();
            if (carriage == null || carriage.train == null) return null;
            var sys = CouplingDeviceSystem.get(carriage.train);
            int i = carriage.train.carriages.indexOf(carriage);
            if (sys == null || i < 0 || i >= sys.getCarriages().size()) return null;
            for (var f : sys.getCarriages().get(i).ports.all())
                if (f.pos().equals(pos) && f.port().id().equals(id)) return moving(car, f);
        }
        return null;
    }

    public int entityId() {
        return entity == null ? -1 : entity.getId();
    }

    public EndPort port() {
        return fitting.port();
    }

    public Vec3 outlet(float partial) {
        var point = fitting.outlet(assembly);
        return entity == null ? point : entity.toGlobalVector(point, partial);
    }

    public UUID trainId() {
        return entity == null ? null : entity.getCarriage().train.id;
    }

    public boolean canUse(ServerPlayer player) {
        return player.isAlive()
                && !player.isSpectator()
                && level == player.level()
                && player.getEyePosition().distanceTo(outlet(1))
                        <= player.blockInteractionRange() + 1;
    }

    public boolean fits(SocketHit other) {
        if (other == null
                || level != other.level()
                || port().id().equals(other.port().id())
                || port().mate() != null
                || other.port().mate() != null
                || !port().line().fits(other.port().line())) return false;
        if (entity == null)
            return other.entity == null
                    && fitting.pos().equals(other.fitting.pos())
                    && assembly.getOpposite() == other.assembly;
        return other.entity != null
                && trainId().equals(other.trainId())
                && fitting.leading() != other.fitting.leading()
                && index + (fitting.leading() ? -1 : 1) == other.index
                && outlet(1).distanceToSqr(other.outlet(1)) <= 2.25 * 2.25;
    }

    public SocketHit peer() {
        if (entity == null) return fixed(level, fitting.pos(), assembly.getOpposite());
        var car = entity.getCarriage();
        if (car == null || car.train == null || port().mate() == null) return null;
        var system = CouplingDeviceSystem.get(car.train);
        int next = index + (fitting.leading() ? -1 : 1);
        if (system == null
                || next < 0
                || next >= system.getCarriages().size()
                || next >= car.train.carriages.size()) return null;
        var mate = system.getCarriages().get(next).ports.mateOf(fitting);
        var remote = car.train.carriages.get(next).anyAvailableEntity();
        return mate == null || remote == null || remote.level() != level
                ? null
                : moving(remote, mate);
    }

    public EndPort mate() {
        var other = peer();
        return other == null ? null : other.port();
    }

    void changed() {
        if (entity == null) {
            if (level.getBlockEntity(fitting.pos()) instanceof FittingEntity be) be.portsChanged();
        } else {
            PortInteraction.update(entity, fitting);
            var system = CouplingDeviceSystem.get(entity.getCarriage().train);
            if (system != null) system.portsChanged();
        }
    }

    /** Applies the requested use or detach gesture only to the port hit by the server's own ray. */
    public static void use(Player player, UUID requested, boolean detach) {
        if (requested == null
                || !(player instanceof ServerPlayer serverPlayer)
                || !serverPlayer.isAlive()
                || serverPlayer.isSpectator()
                || !PortInteraction.accepts(serverPlayer.getMainHandItem())) {
            return;
        }
        var aimed = pick(serverPlayer, 1);
        if (aimed != null && aimed.port().id().equals(requested))
            PortInteraction.operate(serverPlayer, aimed, detach);
    }
}
