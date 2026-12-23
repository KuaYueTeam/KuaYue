package cn.kycraft.kuayue.interlocking.cbi;

import cn.kycraft.kuayue.interlocking.design.InterlockingProject;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.BlockPort;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.PointPort;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.PortBindingDescriptor;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.Role;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.SectionPort;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.SignalPort;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.ZonePort;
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
            String blockGateId) {
        public SignalEntry {
            Objects.requireNonNull(area, "area");
            Objects.requireNonNull(signalId, "signalId");
            name = name == null || name.isBlank() ? signalId : name;
            kind = kind == null ? SignalKind.EXIT : kind;
            lamps = lamps == null ? List.of() : List.copyOf(lamps);
            blockGateId = blockGateId == null ? "" : blockGateId;
        }
    }

    public record PointEntry(
            String area,
            String forkId,
            String name,
            Set<String> groupForks,
            boolean inverted) {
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

    public record ZoneEntry(String area, Set<String> forkIds, String name) {
        public ZoneEntry {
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
            String trackCode) {
        public RouteEntry {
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
        }

        /** All point requirements enforced during locking and continuous re-verification. */
        public Map<String, Boolean> allRequiredPoints() {
            var all = new LinkedHashMap<String, Boolean>(points);
            flankPoints.forEach(all::putIfAbsent);
            followerPoints.forEach(all::putIfAbsent);
            return Collections.unmodifiableMap(all);
        }

        public boolean isDeparture(DeviceTable devices) {
            if (!trainRoute || blockGateId.isEmpty()) return false;
            return blockGateId.equals(actualEndSignalId)
                    || (devices.blockGates().containsKey(blockGateId)
                            && !blockGateId.equals(startPort.signalId()));
        }

        public boolean isArrival(DeviceTable devices) {
            if (!trainRoute || blockGateId.isEmpty()) return false;
            return blockGateId.equals(startPort.signalId())
                    && devices.blockGates().containsKey(blockGateId);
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
            var approaches = findApproachTracks(plan, sigId);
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
                            project.inverted(forkId)));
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
                if (zone.points().isEmpty()) continue;
                var forks = new TreeSet<String>();
                for (var p : zone.points()) {
                    if (table.points.containsKey(p)) forks.add(p);
                }
                if (!forks.isEmpty()) {
                    table.zones.add(new ZoneEntry(area, forks, zone.name()));
                }
            }
        }

        // 6. Populate routes directly from InterlockingPlan.ways + StationDesign.routes.
        var enabled = project.enabledRoutes;
        var wayIds = new ArrayList<String>();
        for (var w : plan.ways.values()) {
            if (w.block() || !plan.managedAreas.contains(w.area())) continue;
            if (enabled.isEmpty() || enabled.contains(w.id())) wayIds.add(w.id());
        }
        Collections.sort(wayIds);

        for (String wayId : wayIds) {
            var w = plan.ways.get(wayId);
            var startSig = table.signals.get(w.from());
            var actualEndSig = table.signals.get(w.to());
            String terminalSigId = plan.terminal(w);
            var terminalSig = table.signals.get(terminalSigId);
            if (startSig == null || actualEndSig == null) continue;
            if (terminalSig == null) terminalSig = actualEndSig;

            boolean train = startSig.kind() != SignalKind.SHUNT;
            Role startRole = train ? Role.LA : Role.DA;
            Role endRole =
                    (terminalSig.kind() == SignalKind.SHUNT || !train) ? Role.DA : Role.LA;

            var startPort = new SignalPort(startSig.area(), startSig.signalId(), startRole);
            var terminalPort =
                    new SignalPort(terminalSig.area(), terminalSig.signalId(), endRole);

            var pts = new LinkedHashMap<String, Boolean>();
            for (var pe : w.points().entrySet()) {
                if (!table.points.containsKey(pe.getKey())) continue;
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
                                    if (table.points.containsKey(k)) flankPts.put(k, v);
                                });
                authored.followers()
                        .forEach(
                                (k, v) -> {
                                    if (table.points.containsKey(k)) followerPts.put(k, v);
                                });
            } else if (project.station != null && project.station.flanks != null) {
                var suggested = project.station.flanks.suggest(w);
                suggested
                        .guards()
                        .forEach(
                                (k, v) -> {
                                    if (table.points.containsKey(k)) flankPts.put(k, v);
                                });
            }

            var conflicts = new TreeSet<String>();
            for (String otherId : wayIds) {
                if (otherId.equals(wayId)) continue;
                if (project.edits.enemies.contains(InterlockingProject.pair(wayId, otherId))) {
                    conflicts.add(otherId);
                }
            }

            var approachSections = findApproachTracks(plan, w.from());
            var routeSections = new ArrayList<String>();
            for (String tid : w.tracks()) {
                if (table.sections.containsKey(tid)) routeSections.add(tid);
            }

            String blockGateId = "";
            if (train) {
                if (table.blockGates.containsKey(w.to())) blockGateId = w.to();
                else if (table.blockGates.containsKey(w.from())) blockGateId = w.from();
            }

            boolean hasReverse = pts.values().stream().anyMatch(normal -> !normal);
            String targetAspect =
                    !train
                            ? "B"
                            : !blockGateId.isEmpty() && blockGateId.equals(w.to())
                                    ? "L"
                                    : hasReverse ? "UU" : "U";
            String trackCode =
                    !train
                            ? ""
                            : "L".equals(targetAspect)
                                    ? "L"
                                    : "UU".equals(targetAspect) ? "UU" : "U";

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
                            List.of(),
                            routeSections,
                            pts,
                            flankPts,
                            followerPts,
                            conflicts,
                            approachSections,
                            targetAspect,
                            blockGateId,
                            trackCode));
        }
        return table;
    }

    private static List<String> findApproachTracks(InterlockingPlan plan, String signalId) {
        String site = plan.sites.get(signalId);
        if (site == null) return List.of();
        var result = new LinkedHashSet<String>();
        var signalPos = plan.devices.get(signalId);
        for (var entry : plan.ends.entrySet()) {
            var ends = entry.getValue();
            if (!site.equals(ends.a()) && !site.equals(ends.b())) continue;
            var span = plan.spans.get(entry.getKey());
            if (span == null || span.track() == null || span.track().isEmpty()) continue;
            if (!plan.managedAreas.contains(span.area())) continue;
            var dev = plan.devices.get(span.track());
            if (dev != null && dev.kind() == Kind.TRACK && !plan.external.contains(span.track())) {
                if (signalPos == null || !span.area().equals(signalPos.area())
                        || plan.areaKinds.get(span.area()) == AreaKind.INTERVAL) {
                    result.add(span.track());
                }
            }
        }
        return List.copyOf(result);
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
        zones.removeIf(z -> z.area().equals(entry.area()) && z.forkIds().equals(entry.forkIds()));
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
        for (var sig : signals.values()) {
            if (sig.kind() == SignalKind.SHUNT) {
                addBinding(out, new SignalPort(sig.area(), sig.signalId(), Role.DA), Set.of(), false, false);
            } else {
                addBinding(out, new SignalPort(sig.area(), sig.signalId(), Role.LA), Set.of(), false, false);
                addBinding(out, new SignalPort(sig.area(), sig.signalId(), Role.DA), Set.of(), false, false);
                if (sig.kind() == SignalKind.ENTRY) {
                    addBinding(out, new SignalPort(sig.area(), sig.signalId(), Role.YA), Set.of(), false, false);
                }
            }
        }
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
                    List.of(Role.ZRA, Role.ZQA, Role.ZDA, Role.ZFA, Role.YZSA, Role.GDA, Role.ZFDA)) {
                addBinding(
                        out,
                        new ZonePort(zone.area(), zone.forkIds(), role),
                        zone.forkIds(),
                        role.maintained(),
                        false);
            }
        }
        for (var bg : blockGates.values()) {
            for (var role : List.of(Role.BSA, Role.FUA, Role.SGA)) {
                addBinding(
                        out,
                        new BlockPort(bg.area(), bg.gateId(), role),
                        Set.of(),
                        false,
                        role == Role.SGA);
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
            if (!signals.containsKey(r.startPort().signalId()))
                errors.add("进路 " + r.id() + " 始端信号机不存在: " + r.startPort().signalId());
            if (!signals.containsKey(r.terminalPort().signalId()))
                errors.add("进路 " + r.id() + " 操作终端不存在: " + r.terminalPort().signalId());
            if (!signals.containsKey(r.actualEndSignalId()))
                errors.add("进路 " + r.id() + " 实际终点信号机不存在: " + r.actualEndSignalId());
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
            for (var c : r.explicitConflicts()) {
                if (!routes.containsKey(c))
                    errors.add("进路 " + r.id() + " 引用不存在的敌对进路: " + c);
            }
            for (var a : r.approachSections()) {
                if (!sections.containsKey(a))
                    errors.add("进路 " + r.id() + " 引用不存在的接近区段: " + a);
            }
            if (!r.blockGateId().isEmpty() && !blockGates.containsKey(r.blockGateId())) {
                errors.add("进路 " + r.id() + " 引用不存在的站口闭塞门: " + r.blockGateId());
            }
        }
        return errors;
    }

    /** Convenience helper: checks whether two routes use overlapping physical elements or conflict. */
    public boolean conflicts(RouteEntry a, RouteEntry b) {
        if (a.id().equals(b.id())) return false;
        if (a.explicitConflicts().contains(b.id()) || b.explicitConflicts().contains(a.id()))
            return true;
        if (!Collections.disjoint(a.sections(), b.sections())) return true;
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
