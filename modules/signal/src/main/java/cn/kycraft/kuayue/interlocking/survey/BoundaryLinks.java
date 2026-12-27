package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.interlocking.signal.ConfiguredSignal;
import cn.kycraft.kuayue.interlocking.signal.SignalModule;
import cn.kycraft.kuayue.interlocking.signal.passing.PassingSignal;
import cn.kycraft.lattice.create.content.train.edge_point.MultiTrackTargetingBehaviour;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.*;
import com.simibubi.create.content.trains.signal.TrackEdgePoint;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.*;

/** One index per dimension. No chunk tickets or block entity ticks are needed. */
final class BoundaryLinks {
    final MultiTrackTargetingBehaviour<Link> index;
    boolean pending = true;
    boolean damaged;
    private final Set<Link> retries = new LinkedHashSet<>();

    BoundaryLinks(Runnable changed) {
        index = new MultiTrackTargetingBehaviour<>(changed);
    }

    static BoundaryLinks get(ServerLevel level) {
        return BoundaryArchive.get(level).links;
    }

    record Link(
            UUID bindingId,
            RailRef rail,
            SurveyRails.Point at,
            UUID pointId,
            UUID installation,
            BlockPos device,
            boolean forward,
            String label)
            implements MultiTrackTargetingBehaviour.Target {
        @Override
        public String address() {
            return rail.address();
        }

        @Override
        public boolean owned() {
            return installation == null;
        }

        String title() {
            return owned() ? "钢轨" : signalName(label);
        }

        static String signalName(String number) {
            return number.isBlank() ? "通过信号机" : number;
        }
    }

    static TrackEdge edge(TrackGraphLocation loc) {
        return loc.graph.getConnection(loc.edge.map(loc.graph::locateNode));
    }

    /** Only snap to a point on this very edge. Never project to another parallel rail. */
    static Link select(TrackGraphLocation loc, PassingSignal selected) {
        var e = edge(loc);
        if (e == null || e.isInterDimensional()) throw new IllegalArgumentException("轨道不可用");
        TrackEdgePoint nearest = selected;
        if (nearest == null) {
            double distance = .501;
            for (var p : e.getEdgeData().getPoints()) {
                if (!(p instanceof ConfiguredSignal || p instanceof DivisionPoint)) continue;
                double delta = Math.abs(p.getLocationOn(e) - loc.position);
                if (delta > distance) continue;
                if (Math.abs(delta - distance) < 1e-7 && nearest != null)
                    throw new IllegalArgumentException("请直接选择信号机");
                nearest = p;
                distance = delta;
            }
        }
        if (nearest instanceof cn.kycraft.kuayue.interlocking.signal.entry.StationEntry)
            throw new IllegalArgumentException("进站信号机已是测绘边界");
        if (nearest instanceof ConfiguredSignal && !(nearest instanceof PassingSignal))
            throw new IllegalArgumentException("请选择通过信号机或普通钢轨");
        if (nearest != null) loc.position = nearest.getLocationOn(e);
        var at = CreateSurveyRails.point(loc);
        if (nearest instanceof PassingSignal p) {
            if (p.installation() == null || p.getBlockEntityPos() == null)
                throw new IllegalArgumentException("通过信号机未完成安装");
            return new Link(
                    UUID.randomUUID(),
                    RailRef.of(loc),
                    at,
                    p.id,
                    p.installation(),
                    p.getBlockEntityPos(),
                    p.isPrimary(e.node2) == CreateSurveyRails.positive(e),
                    p.number());
        }
        UUID pointId = nearest == null ? UUID.randomUUID() : nearest.id;
        if (!canInstallDivision(e, loc.position, pointId))
            throw new IllegalArgumentException("此处已有其他轨道设备，无法绑定管界标");
        return new Link(
                UUID.randomUUID(),
                RailRef.of(loc),
                at,
                pointId,
                null,
                null,
                false,
                "");
    }

    private static boolean matches(Link target, PassingSignal p, TrackEdge edge) {
        return target.installation.equals(p.installation())
                && Objects.equals(target.device, p.getBlockEntityPos())
                && target.forward == (p.isPrimary(edge.node2) == CreateSurveyRails.positive(edge))
                && target.address()
                        .equals(CreateSurveyRails.point(edge, p.getLocationOn(edge)).key());
    }

    /**
     * Return null for an ambiguous or replaced rail. A cached UUID alone is not proof of identity.
     */
    private static TrackGraphLocation locate(Link target) {
        TrackGraphLocation match = null;
        for (var graph : Create.RAILWAYS.trackNetworks.values()) {
            var loc = target.rail.resolve(graph);
            if (loc == null || !target.address().equals(CreateSurveyRails.point(loc).key()))
                continue;
            if (match != null) return null;
            match = loc;
        }
        return match;
    }

    private static PassingSignal signal(Link link, TrackGraphLocation loc) {
        var e = edge(loc);
        for (var p : e.getEdgeData().getPoints())
            if (p instanceof PassingSignal signal && matches(link, signal, e)) return signal;
        return null;
    }

    private static boolean canInstallDivision(TrackEdge edge, double position, UUID pointId) {
        var type = SignalModule.DIVISION_POINT.getEntry();
        for (var p : edge.getEdgeData().getPoints()) {
            if (Math.abs(p.getLocationOn(edge) - position) > SurveyRails.EPS) continue;
            if (p instanceof DivisionPoint && Objects.equals(pointId, p.id)) continue;
            if (!p.canCoexistWith(type, true)) return false;
        }
        return true;
    }

    private static boolean install(BlockPos sign, Link link, TrackGraphLocation loc) {
        var attachment = new BoundaryOwner(sign.immutable(), link.bindingId());
        if (!link.owned()) {
            if (link.installation() == null || link.device() == null) return false;
            var p = signal(link, loc);
            if (p == null) return false;
            if (!attachment.equals(p.boundaryOwner())) {
                p.boundaryOwner(attachment);
                Create.RAILWAYS.markTracksDirty();
            }
            return true;
        }
        var type = SignalModule.DIVISION_POINT.getEntry();
        var e = edge(loc);
        if (!canInstallDivision(e, loc.position, link.pointId)) return false;
        for (var p : e.getEdgeData().getPoints()) {
            if (Math.abs(p.getLocationOn(e) - loc.position) > SurveyRails.EPS) continue;
            if (p instanceof DivisionPoint division && link.pointId.equals(p.id)) {
                if (!attachment.equals(division.owner)) {
                    division.owner = attachment;
                    loc.graph.markDirty();
                }
                return true;
            }
        }
        var point = type.create();
        point.owner = attachment;
        point.setId(link.pointId);
        point.setLocation(loc.edge, loc.position);
        loc.graph.addPoint(type, point);
        return true;
    }

    boolean bind(BlockPos owner, Link link) {
        if (!link.owned() && (link.installation() == null || link.device() == null)) return false;
        if (index.owner(link.address()) != null
                || index.targets(owner).stream()
                        .anyMatch(t -> t.bindingId().equals(link.bindingId()))) return false;
        var loc = locate(link);
        if (loc == null || !install(owner, link, loc)) return false;
        return index.bind(owner, link);
    }

    boolean remove(BlockPos owner, UUID binding) {
        for (var link : index.targets(owner)) {
            if (!link.bindingId.equals(binding)) continue;
            pending = true;
            retries.remove(link);
            var attachment = new BoundaryOwner(owner, binding);
            if (!link.owned()) {
                var loc = locate(link);
                var p = loc == null ? null : signal(link, loc);
                if (p != null && (p.boundaryOwner() == null || attachment.equals(p.boundaryOwner()))) {
                    p.boundaryOwner(null);
                    Create.RAILWAYS.markTracksDirty();
                }
            }
            return index.unbind(
                    owner,
                    binding,
                    target -> {
                        var type = SignalModule.DIVISION_POINT.getEntry();
                        for (var graph : Create.RAILWAYS.trackNetworks.values()) {
                            var point = graph.getPoint(type, target.pointId);
                            if (point != null && (point.owner == null || attachment.equals(point.owner)))
                                graph.removePoint(type, target.pointId);
                        }
                    });
        }
        return false;
    }

    /** Return the current name, or null if the original device is unavailable. */
    String refresh(Link link) {
        BlockPos sign = index.owner(link.address());
        if (sign == null || !index.targets(sign).contains(link)) return null;
        var attachment = new BoundaryOwner(sign, link.bindingId());
        for (var graph : Create.RAILWAYS.trackNetworks.values()) {
            TrackEdgePoint point =
                    link.owned()
                            ? graph.getPoint(SignalModule.DIVISION_POINT.getEntry(), link.pointId)
                            : graph.getPoint(
                                    SignalModule.PASSING_SIGNAL.getEdgePoint().getEntry(),
                                    link.pointId);
            if (point == null) continue;
            var e = graph.getConnection(point.edgeLocation.map(graph::locateNode));
            if (e == null) return null;
            if (point instanceof PassingSignal passing) {
                if (!matches(link, passing, e)) return null;
                if (attachment.equals(passing.boundaryOwner())) return Link.signalName(passing.number());
                break;
            }
            if (point instanceof DivisionPoint division && !attachment.equals(division.owner)) break;
            return link.address().equals(CreateSurveyRails.point(e, point.getLocationOn(e)).key())
                    ? link.title()
                    : null;
        }
        var loc = locate(link);
        if (loc == null || !install(sign, link, loc)) return null;
        return link.owned() ? link.title() : Link.signalName(signal(link, loc).number());
    }

    // An unloaded sign is still authoritative. A loaded position containing a different
    // block confirms removal even if an external edit skipped the block's removal hook.
    private static boolean missing(ServerLevel level, BlockPos sign) {
        return level.hasChunkAt(sign) && !(level.getBlockState(sign).getBlock() instanceof BoundarySign);
    }

    void tick(ServerLevel level) {
        boolean checkOwners = level.getGameTime() % 20 == 0;
        if (!pending && !checkOwners) return;
        for (var pos : index.owners()) {
            if (!missing(level, pos)) continue;
            for (var link : index.targets(pos)) remove(pos, link.bindingId());
        }
        if (pending) {
            pending = false;
            for (var graph : Create.RAILWAYS.trackNetworks.values()) reconcile(level, graph);
            retries.clear();
            for (var pos : index.owners())
                for (var link : index.targets(pos))
                    if (refresh(link) == null) retries.add(link);
        } else if (!retries.isEmpty() && level.getGameTime() % 100 == 0) {
            retries.removeIf(link -> refresh(link) != null);
        }
    }

    private boolean canDiscard(ServerLevel level, BoundaryOwner attachment) {
        if (!damaged) return true;
        // A malformed archive cannot prove detachment. Only confirmed sign removal can.
        return attachment != null && missing(level, attachment.sign());
    }

    private void reconcile(ServerLevel level, TrackGraph graph) {
        for (var p : graph.getPoints(SignalModule.PASSING_SIGNAL.getEdgePoint().getEntry())) {
            if (!p.managed()) continue;
            var e = graph.getConnection(p.edgeLocation.map(graph::locateNode));
            if (e == null || !e.node1.getLocation().dimension.equals(level.dimension())) continue;
            var owner = index.owner(CreateSurveyRails.point(e, p.getLocationOn(e)).key());
            if (owner != null
                    && index.targets(owner).stream().anyMatch(t -> !t.owned() && matches(t, p, e)))
                continue;
            if (!canDiscard(level, p.boundaryOwner())) continue;
            p.boundaryOwner(null);
            Create.RAILWAYS.markTracksDirty();
        }
        var divisionType = SignalModule.DIVISION_POINT.getEntry();
        var orphans = new ArrayList<UUID>();
        for (var p : graph.getPoints(divisionType)) {
            var e = graph.getConnection(p.edgeLocation.map(graph::locateNode));
            if (e == null || !e.node1.getLocation().dimension.equals(level.dimension())) continue;
            var owner = index.owner(CreateSurveyRails.point(e, p.getLocationOn(e)).key());
            if (owner != null
                    && index.targets(owner).stream()
                            .anyMatch(t -> t.owned() && t.pointId.equals(p.id)))
                continue;
            if (canDiscard(level, p.owner)) orphans.add(p.id);
        }
        for (var id : orphans) graph.removePoint(divisionType, id);
    }
}
