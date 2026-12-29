package cn.kycraft.kuayue.interlocking.cbi;

import cn.kycraft.kuayue.interlocking.design.InterlockingProject;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.BlockPort;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.PointPort;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.PortBindingDescriptor;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.Role;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.SectionPort;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.SignalPort;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.StandardPortId;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.ZonePort;
import cn.kycraft.kuayue.interlocking.design.StationClearance;
import cn.kycraft.kuayue.interlocking.design.StationDesign;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.AreaKind;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;
import cn.kycraft.kuayue.interlocking.plan.SwitchZones;
import cn.kycraft.kuayue.interlocking.survey.SurveyDocument;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.SignalKind;

import java.util.*;

/**
 * First-class structured, editable interlocking table for pure CBI stations. Can be generated
 * directly from {@link InterlockingProject} ({@link SurveyDocument} + {@link InterlockingPlan} +
 * {@link StationDesign}) with zero dependency on TD5 drawings or 6502 combinations, or built
 * entirely by hand from {@link #empty(List, Set)}.
 *
 * <p>Strictly enforces local station boundaries: {@link BlockGateEntry} never stores any remote
 * station ID, name, coordinates, interlocking type, or remote route.
 */
public final class CbiInterlockingTable {
    public record SignalEntry(
            String area,
            String signalId,
            String name,
            SignalKind kind,
            List<String> lamps,
            boolean entryGate,
            UUID terminalId,
            String blockGateId,
            boolean indicationOnly) {
        public SignalEntry(String area, String signalId, String name, SignalKind kind, List<String> lamps,
                           boolean entryGate, UUID terminalId, String blockGateId) {
            this(area, signalId, name, kind, lamps, entryGate, terminalId, blockGateId, false);
        }

        /** The stop detector is wired to the head, independently of the route button. */
        public String stopAspect() {
            return kind == SignalKind.SHUNT ? "A" : "H";
        }

        public SignalEntry {
            Objects.requireNonNull(area, "area");
            Objects.requireNonNull(signalId, "signalId");
            name = name == null || name.isBlank() ? signalId : name;
            kind = kind == null ? SignalKind.EXIT : kind;
            lamps = lamps == null ? List.of() : List.copyOf(lamps);
            blockGateId = blockGateId == null ? "" : blockGateId;
        }
    }

    /** A switch and the surveyed track sections adjoining its blades. Empty means unmeasured. */
    public record PointEntry(
            String area,
            String forkId,
            String name,
            Set<String> groupForks,
            boolean inverted,
            Set<String> protectedSections) {
        public PointEntry(String area, String forkId, String name, Set<String> groupForks,
                          boolean inverted) {
            this(area, forkId, name, groupForks, inverted, Set.of());
        }

        public PointEntry {
            Objects.requireNonNull(area, "area");
            Objects.requireNonNull(forkId, "forkId");
            name = name == null || name.isBlank() ? forkId : name;
            var sorted = new TreeSet<String>();
            if (groupForks != null) {
                for (var g : groupForks) if (g != null && !g.isEmpty()) sorted.add(g);
            }
            sorted.add(forkId);
            groupForks = Collections.unmodifiableSet(new LinkedHashSet<>(sorted));
            protectedSections = protectedSections == null ? Set.of() : Set.copyOf(protectedSections);
        }
    }

    public record SectionEntry(
            String area, String sectionId, String name, List<String> trackIds) {
        public SectionEntry {
            Objects.requireNonNull(area, "area");
            Objects.requireNonNull(sectionId, "sectionId");
            name = name == null || name.isBlank() ? sectionId : name;
            if (trackIds == null || trackIds.isEmpty()) {
                trackIds = List.of(sectionId);
            } else {
                trackIds = List.copyOf(new LinkedHashSet<>(trackIds));
            }
        }
    }

    public record ZoneEntry(String area, Set<String> forkIds, String name, String zoneId,
                            Set<String> signals, Set<String> tracks) {
        public ZoneEntry(String area, Set<String> forkIds, String name) {
            this(area, forkIds, name, "", Set.of(), Set.of());
        }

        /** All contacts of an automatic zone carry its survey identity, including no-point throats. */
        public ZonePort port(Role role) {
            return new ZonePort(area, forkIds, role, zoneId);
        }
        public ZoneEntry {
            signals = Set.copyOf(signals);
            tracks = Set.copyOf(tracks);
            Objects.requireNonNull(zoneId);
            Objects.requireNonNull(area, "area");
            var sorted = new TreeSet<String>();
            if (forkIds != null) {
                for (var f : forkIds) if (f != null && !f.isEmpty()) sorted.add(f);
            }
            forkIds = Collections.unmodifiableSet(new LinkedHashSet<>(sorted));
            name = name == null ? "" : name;
        }
    }

    /**
     * Local station boundary block interface entry. Deliberately carries NO remote station ID,
     * name, coordinates, interlocking type, or remote route information.
     */
    public record BlockGateEntry(
            String area,
            String gateId,
            String name,
            UUID terminalId,
            StationDesign.Profile profile,
            List<String> approachSections,
            String firstArrivalSectionId) {
        public BlockGateEntry {
            Objects.requireNonNull(area, "area");
            Objects.requireNonNull(gateId, "gateId");
            name = name == null || name.isBlank() ? gateId : name;
            profile = profile == null ? StationDesign.Profile.EMPTY : profile;
            approachSections =
                    approachSections == null
                            ? List.of()
                            : List.copyOf(new LinkedHashSet<>(approachSections));
            firstArrivalSectionId = firstArrivalSectionId == null ? "" : firstArrivalSectionId;
        }
    }

    public record DeviceTable(
            Map<String, SignalEntry> signals,
            Map<String, PointEntry> points,
            Map<String, SectionEntry> sections,
            List<ZoneEntry> zones,
            Map<String, BlockGateEntry> blockGates) {
        public DeviceTable {
            signals = Collections.unmodifiableMap(new LinkedHashMap<>(signals));
            points = Collections.unmodifiableMap(new LinkedHashMap<>(points));
            sections = Collections.unmodifiableMap(new LinkedHashMap<>(sections));
            zones = List.copyOf(zones);
            blockGates = Collections.unmodifiableMap(new LinkedHashMap<>(blockGates));
        }

        public static DeviceTable empty() {
            return new DeviceTable(Map.of(), Map.of(), Map.of(), List.of(), Map.of());
        }
    }

    /**
     * A route's {@code direction} is the measured mainline carrier direction, either 上行, 下行,
     * or empty when the survey cannot establish one. Point requirements use true for normal.
     * The clearance list supplies adjacent track proofs without reserving those tracks.
     */
    public record RouteEntry(
            String id,
            String area,
            String name,
            boolean trainRoute,
            SignalPort startPort,
            SignalPort terminalPort,
            String actualEndSignalId,
            List<String> viaButtons,
            List<String> sections,
            Map<String, Boolean> points,
            Map<String, Boolean> flankPoints,
            Map<String, Boolean> followerPoints,
            Set<String> explicitConflicts,
            List<String> approachSections,
            String targetAspect,
            String blockGateId,
            String trackCode,
            String direction,
            boolean shortRelease,
            List<StationClearance.Check> clearance) {
        public RouteEntry(String id, String area, String name, boolean trainRoute,
                          SignalPort startPort, SignalPort terminalPort, String actualEndSignalId,
                          List<String> viaButtons, List<String> sections, Map<String, Boolean> points,
                          Map<String, Boolean> flankPoints, Map<String, Boolean> followerPoints,
                          Set<String> explicitConflicts, List<String> approachSections,
                          String targetAspect, String blockGateId, String trackCode, String direction,
                          boolean shortRelease) {
            this(id, area, name, trainRoute, startPort, terminalPort, actualEndSignalId,
                    viaButtons, sections, points, flankPoints, followerPoints, explicitConflicts,
                    approachSections, targetAspect, blockGateId, trackCode, direction, shortRelease, List.of());
        }

        /** Hand-built routes without measured departure geometry use the long train timer. */
        public RouteEntry(String id, String area, String name, boolean trainRoute,
                          SignalPort startPort, SignalPort terminalPort, String actualEndSignalId,
                          List<String> viaButtons, List<String> sections, Map<String, Boolean> points,
                          Map<String, Boolean> flankPoints, Map<String, Boolean> followerPoints,
                          Set<String> explicitConflicts, List<String> approachSections,
                          String targetAspect, String blockGateId, String trackCode, String direction) {
            this(id, area, name, trainRoute, startPort, terminalPort, actualEndSignalId,
                    viaButtons, sections, points, flankPoints, followerPoints, explicitConflicts,
                    approachSections, targetAspect, blockGateId, trackCode, direction, false);
        }

        public RouteEntry(String id, String area, String name, boolean trainRoute,
                          SignalPort startPort, SignalPort terminalPort, String actualEndSignalId,
                          List<String> viaButtons, List<String> sections, Map<String, Boolean> points,
                          Map<String, Boolean> flankPoints, Map<String, Boolean> followerPoints,
                          Set<String> explicitConflicts, List<String> approachSections,
                          String targetAspect, String blockGateId, String trackCode) {
            this(id, area, name, trainRoute, startPort, terminalPort, actualEndSignalId,
                    viaButtons, sections, points, flankPoints, followerPoints, explicitConflicts,
                    approachSections, targetAspect, blockGateId, trackCode, "");
        }

        public RouteEntry {
            clearance = List.copyOf(clearance);
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(area, "area");
            name = name == null || name.isBlank() ? id : name;
            Objects.requireNonNull(startPort, "startPort");
            Objects.requireNonNull(terminalPort, "terminalPort");
            actualEndSignalId =
                    actualEndSignalId == null || actualEndSignalId.isBlank()
                            ? terminalPort.signalId()
                            : actualEndSignalId;
            viaButtons = viaButtons == null ? List.of() : List.copyOf(viaButtons);
            sections =
                    sections == null
                            ? List.of()
                            : List.copyOf(new LinkedHashSet<>(sections));
            points =
                    points == null
                            ? Map.of()
                            : Collections.unmodifiableMap(new LinkedHashMap<>(points));
            flankPoints =
                    flankPoints == null
                            ? Map.of()
                            : Collections.unmodifiableMap(new LinkedHashMap<>(flankPoints));
            followerPoints =
                    followerPoints == null
                            ? Map.of()
                            : Collections.unmodifiableMap(new LinkedHashMap<>(followerPoints));
            var sortedConflicts = new TreeSet<String>();
            if (explicitConflicts != null) {
                for (var c : explicitConflicts) {
                    if (c != null && !c.isEmpty() && !c.equals(id)) sortedConflicts.add(c);
                }
            }
            explicitConflicts = Collections.unmodifiableSet(new LinkedHashSet<>(sortedConflicts));
            approachSections =
                    approachSections == null
                            ? List.of()
                            : List.copyOf(new LinkedHashSet<>(approachSections));
            targetAspect =
                    targetAspect == null || targetAspect.isBlank()
                            ? (trainRoute ? "U" : "B")
                            : targetAspect;
            blockGateId = blockGateId == null ? "" : blockGateId;
            trackCode = trackCode == null ? "" : trackCode;
            direction = direction == null ? "" : direction;
        }

        boolean hasCodeDirection() {
            return trainRoute && !guiding() && ("上行".equals(direction) || "下行".equals(direction));
        }

        /** YA inherits the surveyed path and all of its mandatory point requirements. */
        public String designRouteId() {
            return guiding() && id.startsWith("YA/") ? id.substring(3) : id;
        }

        StandardPortId viaPort(String id) {
            var port = id.contains("|") ? StandardPortId.decode(id) : new SignalPort(area, id, Role.DA);
            if (!area.equals(port.area()) || port.role() != Role.DA && port.role() != Role.BA)
                throw new IllegalArgumentException("无效的变通按钮 " + id);
            return port;
        }

        /** Route-guiding requests require the YA operating procedure and never send a train code. */
        public boolean guiding() {
            return startPort.role() == Role.YA;
        }

        /** All point requirements enforced during locking and continuous re-verification. */
        public Map<String, Boolean> allRequiredPoints() {
            var all = new LinkedHashMap<String, Boolean>(points);
            flankPoints.forEach(all::putIfAbsent);
            return Collections.unmodifiableMap(all);
        }

        public boolean isDeparture(DeviceTable devices) {
            return isDeparture(devices.blockGates());
        }

        boolean isDeparture(CbiInterlockingTable table) {
            return isDeparture(table.blockGates);
        }

        private boolean isDeparture(Map<String, BlockGateEntry> gates) {
            if (!trainRoute || blockGateId.isEmpty()) return false;
            return blockGateId.equals(actualEndSignalId)
                    || (gates.containsKey(blockGateId)
                            && !blockGateId.equals(startPort.signalId()));
        }

        public boolean isArrival(DeviceTable devices) {
            return isArrival(devices.blockGates());
        }

        boolean isArrival(CbiInterlockingTable table) {
            return isArrival(table.blockGates);
        }

        private boolean isArrival(Map<String, BlockGateEntry> gates) {
            if (!trainRoute || blockGateId.isEmpty()) return false;
            return blockGateId.equals(startPort.signalId())
                    && gates.containsKey(blockGateId);
        }
    }

    private final Set<String> managedAreas;
    private final Map<String, SignalEntry> signals = new LinkedHashMap<>();
    private final Map<String, PointEntry> points = new LinkedHashMap<>();
    private final Map<String, SectionEntry> sections = new LinkedHashMap<>();
    private final List<ZoneEntry> zones = new ArrayList<>();
    private final Map<String, BlockGateEntry> blockGates = new LinkedHashMap<>();
    private final Map<String, RouteEntry> routes = new LinkedHashMap<>();

    private CbiInterlockingTable(Set<String> managedAreas) {
        var sorted = new TreeSet<String>();
        if (managedAreas != null) {
            for (var a : managedAreas) if (a != null && !a.isBlank()) sorted.add(a);
        }
        this.managedAreas = Collections.unmodifiableSet(new LinkedHashSet<>(sorted));
    }

    public static CbiInterlockingTable empty(
            List<SurveyDocument> sheets, Set<String> managedAreas) {
        var areas = new LinkedHashSet<String>();
        if (managedAreas != null) areas.addAll(managedAreas);
        if (areas.isEmpty() && sheets != null) {
            for (var s : sheets) if (s.id() != null) areas.add(s.id().toString());
        }
        return new CbiInterlockingTable(areas);
    }

    public static CbiInterlockingTable of(
            Set<String> managedAreas, DeviceTable devices, Collection<RouteEntry> routeEntries) {
        var table = new CbiInterlockingTable(managedAreas);
        if (devices != null) {
            table.signals.putAll(devices.signals());
            table.points.putAll(devices.points());
            table.sections.putAll(devices.sections());
            table.zones.addAll(devices.zones());
            table.blockGates.putAll(devices.blockGates());
        }
        if (routeEntries != null) {
            for (var r : routeEntries) table.addRoute(r);
        }
        return table;
    }

    /**
     * Generates a complete editable interlocking table directly from surveyed data and station
     * design. Deliberately does NOT read any TD5 layout or 6502 combination template/wiring.
     */
    public static CbiInterlockingTable generate(InterlockingProject project) {
        Objects.requireNonNull(project, "project");
        var plan = project.plan;
        var table = new CbiInterlockingTable(plan.managedAreas);

        // 1. Discover local station entry block gates first (strictly local, zero remote info).
        var blockGateById = new LinkedHashMap<String, BlockGateEntry>();
        var firstArrivalTrackByGate = new HashMap<String, String>();
        for (var w : plan.ways.values()) {
            if (!w.block() && !w.tracks().isEmpty()) {
                firstArrivalTrackByGate.putIfAbsent(w.from(), w.tracks().getFirst());
            }
        }
        for (var entry : plan.signals.entrySet()) {
            String sigId = entry.getKey();
            var gate = entry.getValue();
            var dev = plan.devices.get(sigId);
            if (dev == null || !plan.managedAreas.contains(dev.area())) continue;
            if (!gate.entry() || plan.external.contains(sigId)) continue;
            var profile = project.station.profile(sigId);
            var terminal = gate.terminal();
            // Automatic approaches come from the whole directional JG1. The adjacent
            // track alone may be only part of that block on a combined survey.
            var approaches = profile.equipment().automatic()
                    ? List.<String>of() : findApproachTracks(plan, sigId);
            String firstSec = firstArrivalTrackByGate.getOrDefault(sigId, "");
            var bg =
                    new BlockGateEntry(
                            dev.area(),
                            sigId,
                            project.name(sigId),
                            terminal == null ? null : terminal.id(),
                            profile,
                            approaches,
                            firstSec);
            blockGateById.put(sigId, bg);
            table.blockGates.put(sigId, bg);
        }

        // 2. Populate local signals.
        for (String sigId : plan.of(Kind.SIGNAL)) {
            var dev = plan.devices.get(sigId);
            var gate = plan.signals.get(sigId);
            if (dev == null || gate == null || plan.external.contains(sigId)) continue;
            if (!plan.managedAreas.contains(dev.area())) continue;
            if (gate.kind() == SignalKind.BLOCK && plan.areaKinds.get(dev.area()) == AreaKind.INTERVAL)
                continue; // The interval controller owns the through signal.
            var lamps = project.lamps(sigId);
            if (lamps == null || lamps.isEmpty()) lamps = defaultLampsFor(gate.kind());
            var bg = blockGateById.get(sigId);
            table.signals.put(
                    sigId,
                    new SignalEntry(
                            dev.area(),
                            sigId,
                            project.name(sigId),
                            gate.kind(),
                            lamps,
                            gate.entry(),
                            bg == null ? null : bg.terminalId(),
                            bg == null ? "" : bg.gateId()));
        }

        // 3. Populate points with paired double-drive groups (independent of 6502 combinations).
        for (String forkId : plan.of(Kind.POINTS)) {
            var dev = plan.devices.get(forkId);
            if (dev == null || plan.external.contains(forkId)) continue;
            if (!plan.managedAreas.contains(dev.area())) continue;
            var group = new TreeSet<String>();
            group.add(forkId);
            String mate = project.edits.paired.get(forkId);
            if (mate != null && plan.devices.containsKey(mate) && !plan.external.contains(mate)) {
                group.add(mate);
            }
            table.points.put(
                    forkId,
                    new PointEntry(
                            dev.area(),
                            forkId,
                            project.name(forkId),
                            group,
                            false,
                            adjacentTracks(project, plan.sites.get(forkId))));
        }

        // 4. Populate track sections.
        for (String trackId : plan.of(Kind.TRACK)) {
            var dev = plan.devices.get(trackId);
            if (dev == null || plan.external.contains(trackId)) continue;
            if (!plan.managedAreas.contains(dev.area())) continue;
            if (project.partWays.containsKey(trackId)) continue;
            table.sections.put(
                    trackId,
                    new SectionEntry(
                            dev.area(), trackId, project.name(trackId), List.of(trackId)));
        }

        // 5. Populate throat / switch zones using SurveyDocument fork UUID sets.
        for (String area : plan.managedAreas) {
            if (plan.areaKinds.get(area) != AreaKind.STATION) continue;
            for (var zone : SwitchZones.decompose(plan, area)) {
                if (zone.points().isEmpty() && zone.signals().isEmpty()) continue;
                var forks = new TreeSet<String>();
                for (var p : zone.points()) {
                    if (table.points.containsKey(p)) forks.add(p);
                }
                table.zones.add(new ZoneEntry(area, forks, zone.name(), zone.id(), zone.signals(), zone.tracks()));
            }
        }

        // 6. Populate routes directly from InterlockingPlan.ways + StationDesign.routes.
        var enabled = project.enabledRoutes;
        var wayIds = new ArrayList<String>();
        for (var w : plan.ways.values()) {
            if (w.block() || !plan.managedAreas.contains(w.area())) continue;
            if (!enabled.contains(w.id())) continue;
            var circuit = project.station.circuitProblem(w);
            if (!circuit.isEmpty()) throw new IllegalArgumentException(project.name(w.id()) + " · " + circuit);
            wayIds.add(w.id());
        }
        Collections.sort(wayIds);
        var clearance = new StationClearance(project);

        for (String wayId : wayIds) {
            var w = plan.ways.get(wayId);
            if (plan.incompleteWays.contains(wayId)) {
                throw new IllegalArgumentException(project.name(wayId) + " 经由的转辙机未装齐");
            }
            if (!project.station.allowed(w)) {
                throw new IllegalArgumentException(project.name(wayId) + " 未允许反方向运行");
            }
            String departure = project.station.departureProblem(w);
            if (!departure.isEmpty()) throw new IllegalArgumentException(project.name(wayId) + " " + departure);
            String pairConflict = project.station.pairConflict(w);
            if (!pairConflict.isEmpty()) {
                throw new IllegalArgumentException(project.name(wayId) + " " + pairConflict);
            }
            var startSig = table.signals.get(w.from());
            var actualEndSig = table.signals.get(w.to());
            String terminalSigId = plan.terminal(w);
            var terminalSig = table.signals.get(terminalSigId);
            if (startSig == null || actualEndSig == null) continue;
            if (terminalSig == null) terminalSig = actualEndSig;

            boolean train = actualEndSig.kind() != SignalKind.SHUNT
                    && startSig.kind() != SignalKind.SHUNT;
            Role startRole = train ? Role.LA : Role.DA;
            Role endRole =
                    (terminalSig.kind() == SignalKind.SHUNT || !train) ? Role.DA : Role.LA;

            var startPort = new SignalPort(startSig.area(), startSig.signalId(), startRole);
            var terminalPort =
                    new SignalPort(terminalSig.area(), terminalSig.signalId(), endRole);

            var pts = new LinkedHashMap<String, Boolean>();
            for (var pe : w.points().entrySet()) {
                if (!table.points.containsKey(pe.getKey()))
                    throw new IllegalArgumentException(project.name(wayId) + " 道岔缺失: " + project.name(pe.getKey()));
                String normalArm = project.normal(pe.getKey());
                pts.put(pe.getKey(), normalArm.equals(pe.getValue()));
            }

            var flankPts = new LinkedHashMap<String, Boolean>();
            var followerPts = new LinkedHashMap<String, Boolean>();
            var authored =
                    project.edits.station.routes != null
                            ? project.edits.station.routes.get(wayId)
                            : null;
            if (authored != null) {
                authored.guards()
                        .forEach(
                                (k, v) -> {
                                    if (table.points.containsKey(k)) flankPts.put(k, !v);
                                    else throw new IllegalArgumentException(project.name(wayId) + " 防护道岔缺失: " + project.name(k));
                                });
                authored.followers()
                        .forEach(
                                (k, v) -> {
                                    if (table.points.containsKey(k)) followerPts.put(k, !v);
                                    else throw new IllegalArgumentException(project.name(wayId) + " 带动道岔缺失: " + project.name(k));
                                });
            } else if (project.station != null && project.station.flanks != null) {
                var suggested = project.station.flanks.suggest(w);
                suggested
                        .guards()
                        .forEach(
                                (k, v) -> {
                                    if (table.points.containsKey(k)) flankPts.put(k, !v);
                                });
            }
            for (String guard : project.station.flanks.crossingGuards(w))
                flankPts.put(guard, true);
            expandPairs(project, table.points, pts);
            expandPairs(project, table.points, flankPts);
            expandPairs(project, table.points, followerPts);
            // StationDesign is the authority for route, flank, follower and paired-switch
            // positions. Its boolean denotes reverse; CBI's boolean denotes normal.
            var compiledPoints = new LinkedHashMap<String, Boolean>(pts);
            flankPts.forEach(compiledPoints::putIfAbsent);
            followerPts.forEach(compiledPoints::putIfAbsent);
            for (var requirement : project.station.required(w).entrySet()) {
                if (!Boolean.valueOf(!requirement.getValue())
                        .equals(compiledPoints.get(requirement.getKey()))) {
                    throw new IllegalArgumentException(project.name(wayId)
                            + " 道岔要求与站场设计不一致: " + project.name(requirement.getKey()));
                }
            }

            var conflicts = new TreeSet<String>();
            for (String otherId : wayIds) {
                if (otherId.equals(wayId)) continue;
                if (project.edits.enemies.contains(InterlockingProject.pair(wayId, otherId))) {
                    conflicts.add(otherId);
                }
            }

            var arrivalGate = blockGateById.get(w.from());
            var approachSections = arrivalGate != null && arrivalGate.profile().equipment().automatic()
                    ? List.<String>of()
                    : findApproachTracks(plan, w.from(), w.spans().isEmpty() ? "" : w.spans().getFirst());
            var routeSections = new ArrayList<String>();
            for (String tid : w.tracks()) {
                if (table.sections.containsKey(tid)) routeSections.add(tid);
                else throw new IllegalArgumentException(project.name(wayId) + " 区段缺失: " + project.name(tid));
            }

            String blockGateId = "";
            if (train) {
                if (table.blockGates.containsKey(w.to())) blockGateId = w.to();
                else if (table.blockGates.containsKey(w.from())) blockGateId = w.from();
            }

            boolean hasReverse = pts.values().stream().anyMatch(normal -> !normal);
            boolean departing = !blockGateId.isEmpty() && blockGateId.equals(w.to());
            String targetAspect = !train ? "B" : departing ? "L" : hasReverse ? "UU" : "U";
            // Both defaults come from the route. A player may replace either receiver independently.
            String trackCode = !train ? "" : departing ? "L" : hasReverse ? "UU" : "U";

            table.routes.put(
                    wayId,
                    new RouteEntry(
                            wayId,
                            w.area(),
                            project.name(wayId),
                            train,
                            startPort,
                            terminalPort,
                            w.to(),
                            viaButtons(project, w, wayIds),
                            routeSections,
                            pts,
                            flankPts,
                            followerPts,
                            conflicts,
                            approachSections,
                            targetAspect,
                            blockGateId,
                            trackCode,
                            routeDirection(project, w),
                            train && departing && project.shortDepartureRelease(w),
                            clearance.forRoute(w)));
        }
        // Use the identical surveyed itinerary and explicit enemy relationships for YA.
        for (var r : List.copyOf(table.routes.values())) {
            var head = table.signals.get(r.startPort().signalId());
            if (!r.isArrival(table) || !head.entryGate()
                    || !head.lamps().contains("H") || !head.lamps().contains("B")) continue;
            var enemies = new TreeSet<>(r.explicitConflicts());
            for (var other : r.explicitConflicts()) {
                var target = table.routes.get(other);
                if (target == null || !target.isArrival(table)) continue;
                var otherHead = table.signals.get(target.startPort().signalId());
                if (otherHead.entryGate() && otherHead.lamps().containsAll(List.of("H", "B")))
                    enemies.add("YA/" + other);
            }
            table.addRoute(new RouteEntry("YA/" + r.id(), r.area(), "引导 " + r.name(), true,
                    new SignalPort(r.area(), head.signalId(), Role.YA), r.terminalPort(),
                    r.actualEndSignalId(), r.viaButtons(), r.sections(), r.points(), r.flankPoints(),
                    Map.of(), enemies, r.approachSections(), "HB", r.blockGateId(), ""));
        }
        return table;
    }

    private static List<String> viaButtons(InterlockingProject project, InterlockingPlan.Way way,
                                           List<String> enabled) {
        if (project.basic(way.id())) return List.of();
        var plan = project.plan;
        var peers = enabled.stream().map(plan.ways::get)
                .filter(w -> !way.id().equals(w.id()) && w.from().equals(way.from())
                        && plan.terminal(w).equals(plan.terminal(way))).toList();
        if (peers.isEmpty()) return List.of();
        // Prefer existing intermediate shunt buttons. An isolated branch with no such
        // signal gets a dedicated BA on the surveyed section, never a route-list index.
        var sites = new LinkedHashSet<String>();
        for (String span : way.spans()) {
            var ends = plan.ends.get(span);
            sites.add(ends.a());
            sites.add(ends.b());
        }
        for (String site : sites) {
            for (var signal : plan.signals.entrySet()) {
                var id = signal.getKey();
                if (signal.getValue().kind() != SignalKind.SHUNT || !site.equals(plan.sites.get(id))
                        || id.equals(way.from()) || id.equals(plan.terminal(way)) || plan.external.contains(id))
                    continue;
                // Do not shadow a complete shunting route with the same two keys.
                if (plan.signals.get(way.from()).kind() == SignalKind.SHUNT
                        && enabled.stream().map(plan.ways::get).anyMatch(other ->
                                other.from().equals(way.from()) && id.equals(plan.terminal(other))))
                    continue;
                if (peers.stream().noneMatch(peer -> peer.spans().stream().map(plan.ends::get)
                        .anyMatch(e -> site.equals(e.a()) || site.equals(e.b()))))
                    return List.of(new SignalPort(way.area(), id, Role.DA).encode());
            }
        }
        var left = new ArrayList<>(peers);
        var via = new ArrayList<String>();
        for (var section : way.tracks()) {
            if (left.removeIf(peer -> !peer.tracks().contains(section)))
                via.add(new SectionPort(way.area(), section, Role.BA).encode());
            if (left.isEmpty()) return via;
        }
        throw new IllegalArgumentException(project.name(way.id()) + " 与 "
                + project.name(left.getFirst().id()) + " 缺少可区分的变通按钮");
    }

    private static List<String> findApproachTracks(InterlockingPlan plan, String signalId) {
        return findApproachTracks(plan, signalId, "");
    }

    private static List<String> findApproachTracks(InterlockingPlan plan, String signalId,
                                                   String routeFirstSpan) {
        String site = plan.sites.get(signalId);
        if (site == null) return List.of();
        var result = new LinkedHashSet<String>();
        var signalPos = plan.devices.get(signalId);
        for (var entry : plan.ends.entrySet()) {
            var ends = entry.getValue();
            if (!site.equals(ends.a()) && !site.equals(ends.b())) continue;
            if (entry.getKey().equals(routeFirstSpan)) continue;
            var span = plan.spans.get(entry.getKey());
            if (span == null || span.track() == null || span.track().isEmpty()) continue;
            if (!plan.managedAreas.contains(span.area())) continue;
            var dev = plan.devices.get(span.track());
            if (dev != null && dev.kind() == Kind.TRACK && !plan.external.contains(span.track())) {
                if (!routeFirstSpan.isEmpty() || signalPos == null
                        || !span.area().equals(signalPos.area())
                        || plan.areaKinds.get(span.area()) == AreaKind.INTERVAL) {
                    result.add(span.track());
                }
            }
        }
        return List.copyOf(result);
    }

    private static Set<String> adjacentTracks(InterlockingProject project, String site) {
        if (site == null) return Set.of();
        var plan = project.plan;
        var tracks = new LinkedHashSet<String>();
        for (var entry : plan.ends.entrySet()) {
            var ends = entry.getValue();
            if (!site.equals(ends.a()) && !site.equals(ends.b())) continue;
            var span = plan.spans.get(entry.getKey());
            if (span == null || project.partWays.containsKey(span.track())) continue;
            var dev = plan.devices.get(span.track());
            if (dev != null && dev.kind() == Kind.TRACK
                    && plan.managedAreas.contains(dev.area()) && !plan.external.contains(dev.id())) {
                tracks.add(span.track());
            }
        }
        return tracks;
    }

    private static void expandPairs(InterlockingProject project,
                                    Map<String, PointEntry> available,
                                    Map<String, Boolean> required) {
        for (var entry : List.copyOf(required.entrySet())) {
            String mate = project.edits.paired.get(entry.getKey());
            if (mate == null) continue;
            if (!available.containsKey(mate)) {
                throw new IllegalArgumentException(project.name(entry.getKey()) + " 双动道岔缺少另一台");
            }
            Boolean prior = required.putIfAbsent(mate, entry.getValue());
            if (prior != null && !prior.equals(entry.getValue())) {
                throw new IllegalArgumentException(project.name(entry.getKey()) + " 双动道岔要求相反");
            }
        }
    }

    /** Return only a direction established by surveyed station mainline and connected block data. */
    private static String routeDirection(InterlockingProject project, InterlockingPlan.Way route) {
        String arriving = project.station.ends.containsKey(route.from())
                ? boundaryDirection(project, route.from(), true) : "";
        String departing = project.station.ends.containsKey(route.to())
                ? boundaryDirection(project, route.to(), false) : "";
        if (project.station.ends.containsKey(route.from())
                && project.station.ends.containsKey(route.to())) {
            return !arriving.isEmpty() && arriving.equals(departing) ? arriving : "";
        }
        return !arriving.isEmpty() ? arriving : departing;
    }

    private static String boundaryDirection(InterlockingProject project, String gateId,
                                            boolean arrival) {
        var end = project.station.ends.get(gateId);
        if (!end.issue().isEmpty())
            throw new IllegalArgumentException(project.name(gateId) + " · " + end.issue());
        String stationBand = arrival ? end.receivingBand() : end.departingBand();
        if (stationBand.isEmpty()) return "";
        // Reverse running on a double-track mainline changes the running direction,
        // not the physical band used by both CBI and the receiving circuit.
        for (var block : project.plan.ways.values()) {
            if (!block.block() || !project.plan.managedAreas.contains(block.area())) continue;
            if (arrival ? !gateId.equals(block.to()) : !gateId.equals(block.from())) continue;
            var issue = project.station.blockIssue(block);
            if (!issue.isEmpty()) throw new IllegalArgumentException(project.name(gateId) + " · " + issue);
            if (!stationBand.equals(project.station.blockBand(block)))
                throw new IllegalArgumentException(project.name(gateId) + " · 站口与区间发码方向冲突");
        }
        return stationBand;
    }

    private static List<String> defaultLampsFor(SignalKind kind) {
        return switch (kind) {
            case SHUNT -> List.of("A", "B");
            case ENTRY -> List.of("H", "U", "L", "U2", "B");
            default -> List.of("H", "U", "L", "B");
        };
    }

    public Set<String> managedAreas() {
        return managedAreas;
    }

    public DeviceTable devices() {
        return new DeviceTable(signals, points, sections, zones, blockGates);
    }

    public Map<String, SignalEntry> signals() {
        return Collections.unmodifiableMap(signals);
    }

    public Map<String, PointEntry> points() {
        return Collections.unmodifiableMap(points);
    }

    public Map<String, SectionEntry> sections() {
        return Collections.unmodifiableMap(sections);
    }

    public List<ZoneEntry> zones() {
        return Collections.unmodifiableList(zones);
    }

    public Map<String, BlockGateEntry> blockGates() {
        return Collections.unmodifiableMap(blockGates);
    }

    public Map<String, RouteEntry> routes() {
        return Collections.unmodifiableMap(routes);
    }

    public Optional<RouteEntry> route(String id) {
        return Optional.ofNullable(routes.get(id));
    }

    // ---- Editable device registration (for blank manual tables) ----

    /** Register an external head only when the player's circuit actually reads its detector. */
    void observeSignal(InterlockingProject project, String id) {
        if (signals.containsKey(id)) return;
        var gate = project.plan.signals.get(id);
        var device = project.plan.devices.get(id);
        if (gate == null || device == null) return;
        var lamps = project.lamps(id);
        if (lamps == null || lamps.isEmpty()) lamps = defaultLampsFor(gate.kind());
        addSignal(new SignalEntry(device.area(), id, project.name(id), gate.kind(), lamps,
                false, null, "", true));
    }

    public CbiInterlockingTable addSignal(SignalEntry entry) {
        Objects.requireNonNull(entry, "entry");
        signals.put(entry.signalId(), entry);
        return this;
    }

    public CbiInterlockingTable addPoint(PointEntry entry) {
        Objects.requireNonNull(entry, "entry");
        points.put(entry.forkId(), entry);
        return this;
    }

    public CbiInterlockingTable addSection(SectionEntry entry) {
        Objects.requireNonNull(entry, "entry");
        sections.put(entry.sectionId(), entry);
        return this;
    }

    public CbiInterlockingTable addZone(ZoneEntry entry) {
        Objects.requireNonNull(entry, "entry");
        zones.removeIf(z -> z.port(Role.ZRA).equals(entry.port(Role.ZRA)));
        zones.add(entry);
        return this;
    }

    public CbiInterlockingTable addBlockGate(BlockGateEntry entry) {
        Objects.requireNonNull(entry, "entry");
        blockGates.put(entry.gateId(), entry);
        return this;
    }

    // ---- Editable route CRUD ----

    public CbiInterlockingTable addRoute(RouteEntry route) {
        Objects.requireNonNull(route, "route");
        if (routes.containsKey(route.id())) {
            throw new IllegalArgumentException("进路 ID 重复: " + route.id());
        }
        routes.put(route.id(), route);
        return this;
    }

    public RouteEntry removeRoute(String id) {
        return routes.remove(id);
    }

    public CbiInterlockingTable updateRoute(RouteEntry route) {
        Objects.requireNonNull(route, "route");
        if (!routes.containsKey(route.id())) {
            throw new IllegalArgumentException("未找到待更新进路: " + route.id());
        }
        routes.put(route.id(), route);
        return this;
    }

    public CbiInterlockingTable copy() {
        return of(managedAreas, devices(), routes.values());
    }

    /** Generates standard port binding descriptors identical in contract to 6502 interface cabinets. */
    public List<PortBindingDescriptor> portBindings() {
        var out = new ArrayList<PortBindingDescriptor>();
        // The station table determines which train, shunting and guiding buttons actually exist.
        var signalButtons = new LinkedHashSet<SignalPort>();
        for (var route : routes.values()) {
            signalButtons.add(route.startPort());
            signalButtons.add(route.terminalPort());
        }
        var viaSections = new LinkedHashSet<SectionPort>();
        for (var route : routes.values()) {
            for (var via : route.viaButtons()) {
                var port = route.viaPort(via);
                if (port instanceof SectionPort section) viaSections.add(section);
                if (port instanceof SignalPort signal) signalButtons.add(signal);
            }
        }
        for (var port : viaSections) addBinding(out, port, Set.of(), false, false);
        for (var port : signalButtons) addBinding(out, port, Set.of(), false, port.role() == Role.YA);
        var seenPointGroups = new HashSet<String>();
        for (var pt : points.values()) {
            String key = pt.area() + "|" + String.join(",", pt.groupForks());
            if (!seenPointGroups.add(key)) continue;
            addBinding(out, new PointPort(pt.area(), pt.forkId(), Role.CA), pt.groupForks(), false, false);
            addBinding(
                    out,
                    new PointPort(pt.area(), pt.forkId(), Role.SINGLE_LOCK),
                    pt.groupForks(),
                    true,
                    false);
        }
        for (var sec : sections.values()) {
            addBinding(
                    out,
                    new SectionPort(sec.area(), sec.sectionId(), Role.SGA),
                    Set.of(),
                    false,
                    true);
        }
        for (var zone : zones) {
            for (var role :
                    List.of(Role.ZRA, Role.QJA, Role.ZQA, Role.ZDA, Role.ZFA, Role.YZSA)) {
                addBinding(
                        out,
                        zone.port(role),
                        zone.forkIds(),
                        role.maintained(),
                        PortBindingDescriptor.isSealConfirmPort(zone.port(role)));
            }
        }
        for (var bg : blockGates.values()) {
            if (bg.profile().directionCircuit()) {
                for (var role : List.of(Role.YGFA, Role.ZFZA, Role.JFA, Role.FFA)) {
                    if (role == Role.YGFA && !bg.profile().reverseDeparture()) continue;
                    var block = new BlockPort(bg.area(), bg.gateId(), role);
                    addBinding(out, block, Set.of(), role.maintained(),
                            PortBindingDescriptor.isSealConfirmPort(block));
                }
            }
            if (bg.profile().equipment() != StationDesign.BlockEquipment.D64) continue;
            for (var role : List.of(Role.BSA, Role.FUA, Role.SGA, Role.FLA)) {
                if (role == Role.FLA && !bg.profile().axle()) continue;
                if (role == Role.BSA && bg.profile().automaticRequest()) continue;
                addBinding(
                        out,
                        new BlockPort(bg.area(), bg.gateId(), role),
                        Set.of(),
                        false,
                        role == Role.SGA || role == Role.FLA);
            }
        }
        return List.copyOf(out);
    }

    private static void addBinding(
            List<PortBindingDescriptor> out,
            cn.kycraft.kuayue.interlocking.design.StandardPorts.StandardPortId port,
            Set<String> memberForks,
            boolean maintained,
            boolean requiresSeal) {
        out.add(
                new PortBindingDescriptor(
                        port.encode(), port, memberForks, maintained, requiresSeal, List.of(0)));
    }

    /** Validates table completeness and rejects dangling references. */
    public List<String> validate() {
        var errors = new ArrayList<String>();
        if (managedAreas.isEmpty()) errors.add("联锁表缺少管辖图幅");
        for (var r : routes.values()) {
            if (r.id().isBlank()) errors.add("进路 ID 不能为空");
            if (!r.direction().isEmpty() && !r.direction().equals("上行")
                    && !r.direction().equals("下行")) {
                errors.add("进路 " + r.id() + " 行别无效: " + r.direction());
            }
            boolean guiding = r.startPort().role() == Role.YA
                    && "HB".equals(r.targetAspect());
            if ((r.trainRoute() && r.startPort().role() != Role.LA && !guiding)
                    || (!r.trainRoute() && (r.startPort().role() != Role.DA
                    || r.terminalPort().role() != Role.DA
                    || !"B".equals(r.targetAspect())
                    || !r.trackCode().isEmpty()))) {
                errors.add("进路 " + r.id() + " 始端按钮与进路性质不符");
            }
            if (signals.containsKey(r.startPort().signalId()) && signals.get(r.startPort().signalId()).indicationOnly())
                errors.add("进路 " + r.id() + " 始端不能使用只读信号复示");
            if (!signals.containsKey(r.startPort().signalId()))
                errors.add("进路 " + r.id() + " 始端信号机不存在: " + r.startPort().signalId());
            if (!signals.containsKey(r.terminalPort().signalId()))
                errors.add("进路 " + r.id() + " 操作终端不存在: " + r.terminalPort().signalId());
            if (!signals.containsKey(r.actualEndSignalId()))
                errors.add("进路 " + r.id() + " 实际终点信号机不存在: " + r.actualEndSignalId());
            for (var via : r.viaButtons()) {
                try {
                    var port = r.viaPort(via);
                    if (port instanceof SectionPort section && !r.sections().contains(section.sectionId())
                            || port instanceof SignalPort signal && !signals.containsKey(signal.signalId()))
                        errors.add("进路 " + r.name() + " 缺少变通按钮对应的区段或信号机");
                } catch (IllegalArgumentException invalid) {
                    errors.add("进路 " + r.name() + " 的变通按钮无效 " + via);
                }
            }
            InterlockingPlan.repeatedCircuit(r.sections()).ifPresent(section ->
                    errors.add("进路 " + r.id() + " 非连续重复经过轨道区段 " + section));
            if (r.sections().isEmpty()) errors.add("进路 " + r.id() + " 未定义任何区段");
            for (var s : r.sections()) {
                if (!sections.containsKey(s))
                    errors.add("进路 " + r.id() + " 引用不存在的区段: " + s);
            }
            for (var p : r.points().keySet()) {
                if (!points.containsKey(p)) errors.add("进路 " + r.id() + " 引用不存在的道岔: " + p);
            }
            for (var p : r.flankPoints().keySet()) {
                if (!points.containsKey(p))
                    errors.add("进路 " + r.id() + " 引用不存在的防护道岔: " + p);
            }
            for (var p : r.followerPoints().keySet()) {
                if (!points.containsKey(p))
                    errors.add("进路 " + r.id() + " 引用不存在的带动道岔: " + p);
            }
            for (var p : r.flankPoints().entrySet()) {
                if (r.points().containsKey(p.getKey())
                        && !r.points().get(p.getKey()).equals(p.getValue()))
                    errors.add("进路 " + r.id() + " 道岔与防护要求相反: " + p.getKey());
            }
            for (var p : r.followerPoints().entrySet()) {
                Boolean prior = r.points().get(p.getKey());
                if (prior == null) prior = r.flankPoints().get(p.getKey());
                if (prior != null && !prior.equals(p.getValue()))
                    errors.add("进路 " + r.id() + " 道岔与带动要求相反: " + p.getKey());
            }
            var required = r.allRequiredPoints();
            for (var requirement : required.entrySet()) {
                var point = points.get(requirement.getKey());
                if (point == null) continue;
                for (var mate : point.groupForks()) {
                    if (mate.equals(requirement.getKey())) continue;
                    if (!requirement.getValue().equals(required.get(mate)))
                        errors.add("进路 " + r.id() + " 双动成员未同位锁闭: " + mate);
                }
            }
            for (var c : r.explicitConflicts()) {
                if (!routes.containsKey(c))
                    errors.add("进路 " + r.id() + " 引用不存在的敌对进路: " + c);
            }
            for (var check : r.clearance()) {
                if (!sections.containsKey(check.track()))
                    errors.add("进路 " + r.id() + " 缺少超限绝缘邻段 " + check.track());
                if (!check.isolator().isEmpty() && !points.containsKey(check.isolator()))
                    errors.add("进路 " + r.id() + " 缺少隔开道岔 " + check.isolator());
            }
            for (var a : r.approachSections()) {
                if (!sections.containsKey(a))
                    errors.add("进路 " + r.id() + " 引用不存在的接近区段: " + a);
            }
            if (!r.blockGateId().isEmpty() && !blockGates.containsKey(r.blockGateId())) {
                errors.add("进路 " + r.id() + " 引用不存在的站口闭塞门: " + r.blockGateId());
            }
            // Check the actual boundaries again on installation, including hand-authored tables.
            if (r.trainRoute()) {
                var from = blockGates.get(r.startPort().signalId());
                var to = blockGates.get(r.actualEndSignalId());
                var end = signals.get(r.actualEndSignalId());
                if ((end != null && end.entryGate() && to == null)
                        || (to != null && !to.gateId().equals(r.blockGateId()))) {
                    errors.add("进路 " + r.id() + " 未按实际发车站口检查闭塞");
                }
                if (prohibits(from, StationDesign.Use.OUT) || prohibits(to, StationDesign.Use.IN)) {
                    errors.add("进路 " + r.id() + " 未允许反方向运行");
                }
            }
        }
        for (var point : points.values()) {
            for (var section : point.protectedSections()) {
                if (!sections.containsKey(section))
                    errors.add("道岔 " + point.forkId() + " 防护区段不存在: " + section);
            }
            for (var mate : point.groupForks()) {
                var other = points.get(mate);
                if (other == null)
                    errors.add("道岔 " + point.forkId() + " 双动成员不存在: " + mate);
                else if (!point.groupForks().equals(other.groupForks()))
                    errors.add("道岔 " + point.forkId() + " 双动成员分组不一致: " + mate);
            }
        }
        return errors;
    }

    private static boolean prohibits(BlockGateEntry gate, StationDesign.Use opposing) {
        return gate != null && !gate.profile().reverse() && gate.profile().use() == opposing
                && gate.profile().equipment() != StationDesign.BlockEquipment.UNKNOWN;
    }

    /** Convenience helper: checks whether two routes use overlapping physical elements or conflict. */
    public boolean conflicts(RouteEntry a, RouteEntry b) {
        if (a.id().equals(b.id())) return false;
        if (a.explicitConflicts().contains(b.id()) || b.explicitConflicts().contains(a.id()))
            return true;
        if (!Collections.disjoint(a.sections(), b.sections())
                || !Collections.disjoint(a.points().keySet(), b.points().keySet())) return true;
        if (a.startPort().signalId().equals(b.startPort().signalId())) return true;
        if (a.actualEndSignalId().equals(b.actualEndSignalId())) return true;
        var aPts = a.allRequiredPoints();
        var bPts = b.allRequiredPoints();
        for (var e : aPts.entrySet()) {
            Boolean other = bPts.get(e.getKey());
            if (other != null && !other.equals(e.getValue())) return true;
        }
        return false;
    }
}
