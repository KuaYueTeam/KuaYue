package cn.kycraft.kuayue.coupling.attachment;

import cn.kycraft.lattice.create.content.train.device.CarriageDeviceSystem;
import cn.kycraft.lattice.create.registration.train.CarriageSystemReg;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.UnaryOperator;

/** Stored with carriage data so that reversing or moving a carriage also moves its valves. */
public final class CarriagePorts implements CarriageDeviceSystem {
    public static final CarriageSystemReg<CarriagePorts> TYPE =
            CarriageSystemReg.create(
                    ResourceLocation.parse("kuayue:carriage_ports"), cds -> new CarriagePorts());

    @Override
    public void loadCarriage(CompoundTag data) {
        read(data);
    }

    @Override
    public void saveCarriage(CompoundTag data) {
        write(data);
    }

    public void replaceFrom(CarriagePorts snapshot) {
        if (snapshot == this) return;
        ports.clear();
        ports.putAll(snapshot.ports);
        nativeKeys.clear();
        nativeKeys.addAll(snapshot.nativeKeys);
    }

    public record Mount(BlockPos pos, boolean leading, EndPort port, EndLayout.Socket socket) {
        public Mount(BlockPos pos, boolean leading, EndPort port) {
            this(pos, leading, port, null);
        }

        public Direction outward(Direction assembly) {
            return leading ? assembly.getOpposite() : assembly;
        }

        public double overhang(Direction assembly, int bogeySpacing) {
            var pivot = BlockPos.ZERO.relative(assembly, leading ? 0 : bogeySpacing).getCenter();
            return outlet(assembly)
                    .subtract(pivot)
                    .dot(Vec3.atLowerCornerOf(outward(assembly).getNormal()));
        }

        public Vec3 outlet(Direction assembly) {
            var direction = outward(assembly);
            var origin =
                    socket == null
                            ? pos.getCenter()
                            : socket.origin(pos, direction).add(.5, .5, .5);
            if (port.line().mechanical())
                return socket == null ? origin : socket.anchor(pos, direction);
            return port.line().valve()
                    ? origin.relative(direction, -4.6 / 16).add(0, -.9 / 16, 0)
                    : origin.relative(direction, -3.875 / 16).add(0, .6 / 16, 0);
        }
    }

    private record Key(BlockPos pos, String slot) {}

    private final Map<Key, Mount> ports = new LinkedHashMap<>();

    public Collection<Mount> all() {
        return Collections.unmodifiableCollection(ports.values());
    }

    /** Only for standalone fittings. Integrated components must be addressed by socket. */
    public Mount at(BlockPos pos) {
        return at(pos, "");
    }

    public Mount at(BlockPos pos, String socket) {
        return ports.get(new Key(pos, socket));
    }

    public void install(BlockPos pos, boolean leading, EndPort port) {
        install(pos, leading, port, null);
    }

    private void install(BlockPos pos, boolean leading, EndPort port, EndLayout.Socket socket) {
        var key = new Key(pos.immutable(), socket == null ? "" : socket.key());
        ports.put(key, new Mount(key.pos, leading, port, socket));
    }

    /** Re-indexing a live car must not recreate its valves or forget its peer. */
    public void installSockets(
            BlockPos pos,
            boolean leading,
            EndLayout layout,
            CarriagePorts previous,
            boolean includeHook) {
        for (var socket : layout.sockets()) {
            if (!includeHook && socket.line().mechanical()) continue;
            var old = previous == null ? null : previous.at(pos, socket.key());
            var port =
                    old != null && old.port.line().equals(socket.line())
                            ? old.port
                            : new EndPort(socket.line());
            install(pos, leading, port, socket);
        }
    }

    /**
     * A native body keeps its block entities. Use their live valves, never a deserialized copy.
     * Reconcile only the standalone mounts we installed, leaving built-in sockets untouched.
     */
    private final Set<Key> nativeKeys = new HashSet<>();

    void installNativeSlot(BlockPos pos, String slot, boolean leading, EndPort port) {
        var key = new Key(pos.immutable(), slot);
        nativeKeys.add(key);
        ports.put(key, new Mount(key.pos, leading, port));
    }

    public void nativeFittings(
            Collection<FittingEntity> fittings, BlockPos origin, Optional<Vec3> forward) {
        nativeKeys.forEach(ports::remove);
        nativeKeys.clear();
        for (var fitting : fittings) {
            var pos = fitting.getBlockPos().subtract(origin);
            var facing = fitting.getBlockState().getValue(EndFittingBlock.FACING);
            for (var out : List.of(facing, facing.getOpposite())) {
                var port = fitting.port(out);
                if (port == null) continue;
                // On a non-rail body without an axle the local negative axis is the reference end.
                double sign =
                        forward.map(v -> v.dot(Vec3.atLowerCornerOf(out.getNormal()))).orElse(0d);
                boolean leading =
                        Math.abs(sign) < 1e-6
                                ? out.getAxisDirection() == Direction.AxisDirection.NEGATIVE
                                : sign > 0;
                installNativeSlot(pos, out == facing ? "" : "other", leading, port);
            }
        }
    }

    public void reverse(UnaryOperator<BlockPos> transform) {
        var oldEntries = List.copyOf(ports.entrySet());
        var oldNative = Set.copyOf(nativeKeys);
        ports.clear();
        nativeKeys.clear();
        for (var entry : oldEntries) {
            var oldKey = entry.getKey();
            var unit = entry.getValue();
            var nextPos = transform.apply(unit.pos).immutable();
            var nextKey = new Key(nextPos, oldKey.slot());
            ports.put(nextKey, new Mount(nextPos, !unit.leading, unit.port, unit.socket));
            if (oldNative.contains(oldKey)) nativeKeys.add(nextKey);
        }
    }

    public void disconnect(boolean leading) {
        for (var unit : ports.values()) if (unit.leading == leading) unit.port.detach();
    }

    public Mount mateOf(Mount local) {
        if (local.port.mate() == null) return null;
        for (var other : ports.values()) {
            if (local.leading != other.leading && local.port.coupled(other.port)) return other;
        }
        return null;
    }

    public Mount mechanical(boolean leading) {
        for (var mount : ports.values()) {
            if (mount.leading == leading && mount.port.line().mechanical()) return mount;
        }
        return null;
    }

    /** The existing coupling system owns mechanical adjacency. No implicit jumper connections. */
    public void joinMechanical(CarriagePorts next) {
        var a = mechanical(false);
        var b = next.mechanical(true);
        if (a != null
                && b != null
                && a.port.line().equals(b.port.line())
                && !a.port.id().equals(b.port.id())
                && !a.port.coupled(b.port)) a.port.toggle(b.port);
    }

    /** Returns whether this carriage has at least one mounted fitting for {@code line}. */
    public boolean hasLine(TrainLine line) {
        if (line == null) return false;
        for (var mount : ports.values()) {
            if (line.equals(mount.port.line())) return true;
        }
        return false;
    }

    /** Returns whether this carriage has at least one open/exposed mounted fitting for {@code line}. */
    public boolean hasOpenLine(TrainLine line) {
        if (line == null) return false;
        for (var mount : ports.values()) {
            if (line.equals(mount.port.line()) && mount.port.open()) return true;
        }
        return false;
    }

    public boolean passesTo(CarriagePorts next, TrainLine line) {
        for (var local : ports.values()) {
            if (local.leading || !line.equals(local.port.line())) continue;
            for (var remote : next.ports.values())
                if (remote.leading
                        && line.equals(remote.port.line())
                        && local.port.passes(remote.port)) return true;
        }
        return false;
    }

    /**
     * Checks reachability along {@code line} between carriage indices {@code start} and {@code end}.
     *
     * <p>Same-carriage same-line queries ({@code start == end}) are reflexively {@code true}
     * (zero hops) even when the carriage has no external end fittings installed. Use
     * {@link #hasLine(TrainLine)} to test whether end fittings are physically installed.
     */
    public static boolean reachable(List<CarriagePorts> cars, int start, int end, TrainLine line) {
        return reachable(cars, start, line, end, line);
    }

    private record Pipe(int car, TrainLine line) {}

    /**
     * Follow the actual hoses in either direction. A cross-connection may join the two pipes of a
     * car via a neighbour, even when the source and destination are the same car.
     *
     * <p><b>Same-carriage semantics:</b>
     * <ul>
     *   <li>When {@code start == end} and {@code source.equals(destination)}, this method returns
     *       {@code true} reflexively (zero hops), independent of whether external end fittings are
     *       mounted on the carriage. Use {@link #hasLine(TrainLine)} to query physical installation.</li>
     *   <li>When {@code start == end} and {@code !source.equals(destination)}, this returns
     *       {@code true} only if {@code source} and {@code destination} are valve lines joined by an
     *       actual cross-connected hose path through neighbouring carriages.</li>
     * </ul>
     */
    public static boolean reachable(
            List<CarriagePorts> cars, int start, TrainLine source, int end, TrainLine destination) {
        Objects.checkIndex(start, cars.size());
        Objects.checkIndex(end, cars.size());
        if (!source.valve() || !destination.valve()) {
            if (!source.equals(destination)) return false;
            for (int i = Math.min(start, end); i < Math.max(start, end); i++)
                if (!cars.get(i).passesTo(cars.get(i + 1), source)) return false;
            return true;
        }
        var seen = new HashSet<Pipe>();
        var pending = new ArrayDeque<Pipe>();
        pending.add(new Pipe(start, source));
        while (!pending.isEmpty()) {
            var here = pending.remove();
            if (!seen.add(here)) continue;
            if (here.car == end && here.line.equals(destination)) return true;
            for (var mount : cars.get(here.car).ports.values()) {
                if (!here.line.equals(mount.port.line())
                        || !mount.port.open()
                        || mount.port.mate() == null) continue;
                int next = here.car + (mount.leading ? -1 : 1);
                if (next < 0 || next >= cars.size()) continue;
                for (var peer : cars.get(next).ports.values()) {
                    if (mount.leading != peer.leading && mount.port.passes(peer.port))
                        pending.add(new Pipe(next, peer.port.line()));
                }
            }
        }
        return false;
    }

    public void write(CompoundTag tag) {
        var items = new ListTag();
        // Native valves are persisted by their fitting block entities in the moving plot.
        for (var entry : ports.entrySet()) {
            if (nativeKeys.contains(entry.getKey())) continue;
            var unit = entry.getValue();
            var item = unit.port.save();
            item.putLong("Pos", unit.pos.asLong());
            item.putBoolean("Leading", unit.leading);
            if (unit.socket != null) item.putString("Socket", unit.socket.key());
            items.add(item);
        }
        tag.put("EndPorts", items);
    }

    public void read(CompoundTag tag) {
        nativeKeys.clear();
        ports.clear();
        for (var value : tag.getList("EndPorts", Tag.TAG_COMPOUND)) {
            var item = (CompoundTag) value;
            EndPort port = EndPort.read(item);
            if (port == null) continue;
            EndLayout.Socket socket = null;
            if (item.contains("Socket")) {
                socket = EndLayout.socket(item.getString("Socket"));
                if (socket == null || !socket.line().equals(port.line())) continue;
            }
            install(BlockPos.of(item.getLong("Pos")), item.getBoolean("Leading"), port, socket);
        }
    }
}
