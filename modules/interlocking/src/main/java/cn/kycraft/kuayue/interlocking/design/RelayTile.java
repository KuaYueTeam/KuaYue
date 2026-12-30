package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.storage.RailwayNbt;

import static cn.kycraft.kuayue.interlocking.design.RelayPlan.PER_BLOCK;
import static cn.kycraft.kuayue.interlocking.design.RelayPlant.*;

import cn.kycraft.kuayue.interlocking.plan.Td5Layout;


import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;

/** Client display cache for one block. The persisted state belongs to RelayWorld. */
final class RelayTile extends BlockEntity {
    // Geometry belongs to this installed board. Only matching elements are polled on later frames.
    private final DeskTile desk = new DeskTile();

    static final class DeskTile {
        private Td5Layout board;
        private Face layout;
        private final List<String> caps = new ArrayList<>();
        private final List<String> strips = new ArrayList<>();

        Face update(RelayPlant p, Unit u, int x, int y) {
            var installed = p.plan.panels.get(u.number());
            if (installed != board || layout == null || layout.x != x || layout.y != y
                    || !layout.name.equals(u.label())) {
                board = installed;
                caps.clear();
                strips.clear();
                layout = make(p, u, x, y, this);
                return layout;
            }
            var lights = p.lights(u);
            var nextCaps = new ArrayList<Cap>(caps.size());
            for (int i = 0; i < caps.size(); i++) {
                var id = caps.get(i);
                var cap = layout.caps.get(i);
                nextCaps.add(new Cap(cap.x, cap.y, cap.r, cap.hue, cap.button,
                        p.pressed.containsKey(id), p.sealed(u, id), lights.getOrDefault(id, 0),
                        p.flashStart(u, id), cap.post));
            }
            var strokes = new ArrayList<>(layout.traces);
            for (int i = 0; i < strips.size(); i++) {
                var line = strokes.get(i);
                int power = lights.getOrDefault(strips.get(i), 0);
                if (line.glow != power) strokes.set(i, new Stroke(line.x, line.y, line.u, line.v, power, false));
            }
            return new Face(x, y, layout.name, layout.surface, layout.sockets, strokes, nextCaps, layout.labels);
        }
    }

    record Hole(int x, int y, String label, int status) {}

    record Stroke(double x, double y, double u, double v, int glow, boolean arc) {}

    record Cap(
            double x,
            double y,
            double r,
            int hue,
            boolean button,
            boolean down,
            boolean sealed,
            int glow,
            long start,
            double post) {}

    record Caption(double x, double y, String label, int size) {}

    record Face(
            int x,
            int y,
            String name,
            PanelSurface surface,
            List<Hole> sockets,
            List<Stroke> traces,
            List<Cap> caps,
            List<Caption> labels) {}

    Face face;
    UUID rackId;
    private boolean fullDeskSync = true;

    RelayTile(BlockPos pos, BlockState state) {
        super(RelayEquipment.tile, pos, state);
    }

    private UUID unitId, layoutId;
    private long retryAfter;

    // Compare only the geometry. Dynamic lamp/button fields travel in the compact packet.
    static boolean sameLayout(Face a, Face b) {
        if (a == null || b == null || a.x != b.x || a.y != b.y || !Objects.equals(a.name, b.name)
                || !Objects.equals(a.surface, b.surface) || !a.labels.equals(b.labels)
                || !a.sockets.equals(b.sockets) || a.traces.size() != b.traces.size()
                || a.caps.size() != b.caps.size()) return false;
        for (int i = 0; i < a.traces.size(); i++) {
            var x = a.traces.get(i);
            var y = b.traces.get(i);
            if (x.x != y.x || x.y != y.y || x.u != y.u || x.v != y.v || x.arc != y.arc) return false;
        }
        for (int i = 0; i < a.caps.size(); i++) {
            var x = a.caps.get(i);
            var y = b.caps.get(i);
            if (x.x != y.x || x.y != y.y || x.r != y.r || x.hue != y.hue
                    || x.button != y.button || x.post != y.post) return false;
        }
        return true;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel server) {
            if (getBlockState().getBlock() instanceof RelayEquipment.Cabinet cabinet
                    && cabinet.kind == Kind.FRAME)
                WireIndex.frame(server, worldPosition, new SignalWiring.End(worldPosition, this, null, null).remember());
            var p = RelayWorld.get(server).at(worldPosition);
            if (p != null) apply(p, p.tiles.get(worldPosition));
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registry) {
        return buildUpdateTag(true);
    }

    private CompoundTag buildUpdateTag(boolean forceFull) {
        var t = new CompoundTag();
        if (rackId != null) {
            t.putUUID("Rack", rackId);
            t.putByte("Col", (byte) face.x());
            t.putByte("Row", (byte) face.y());
            t.putString("Name", face.name());
            var labels = new ListTag();
            long slots = 0, installed = 0, up = 0;
            // Five bits per row on each tile. Iterate in bit order to keep labels aligned.
            for (var hole : face.sockets()) {
                labels.add(StringTag.valueOf(hole.label()));
                long bit = 1L << (hole.y() * PER_BLOCK + hole.x());
                slots |= bit;
                if (hole.status() > 0) installed |= bit;
                if (hole.status() == 2) up |= bit;
            }
            t.put("Labels", labels);
            t.putLongArray("Bits", new long[] {slots, installed, up});
        } else if (face != null) {
            t.putUUID("Layout", layoutId);
            if (forceFull || fullDeskSync) {
                t.put("Face", RailwayNbt.fields(face));
            } else {
                int[] tg = new int[face.traces().size()];
                for (int i = 0; i < tg.length; i++) tg[i] = face.traces().get(i).glow();
                t.putIntArray("TG", tg);
                byte[] cd = new byte[face.caps().size()];
                int[] cg = new int[face.caps().size()];
                long[] cs = new long[face.caps().size()];
                for (int i = 0; i < cd.length; i++) {
                    var c = face.caps().get(i);
                    cd[i] = (byte) ((c.down() ? 1 : 0) | (c.sealed() ? 2 : 0));
                    cg[i] = c.glow();
                    cs[i] = c.start();
                }
                t.putByteArray("CD", cd);
                t.putIntArray("CG", cg);
                t.putLongArray("CS", cs);
            }
        }
        return t;
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        boolean sendFull = fullDeskSync;
        fullDeskSync = false;
        return ClientboundBlockEntityDataPacket.create(this, (be, reg) -> buildUpdateTag(sendFull));
    }

    @Override
    public void handleUpdateTag(CompoundTag t, HolderLookup.Provider registry) {
        rackId = t.hasUUID("Rack") ? t.getUUID("Rack") : null;
        if (rackId != null) {
            var labels = t.getList("Labels", Tag.TAG_STRING);
            var bits = t.getLongArray("Bits");
            var holes = new ArrayList<Hole>(labels.size());
            for (long slots = bits[0]; slots != 0; slots &= slots - 1) {
                int at = Long.numberOfTrailingZeros(slots);
                long bit = 1L << at;
                int status = (bits[1] & bit) == 0 ? 0 : (bits[2] & bit) == 0 ? 1 : 2;
                holes.add(
                        new Hole(
                                at % PER_BLOCK,
                                at / PER_BLOCK,
                                labels.getString(holes.size()),
                                status));
            }
            face =
                    new Face(
                            t.getByte("Col"),
                            t.getByte("Row"),
                            t.getString("Name"),
                            null,
                            holes,
                            List.of(),
                            List.of(),
                            List.of());
            return;
        }
        var incoming = t.hasUUID("Layout") ? t.getUUID("Layout") : null;
        if (t.contains("TG")) {
            int[] tg = t.getIntArray("TG");
            byte[] cd = t.getByteArray("CD");
            int[] cg = t.getIntArray("CG");
            long[] cs = t.getLongArray("CS");
            if (face == null || incoming == null || !incoming.equals(layoutId)
                    || tg.length != face.traces.size() || cd.length != face.caps.size()
                    || cg.length != cd.length || cs.length != cd.length) {
                face = null;
                if (level != null && level.isClientSide && level.getGameTime() >= retryAfter) {
                    retryAfter = level.getGameTime() + 20;
                    net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                            new RelayRackSync.RequestFace(worldPosition));
                }
                return;
            }
            var traces = new ArrayList<Stroke>(face.traces().size());
            for (int i = 0; i < face.traces().size() && i < tg.length; i++) {
                var s = face.traces().get(i);
                traces.add(new Stroke(s.x(), s.y(), s.u(), s.v(), tg[i], s.arc()));
            }
            var caps = new ArrayList<Cap>(face.caps().size());
            for (int i = 0;
                    i < face.caps().size() && i < cd.length && i < cg.length && i < cs.length;
                    i++) {
                var c = face.caps().get(i);
                caps.add(
                        new Cap(
                                c.x(),
                                c.y(),
                                c.r(),
                                c.hue(),
                                c.button(),
                                (cd[i] & 1) != 0,
                                (cd[i] & 2) != 0,
                                cg[i],
                                cs[i],
                                c.post()));
            }
            face =
                    new Face(
                            face.x(),
                            face.y(),
                            face.name(),
                            face.surface(),
                            face.sockets(),
                            List.copyOf(traces),
                            List.copyOf(caps),
                            face.labels());
            return;
        }
        layoutId = incoming;
        retryAfter = 0;
        face = t.contains("Face") ? RailwayNbt.model(t.get("Face"), Face.class) : null;
    }

    @Override
    public void onDataPacket(
            net.minecraft.network.Connection c,
            ClientboundBlockEntityDataPacket packet,
            HolderLookup.Provider registry) {
        handleUpdateTag(packet.getTag(), registry);
    }

    // The server keeps the same cache for later chunk watchers. Labels never travel in a delta.
    void patch(RelayRackSync.Delta delta) {
        if (delta == null) return;
        var holes = face.sockets();
        for (int i = 0; i < holes.size(); i++) {
            var h = holes.get(i);
            int status = delta.status(h.y(), face.x() * PER_BLOCK + h.x());
            if (status >= 0 && status != h.status())
                holes.set(i, new Hole(h.x(), h.y(), h.label(), status));
        }
    }

    void apply(RelayPlant p, Unit u) {
        UUID nextId = u != null && u.kind() == Kind.RACK ? u.id() : null;
        if (nextId != null && nextId.equals(rackId)) {
            patch(p.rackChanges.get(u.number()));
            return;
        }
        Face next = p == null ? null : u.kind() == Kind.DESK
                ? desk.update(p, u, u.col(worldPosition), u.row(worldPosition))
                : make(p, u, u.col(worldPosition), u.row(worldPosition));
        var owner = u == null ? null : u.id();
        boolean changed = !Objects.equals(unitId, owner) || !Objects.equals(rackId, nextId);
        if (!changed && Objects.equals(face, next)) return;
        if (changed || !sameLayout(face, next)) {
            unitId = owner;
            layoutId = next == null || nextId != null ? null : UUID.randomUUID();
            fullDeskSync = true;
        }
        rackId = nextId;
        face = next;
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }

    private static boolean contains(double x, double y) {
        return x >= 0 && x < 1 && y >= 0 && y < 1;
    }

    static Face make(RelayPlant p, Unit u, int x, int y) {
        return make(p, u, x, y, null);
    }

    private static Face make(RelayPlant p, Unit u, int x, int y, DeskTile index) {
        var board = u.kind() == Kind.DESK ? p.plan.panels.get(u.number()) : null;
        var surface = board == null ? null : PanelSurface.of(u, board).tile(x, y);
        var f =
                new Face(
                        x,
                        y,
                        u.label(),
                        surface,
                        new ArrayList<>(),
                        new ArrayList<>(),
                        new ArrayList<>(),
                        new ArrayList<>());
        if (u.kind() == Kind.RACK) {
            for (var s : p.plan.rackSockets.getOrDefault(u.number(), List.of()))
                if ((s.hole() - 1) / PER_BLOCK == x && (int) (.21 + (s.layer() - 1) * .26) == y)
                    f.sockets.add(
                            new Hole(
                                    (s.hole() - 1) % PER_BLOCK,
                                    s.layer() - 1,
                                    s.label(),
                                    p.sim.installed.get(s.index())
                                            ? p.sim.up.get(s.index()) ? 2 : 1
                                            : 0));
        }
        if (u.kind() == Kind.RACK)
            f.sockets.sort(Comparator.comparingInt(Hole::y).thenComparingInt(Hole::x));
        if (board == null) return f;
        for (var cap : board.fixtures()) {
            double a = surface.x(cap.pos().x()), c = surface.y(cap.pos().y());
            if (contains(a, c)) {
                if (index != null) index.caps.add(cap.element());
                f.caps.add(
                        new Cap(
                                a,
                                c,
                                cap.radius() / PanelSurface.MM,
                                cap.color().ordinal(),
                                board.elements().get(cap.element()).role() == Td5Layout.Role.BUTTON,
                                p.pressed.containsKey(cap.element()),
                                p.sealed(u, cap.element()),
                                p.lights(u).getOrDefault(cap.element(), 0),
                                p.flashStart(u, cap.element()),
                                cap.post() / PanelSurface.MM));
            }
        }
        for (var name : board.labels())
            for (var label : name.runs(false)) {
                double a = surface.x(label.pos().x()), c = surface.y(label.pos().y());
                if (contains(a, c)) f.labels.add(new Caption(a, c, label.text(), label.size()));
            }
        for (var strip : board.strips()) {
            for (int i = 1; i < strip.path().size(); i++)
                segment(
                        f,
                        strip.path().get(i - 1),
                        strip.path().get(i),
                        p.lights(u).getOrDefault(strip.element(), 0),
                        false);
            if (index != null)
                while (index.strips.size() < f.traces.size()) index.strips.add(strip.element());
        }
        for (var j : board.junctions())
            for (var arc : j.arcs()) {
                var a = arc.getFirst();
                var m = arc.get(1);
                var end = arc.getLast();
                var prev = a;
                for (int i = 1; i <= 6; i++) {
                    double t = i / 6d, v = 1 - t;
                    var next =
                            new Td5Layout.XY(
                                    v * v * a.x() + 2 * t * v * m.x() + t * t * end.x(),
                                    v * v * a.y() + 2 * t * v * m.y() + t * t * end.y());
                    segment(f, prev, next, 0, true);
                    prev = next;
                }
            }
        return f;
    }

    private static void segment(Face f, Td5Layout.XY a, Td5Layout.XY b, int power, boolean arc) {
        double dx = b.x() - a.x(), dy = b.y() - a.y();
        int n = Math.max(1, (int) Math.round(Math.max(Math.abs(dx), Math.abs(dy)) * 2));
        for (int i = 0; i < n; i++) {
            double x = f.surface.x(a.x() + dx * (i + .5) / n),
                    y = f.surface.y(a.y() + dy * (i + .5) / n);
            if (contains(x, y))
                f.traces.add(
                        new Stroke(
                                x,
                                y,
                                dx * PanelSurface.DX / n,
                                dy * PanelSurface.DY / n,
                                power,
                                arc));
        }
    }
}
