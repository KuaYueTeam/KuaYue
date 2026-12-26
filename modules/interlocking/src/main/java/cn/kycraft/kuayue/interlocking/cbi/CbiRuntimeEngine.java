package cn.kycraft.kuayue.interlocking.cbi;

import cn.kycraft.kuayue.interlocking.cbi.CbiConditionHooks.EvaluationContext;
import cn.kycraft.kuayue.interlocking.cbi.CbiInterlockingTable.BlockGateEntry;
import cn.kycraft.kuayue.interlocking.cbi.CbiInterlockingTable.RouteEntry;
import cn.kycraft.kuayue.interlocking.cbi.CbiInterlockingTable.ZoneEntry;
import cn.kycraft.kuayue.interlocking.design.ChannelKey.Port;
import cn.kycraft.kuayue.interlocking.design.InterlockingHostEndpoint;
import cn.kycraft.kuayue.interlocking.design.LogicGraph;
import cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;
import cn.kycraft.kuayue.interlocking.design.StandardPorts;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.BlockPort;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.PointPort;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.PortBindingDescriptor;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.Role;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.SectionPort;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.SignalPort;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.StandardPortId;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.ZonePort;
import cn.kycraft.kuayue.interlocking.design.StationDesign;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.BlockSnapshot;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.PointPosition;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.PointSnapshot;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.SectionSnapshot;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.SignalSnapshot;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.StationTelemetrySnapshot;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.ZoneSnapshot;
import cn.kycraft.kuayue.interlocking.design.RailwayOutputs;

import net.minecraft.nbt.*;

import java.util.*;

/**
 * Pure Java deterministic fail-safe CBI interlocking state machine (zero {@link LogicGraph} node
 * bloat, microsecond per-tick execution, zero Minecraft level dependencies).
 *
 * <p>Implements {@link InterlockingHostEndpoint} directly so workstation CBI software interacts with
 * pure CBI identically to a 6502 interface cabinet.
 */
public final class CbiRuntimeEngine implements InterlockingHostEndpoint {
    public static final int TRAIN_APPROACH_RELEASE_TICKS = 3600; // 180 seconds @ 20 tps
    public static final int SHUNT_APPROACH_RELEASE_TICKS = 600; // 30 seconds @ 20 tps
    /** Continuous clearance following ordered passage of a section (3 s at 20 TPS). */
    public static final int SECTION_CLEAR_TICKS = 60;
    public static final int BLOCK_DRIVE_PULSE_TICKS = 60; // 3 seconds @ 20 tps
    public static final int PENDING_START_TIMEOUT_TICKS = 200; // 10 seconds @ 20 tps

    private record PendingStart(SignalPort port, List<String> via, long expiresAtTick, long expiresAtNow) {
        boolean expired(long currentTick, long currentNow) {
            return currentTick >= expiresAtTick || currentNow >= expiresAtNow;
        }
    }

    public enum RoutePhase {
        SELECTING,
        DRIVING_POINTS,
        LOCKED,
        SIGNAL_OPEN,
        RELEASING,
        CANCELLING,
        MANUAL_RELEASING
    }

    public enum SectionReleaseState {
        CLEAR,
        OCCUPIED_PREV,
        OCCUPIED_CURR,
        CLEARED
    }

    public enum PointDrive {
        HOLD,
        NORMAL,
        REVERSE
    }

    public static final class ActiveRoute {
        public final String routeId;
        public RoutePhase phase;
        public final List<String> allSections;
        public final List<String> lockedSections;
        public final Map<String, SectionReleaseState> sectionProgress = new LinkedHashMap<>();
        public final Map<String, Boolean> requiredPoints = new LinkedHashMap<>();
        public int releaseTimerTicks;
        public boolean cancelRequested;
        public boolean signalCommandedOpen;
        public boolean lampFailure;
        public boolean needsReopen;
        private boolean reopenRequested;
        public boolean approachLocked;
        private boolean wasOpen;
        private boolean intrusion;
        private int closedTicks;
        private final Map<String, Integer> clearTicks = new HashMap<>();
        private final Map<String, Boolean> followers = new LinkedHashMap<>();
        public boolean firstSectionReleased;
        public boolean enteredRoute;
        public boolean passageInvalid;
        public String commandedAspect;
        public long startedAtTick;

        ActiveRoute(RouteEntry entry, long startedAtTick, String stop) {
            this.routeId = entry.id();
            this.phase = RoutePhase.SELECTING;
            this.allSections = List.copyOf(entry.sections());
            this.lockedSections = new ArrayList<>(entry.sections());
            for (String sec : entry.sections()) {
                this.sectionProgress.put(sec, SectionReleaseState.CLEAR);
            }
            this.requiredPoints.putAll(entry.allRequiredPoints());
            this.commandedAspect = stop;
            this.startedAtTick = startedAtTick;
        }
    }

    public static final class BlockGateState {
        public final String gateId;
        public final boolean axleRequired;
        // Momentary controls and station locking contacts to the local B1/B2 cabinet.
        public int bsaPulseTicks;
        public int fuaPulseTicks;
        public int sgaPulseTicks;
        public int flaPulseTicks;
        public boolean jsbj;
        public boolean fsbj = true; // Normal ON; drops OFF when departure route is locked
        final EnumMap<Port, Value> line = new EnumMap<>(Port.class);
        private boolean receiveAux, sendAux;
        private long departurePulseUntil;
        private boolean cabinetOnline;

        Value proof(Port port) {
            return line.getOrDefault(port, Value.UNKNOWN);
        }

        boolean automaticDeparture(StationDesign.Profile profile) {
            return !fsbj && proof(Port.LQ1) == Value.OFF && (!profile.directionCircuit()
                    || proof(Port.KXJ) == Value.ON && proof(Port.SEND) == Value.ON
                            && proof(Port.RECEIVE) == Value.OFF);
        }

        String availableAspect(StationDesign.Profile profile) {
            if (proof(Port.CLEAR2) != Value.ON) return "U";
            return profile.equipment() == StationDesign.BlockEquipment.AUTO_FOUR
                    && proof(Port.CLEAR3) != Value.ON ? "LU" : "L";
        }
        public Value permit = Value.UNKNOWN;
        // Sampled contacts from the same cabinet and electrical island.
        public Value approach = Value.UNKNOWN;
        public Value ktxz = Value.UNKNOWN;
        public Value fsbjFb = Value.UNKNOWN;
        public Value ktj = Value.UNKNOWN;
        public Value xzj = Value.UNKNOWN;
        public Value jbdR = Value.UNKNOWN;
        public Value jbdY = Value.UNKNOWN;
        public Value jbdG = Value.UNKNOWN;
        public Value fbdR = Value.UNKNOWN;
        public Value fbdY = Value.UNKNOWN;
        public Value fbdG = Value.UNKNOWN;
        public Value bell = Value.UNKNOWN;
        public Value axleHealthy = Value.UNKNOWN;
        public Value axleClear = Value.UNKNOWN;
        public Value axleOccupied = Value.UNKNOWN;

        BlockGateState(BlockGateEntry entry) {
            this.gateId = entry.gateId();
            this.axleRequired = entry.profile().axle();
        }

        public Value bsaDrive() {
            return Value.of(bsaPulseTicks > 0);
        }

        public Value fuaDrive() {
            return Value.of(fuaPulseTicks > 0);
        }

        public Value sgaDrive() {
            return Value.of(sgaPulseTicks > 0);
        }

        public Value jsbjDrive() {
            return Value.of(jsbj);
        }

        public Value fsbjDrive() {
            return Value.of(fsbj);
        }

        /** Replace every proof together. A disconnected or split cabinet proves nothing. */
        public void receive(BlockSnapshot snapshot) {
            if (snapshot != null && (!gateId.equals(snapshot.gateId()) || !snapshot.online()))
                snapshot = null;
            cabinetOnline = snapshot != null;
            var lamps = snapshot == null ? Map.<String, Value>of() : snapshot.lamps();
            ktj = lamps.getOrDefault("KTJ", Value.UNKNOWN);
            xzj = lamps.getOrDefault("XZJ", Value.UNKNOWN);
            fsbjFb = lamps.getOrDefault("FSBJ_FB", Value.UNKNOWN);
            ktxz = lamps.getOrDefault("KTXZ", Value.UNKNOWN);
            permit = lamps.getOrDefault("PERMIT", Value.UNKNOWN);
            jbdR = lamps.getOrDefault("JBD_R", Value.UNKNOWN);
            jbdY = lamps.getOrDefault("JBD_Y", Value.UNKNOWN);
            jbdG = lamps.getOrDefault("JBD_G", Value.UNKNOWN);
            fbdR = lamps.getOrDefault("FBD_R", Value.UNKNOWN);
            fbdY = lamps.getOrDefault("FBD_Y", Value.UNKNOWN);
            fbdG = lamps.getOrDefault("FBD_G", Value.UNKNOWN);
            bell = snapshot == null ? Value.UNKNOWN : snapshot.bell();
            axleHealthy = snapshot == null ? Value.UNKNOWN : snapshot.axleHealthy();
            axleClear = snapshot == null ? Value.UNKNOWN : snapshot.axleClear();
            axleOccupied = snapshot == null ? Value.UNKNOWN : snapshot.axleOccupied();
        }

        boolean cabinetOnline() {
            return cabinetOnline;
        }

        void dropButtons() {
            bsaPulseTicks = fuaPulseTicks = sgaPulseTicks = flaPulseTicks = 0;
        }

        public boolean departurePermitted() {
            if (ktxz != Value.ON || fsbjFb != Value.ON || permit != Value.ON
                    || ktj != Value.ON || xzj != Value.OFF) return false;
            if (axleRequired) {
                return axleHealthy == Value.ON && axleClear == Value.ON && axleOccupied == Value.OFF;
            }
            return true;
        }
    }

    public record SignalFeedback(Set<String> provedLamps, Value valid, boolean flashingYellow) {
        public static final SignalFeedback UNKNOWN = new SignalFeedback(Set.of(), Value.UNKNOWN, false);

        public SignalFeedback {
            provedLamps =
                    provedLamps == null
                            ? Set.of()
                            : Collections.unmodifiableSet(new TreeSet<>(provedLamps));
            valid = valid == null ? Value.UNKNOWN : valid;
        }

        public boolean hasRedOrBlueProof() {
            if (valid != Value.ON || provedLamps.isEmpty()) return false;
            boolean stop = false;
            for (String lamp : provedLamps) {
                if (lamp.startsWith("H") || lamp.startsWith("A")) stop = true;
                else return false;
            }
            return stop;
        }

        public boolean hasOpenAspectProof() {
            if (valid != Value.ON || provedLamps.isEmpty()) return false;
            for (String lamp : provedLamps) {
                if (lamp.startsWith("H") || lamp.startsWith("A")) return false;
            }
            return true;
        }
    }

    public record PointFeedback(PointPosition position, Value valid, Value locked) {
        public static final PointFeedback UNKNOWN =
                new PointFeedback(PointPosition.UNKNOWN, Value.UNKNOWN, Value.UNKNOWN);

        public PointFeedback {
            position = position == null ? PointPosition.UNKNOWN : position;
            locked = locked == null ? Value.UNKNOWN : locked;
            valid = valid == null ? Value.UNKNOWN : valid;
        }

        public boolean provedAt(boolean normal) {
            if (valid != Value.ON) return false;
            return normal ? position == PointPosition.NORMAL : position == PointPosition.REVERSE;
        }
    }

    private final UUID hostId;
    private final CbiPlan plan;
    private final CbiInterlockingTable table;
    private final CbiConditionHooks hooks;
    private final List<PortBindingDescriptor> descriptors;

    private boolean online = true;
    private long tickCount;
    private String lastReason = "";

    // Runtime state (persisted via save/load)
    private final Map<String, ActiveRoute> activeRoutes = new LinkedHashMap<>();
    private final Map<String, Boolean> latchedControls = new LinkedHashMap<>();
    private final Map<String, BlockGateState> blockGates = new LinkedHashMap<>();

    // Transient per-tick request queue & button selection state
    // Only the latest outstanding command of a desk owns its status line.
    private final Map<UUID, String> requestedByDesk = new HashMap<>();
    private final Map<UUID, ActionResult> routeResults = new HashMap<>();
    private final Set<String> pendingRouteRequests = new TreeSet<>();
    private final Map<UUID, PendingStart> pendingStartByClient = new HashMap<>();
    // A total-lock guide is a manually confirmed lamp request, not a normal route.
    // Only the throat lock survives field loss or reload.
    private final Map<String, ZoneEntry> totalGuides = new LinkedHashMap<>();
    private final Map<String, PointDrive> manualPointTargets = new LinkedHashMap<>();

    // Only healthy readings are stored. A missing reading drops the track relay
    // but cannot prove that a train entered the route.
    private final Map<String, Boolean> sectionShunts = new HashMap<>();
    private final Map<String, PointFeedback> pointFeedback = new HashMap<>();
    private final Map<String, SignalFeedback> signalFeedback = new HashMap<>();
    // Hooks run after resetSafeOutputs(), so capture proof against the command at sampling time.
    private final Map<String, String> provedAspects = new HashMap<>();
    private final Map<String, Value> externalInputs = new HashMap<>();

    // Computed outputs (read by CbiField / tests)
    private final Map<String, PointDrive> pointCommands = new LinkedHashMap<>();
    private final Map<String, String> signalAspectCommands = new LinkedHashMap<>();
    private final Map<String, Boolean> signalOpenCommands = new LinkedHashMap<>();
    private final Map<String, String> trackCodeCommands = new LinkedHashMap<>();
    private final Map<String, String> sectionLockReason = new LinkedHashMap<>();

    private boolean saveDirty = true;

    public CbiRuntimeEngine(UUID hostId, CbiPlan plan) {
        this.hostId = Objects.requireNonNull(hostId, "hostId");
        this.plan = Objects.requireNonNull(plan, "plan");
        this.table = plan.table();
        this.hooks = plan.hooks();
        this.descriptors = plan.portBindings();
        for (var bg : table.blockGates().values()) {
            blockGates.put(bg.gateId(), new BlockGateState(bg));
        }
        resetSafeOutputs();
    }

    public CbiRuntimeEngine(CbiPlan plan) {
        this(UUID.randomUUID(), plan);
    }

    private void resetSafeOutputs() {
        pointCommands.clear();
        for (var forkId : table.points().keySet()) {
            pointCommands.put(forkId, PointDrive.HOLD);
        }
        signalAspectCommands.clear();
        signalOpenCommands.clear();
        for (var sig : table.signals().values()) {
            signalAspectCommands.put(sig.signalId(), sig.stopAspect());
            signalOpenCommands.put(sig.signalId(), false);
        }
        trackCodeCommands.clear();
        for (var secId : table.sections().keySet()) {
            trackCodeCommands.put(secId, "");
        }
    }

    private String stopAspectFor(RouteEntry entry) {
        return table.signals().get(entry.startPort().signalId()).stopAspect();
    }

    // ---- Field sensor input API ----

    public void setOnline(boolean online) {
        if (!online) clearFieldInputs();
        this.online = online;
    }

    /** 无法确定轮轴分路时按轨道电路异常处理。 */
    public void setSectionOccupied(String sectionId, Value occupied) {
        if (occupied == null || occupied == Value.UNKNOWN) setSectionAbnormal(sectionId);
        else setSectionOccupied(sectionId, occupied == Value.ON);
    }

    /** 提交正常轨道电路的轮轴分路输入。 */
    public void setSectionOccupied(String sectionId, boolean occupied) {
        sectionShunts.put(sectionId, occupied);
    }

    void setSectionAbnormal(String sectionId) {
        sectionShunts.remove(sectionId);
    }

    public void setAllSectionsClear() {
        for (var secId : table.sections().keySet()) {
            setSectionOccupied(secId, Value.OFF);
        }
    }

    public void setPointFeedback(String forkId, PointPosition position, Value valid) {
        setPointFeedback(forkId, position, valid, Value.UNKNOWN);
    }

    /** Position and route-lock contacts are sampled independently from the same drive. */
    public void setPointFeedback(String forkId, PointPosition position, Value valid, Value locked) {
        pointFeedback.put(forkId, new PointFeedback(position, valid, locked));
    }

    public void setPointFeedback(String forkId, boolean normal) {
        setPointFeedback(forkId, normal ? PointPosition.NORMAL : PointPosition.REVERSE, Value.ON);
    }

    public void setAllPointsNormal() {
        for (var forkId : table.points().keySet()) {
            setPointFeedback(forkId, true);
        }
    }

    /**
     * An unavailable physical lens is a fault, not the normal delay while a lamp warms up.
     * The route remains locked until the operator retries the start button or cancels.
     */
    void failSignalDrive(String signalId) {
        closeTotalGuide(signalId);
        for (var route : activeRoutes.values()) {
            if (!route.signalCommandedOpen) continue;
            var entry = table.route(route.routeId).orElseThrow();
            if (!entry.startPort().signalId().equals(signalId)) continue;
            observeApproach(route, entry);
            route.lampFailure = true;
            closeForFault(route, entry);
            lastReason = "始端信号故障，恢复后请重复开放 " + entry.name();
            saveDirty = true;
        }
    }

    private void closeForFault(ActiveRoute route, RouteEntry entry) {
        route.signalCommandedOpen = false;
        route.commandedAspect = stopAspectFor(entry);
        route.phase = RoutePhase.LOCKED;
        route.needsReopen = true;
        route.reopenRequested = false;
        String start = entry.startPort().signalId();
        signalOpenCommands.put(start, false);
        signalAspectCommands.put(start, route.commandedAspect);
        for (var id : route.lockedSections) trackCodeCommands.remove(id);
        saveDirty = true;
    }

    public void setSignalFeedback(String signalId, Set<String> provedLamps, Value valid) {
        setSignalFeedback(signalId, provedLamps, valid, false);
    }

    void setSignalFeedback(String signalId, Set<String> provedLamps, Value valid, boolean flashingYellow) {
        signalFeedback.put(signalId, new SignalFeedback(provedLamps, valid, flashingYellow));
        String requested = signalAspectCommand(signalId);
        if (provesCommandedCode(signalId, requested)) provedAspects.put(signalId, requested);
        else provedAspects.remove(signalId);
    }

    /** A repeater has no command of its own. Decode only a complete, proved lamp combination. */
    void observeSignal(String id, Set<String> lamps, boolean flashing, boolean complete) {
        signalFeedback.put(id, new SignalFeedback(lamps, complete ? Value.ON : Value.UNKNOWN, flashing));
        provedAspects.remove(id);
        if (!complete) return;
        for (var aspect : CbiConditionHooks.VALID_ASPECT_CODES) {
            if (provesCommandedCode(id, aspect)) {
                provedAspects.put(id, aspect);
                return;
            }
        }
    }

    public void setSignalRedProved(String signalId) {
        var entry = table.signals().get(signalId);
        String stop = entry == null ? "H" : entry.stopAspect();
        setSignalFeedback(signalId, entry == null ? Set.of()
                : CbiField.lampTargets(entry.lamps(), stop), Value.ON);
    }

    public void setSignalOpenProved(String signalId, String aspect) {
        var entry = table.signals().get(signalId);
        if (entry == null) return;
        var lamps = CbiField.lampTargets(entry.lamps(), aspect);
        setSignalFeedback(signalId, lamps, Value.ON, "UUS".equals(aspect));
    }

    public void setAllSignalsRedProved() {
        for (var sig : table.signals().keySet()) {
            setSignalRedProved(sig);
        }
    }

    public void setExternalInput(String key, Value value) {
        externalInputs.put(key, value == null ? Value.UNKNOWN : value);
    }

    public void setExternalInput(String target, String port, Value value) {
        externalInputs.put(target + "/" + port, value == null ? Value.UNKNOWN : value);
    }

    /** 清除现场输入。区段失去采集后按异常占用防护。 */
    public void clearFieldInputs() {
        for (var route : activeRoutes.values()) {
            if (route.signalCommandedOpen)
                closeForFault(route, table.route(route.routeId).orElseThrow());
            else if ((route.phase == RoutePhase.DRIVING_POINTS || route.phase == RoutePhase.LOCKED)
                    && !route.needsReopen) {
                route.needsReopen = true;
                saveDirty = true;
            }
        }
        invalidatePassageEvidence();
        resetSafeOutputs();
        pendingRouteRequests.clear();
        requestedByDesk.clear();
        routeResults.clear();
        pendingStartByClient.clear();
        manualPointTargets.clear();
        totalGuides.clear();
        sectionShunts.clear();
        pointFeedback.clear();
        signalFeedback.clear();
        provedAspects.clear();
        externalInputs.clear();
        for (var gate : blockGates.values()) {
            // A momentary button cannot remain pressed across a broken field connection.
            if (gate.bsaPulseTicks != 0 || gate.fuaPulseTicks != 0 || gate.sgaPulseTicks != 0)
                saveDirty = true;
            gate.dropButtons();
            gate.approach = Value.UNKNOWN;
            gate.line.clear();
            gate.receiveAux = gate.sendAux = false;
            gate.departurePulseUntil = 0;
            gate.receive(null);
        }
    }

    /** Convenience: simulate instant ideal point movement & lamp echo for unit tests. */
    public void applyIdealFieldEcho() {
        pointCommands.forEach(
                (forkId, drive) -> {
                    if (drive == PointDrive.NORMAL) setPointFeedback(forkId, true);
                    else if (drive == PointDrive.REVERSE) setPointFeedback(forkId, false);
                    var actual = pointFeedbackValue(forkId);
                    setPointFeedback(forkId, actual.position(), actual.valid(),
                            Value.of(isPointRouteLockRequested(forkId)));
                });
        signalAspectCommands.forEach(
                (sigId, aspect) -> {
                    if (Boolean.TRUE.equals(signalOpenCommands.get(sigId))) {
                        setSignalOpenProved(sigId, aspect);
                    } else {
                        setSignalRedProved(sigId);
                    }
                });
    }

    // ---- Read-only state & output accessors ----

    public CbiPlan plan() {
        return plan;
    }

    public CbiInterlockingTable table() {
        return table;
    }

    public long tickCount() {
        return tickCount;
    }

    public String lastReason() {
        return lastReason;
    }

    public boolean isSaveDirty() {
        return saveDirty;
    }

    public void clearSaveDirty() {
        saveDirty = false;
    }

    public Map<String, ActiveRoute> activeRoutes() {
        return Collections.unmodifiableMap(activeRoutes);
    }

    public Optional<ActiveRoute> activeRoute(String routeId) {
        return Optional.ofNullable(activeRoutes.get(routeId));
    }

    public Map<String, Boolean> latchedControls() {
        return Collections.unmodifiableMap(latchedControls);
    }

    public Map<String, BlockGateState> blockGates() {
        return Collections.unmodifiableMap(blockGates);
    }

    public Optional<BlockGateState> blockGate(String gateId) {
        return Optional.ofNullable(blockGates.get(gateId));
    }

    public PointDrive pointCommand(String forkId) {
        return pointCommands.getOrDefault(forkId, PointDrive.HOLD);
    }

    public String signalAspectCommand(String signalId) {
        var entry = table.signals().get(signalId);
        return signalAspectCommands.getOrDefault(
                signalId, entry == null ? "H" : entry.stopAspect());
    }

    public boolean isSignalCommandedOpen(String signalId) {
        return Boolean.TRUE.equals(signalOpenCommands.get(signalId));
    }

    public String trackCode(String sectionId) {
        return trackCodeCommands.getOrDefault(sectionId, "");
    }

    /**
     * Returns proved cab code by surveyed running direction for one section. Unknown direction
     * never produces a physical output. Call after {@link #tick()} for the current output frame.
     */
    public Map<String, String> trackCodes(String sectionId) {
        String code = trackCode(sectionId);
        if (code.isEmpty()) return Map.of();
        for (var ar : activeRoutes.values()) {
            if (!ar.lockedSections.contains(sectionId) || !ar.signalCommandedOpen) continue;
            var entry = table.route(ar.routeId).orElse(null);
            if (entry == null || !entry.trainRoute()) continue;
            if ("上行".equals(entry.direction()) || "下行".equals(entry.direction())) {
                return Map.of(entry.direction(), code);
            }
        }
        return Map.of();
    }

    public boolean isSectionLocked(String sectionId) {
        for (var ar : activeRoutes.values()) {
            if (ar.lockedSections.contains(sectionId)) return true;
        }
        return false;
    }

    public boolean isPointSingleLocked(String forkId) {
        var pt = table.points().get(forkId);
        if (pt == null) return false;
        for (var member : pt.groupForks()) {
            var key = new PointPort(pt.area(), member, Role.SINGLE_LOCK).encode();
            if (Boolean.TRUE.equals(latchedControls.get(key))) return true;
        }
        return false;
    }

    public boolean isPointSectionLocked(String forkId) {
        for (var ar : activeRoutes.values()) {
            if (routeStillLocksPoint(ar, forkId)) return true;
        }
        return false;
    }

    /** Whether the physical point motor should hold a route lock this tick. */
    public boolean isPointRouteLockRequested(String forkId) {
        return (isPointSectionLocked(forkId) || isPointGuidingLocked(forkId))
                && pointCommand(forkId) == PointDrive.HOLD;
    }

    public boolean isZoneGuidingLocked(String area, Set<String> forkIds) {
        var matches = table.zones().stream().filter(z -> z.area().equals(area) && z.forkIds().equals(forkIds)).toList();
        return matches.size() == 1 && isZoneGuidingLocked(matches.getFirst());
    }

    private boolean isZoneGuidingLocked(ZoneEntry zone) {
        return Boolean.TRUE.equals(latchedControls.get(zone.port(Role.YZSA).encode()));
    }

    private boolean startsIn(ZoneEntry z, RouteEntry route) {
        if (!z.area().equals(route.area())) return false;
        if (!z.zoneId().isEmpty()) return z.signals().contains(route.startPort().signalId());
        // A hand-built table can omit survey members. Never guess between two candidate throats.
        var candidates = table.zones().stream().filter(other -> other.area().equals(route.area())).toList();
        if (candidates.size() == 1) return true;
        var matching = candidates.stream().filter(other ->
                !Collections.disjoint(other.forkIds(), route.points().keySet())).toList();
        return matching.size() == 1 && z.equals(matching.getFirst());
    }

    private ZoneEntry zoneFor(ZonePort port) {
        return table.zones().stream().filter(z -> z.port(port.role()).equals(port)).findFirst().orElse(null);
    }

    public boolean isPointGuidingLocked(String forkId) {
        for (var zone : table.zones()) {
            if (zone.forkIds().contains(forkId)
                    && isZoneGuidingLocked(zone)) {
                return true;
            }
        }
        return false;
    }

    /** 供防护条件使用。轨道电路异常和实际分路都使占用接点闭合。 */
    public Value sectionOccupiedValue(String sectionId) {
        return Value.of(sectionShunts.getOrDefault(sectionId, true));
    }

    private boolean trainDetected(String sectionId) {
        return Boolean.TRUE.equals(sectionShunts.get(sectionId));
    }

    public PointFeedback pointFeedbackValue(String forkId) {
        return pointFeedback.getOrDefault(forkId, PointFeedback.UNKNOWN);
    }

    public SignalFeedback signalFeedbackValue(String signalId) {
        return signalFeedback.getOrDefault(signalId, SignalFeedback.UNKNOWN);
    }

    // ---- Direct command API (also used by InterlockingHostEndpoint) ----

    public ActionResult requestRoute(String routeId) {
        return requestRoute(routeId, null);
    }

    private ActionResult requestRoute(String routeId, UUID desk) {
        if (desk != null) discardRouteResult(desk);
        if (!table.routes().containsKey(routeId)) {
            return ActionResult.reject("未找到进路: " + routeId);
        }
        if (desk != null) requestedByDesk.put(desk, routeId);
        pendingRouteRequests.add(routeId);
        return ActionResult.ok("进路请求已提交: " + routeId);
    }

    public ActionResult cancelRoute(String routeId) {
        return cancelRouteInternal(routeId, true, RoutePhase.CANCELLING);
    }

    public ActionResult cancelRoute(String routeId, boolean manualRelease) {
        return cancelRouteInternal(
                routeId,
                manualRelease,
                manualRelease ? RoutePhase.MANUAL_RELEASING : RoutePhase.CANCELLING);
    }

    private ActionResult cancelRouteInternal(
            String routeId, boolean allowApproachTimer, RoutePhase targetPhase) {
        var ar = activeRoutes.get(routeId);
        var entry = table.route(routeId).orElse(null);
        if (ar == null || entry == null) {
            return ActionResult.reject("进路未锁闭: " + routeId);
        }
        if (ar.phase == RoutePhase.CANCELLING || ar.phase == RoutePhase.MANUAL_RELEASING) {
            return ActionResult.reject("进路正在延时解锁，严禁中断");
        }
        if (ar.phase == RoutePhase.RELEASING)
            return ActionResult.reject("已分段解锁，不能再整条取消");
        if (entry.guiding()) {
            closeForFault(ar, entry);
            if (!allowApproachTimer) return ActionResult.reject("已关闭引导信号，须人工确认解锁");
            ar.cancelRequested = true;
            ar.phase = RoutePhase.MANUAL_RELEASING;
            return ActionResult.ok("已办理引导人工解锁，等待关闭及车列出清");
        }
        if (ar.enteredRoute) {
            return ActionResult.reject("列车已进入进路，不能整条取消");
        }
        observeApproach(ar, entry);
        // Dropping the signal is independent of whether the route can be released.
        closeForFault(ar, entry);
        if (ar.approachLocked && !allowApproachTimer) {
            return ActionResult.reject("已关闭信号，进路保留接近锁闭，请办理总人解");
        }
        ar.cancelRequested = true;
        ar.phase = targetPhase;
        ar.releaseTimerTicks = ar.approachLocked ? releaseDelay(entry) : 0;
        if (ar.releaseTimerTicks == 0 && hasRedProof(entry.startPort().signalId())
                && allLockedSectionsClear(ar)) {
            releaseWholeRoute(ar, entry);
            return ActionResult.ok("已取消解锁");
        }
        return ActionResult.ok(ar.approachLocked ? "已请求人工延时解锁" : "等待关闭证明及进路空闲");
    }

    private static int releaseDelay(RouteEntry entry) {
        return entry.trainRoute() && !entry.shortRelease()
                ? TRAIN_APPROACH_RELEASE_TICKS : SHUNT_APPROACH_RELEASE_TICKS;
    }

    private void observeApproach(ActiveRoute ar, RouteEntry entry) {
        if (!ar.wasOpen || ar.firstSectionReleased || ar.approachLocked) return;
        if ((ar.signalCommandedOpen || ar.cancelRequested || !hasRedProof(entry.startPort().signalId()))
                && isApproachOccupied(entry)) {
            ar.approachLocked = true;
            ar.closedTicks = 0;
            saveDirty = true;
        }
    }

    private boolean aheadOfTrain(ActiveRoute ar, String target) {
        // Inspect the original itinerary even after individual sections have been released.
        for (String id : ar.allSections) {
            if (id.equals(target)) return false;
            if (!ar.lockedSections.contains(id)) continue;
            if (sectionOccupiedValue(id) != Value.OFF) return true;
            // A gap in shunting cannot prove the train has passed this section.
            // Resolve the residual lock at the rear first, using the same sealed procedure.
            if (ar.enteredRoute && ar.sectionProgress.get(id) != SectionReleaseState.OCCUPIED_CURR)
                return true;
        }
        return false;
    }

    ActionResult triggerSectionFaultRelease(String sectionId, boolean confirmed) {
        if (!table.sections().containsKey(sectionId)) {
            return ActionResult.reject("未找到区段: " + sectionId);
        }
        if (!confirmed) {
            return ActionResult.confirm("区段故障解锁属于破封操作，请二次确认");
        }
        Value occ = sectionOccupiedValue(sectionId);
        if (occ != Value.OFF) {
            return ActionResult.reject("目标区段非空闲或异常，拒绝故障解锁");
        }
        // Verify red proof on every active route locking this section before releasing anything.
        var affected = new ArrayList<ActiveRoute>();
        for (var ar : activeRoutes.values()) {
            if (ar.lockedSections.contains(sectionId)) {
                var entry = table.route(ar.routeId).orElse(null);
                if (entry == null || !hasRedProof(entry.startPort().signalId())) {
                    return ActionResult.reject("始端信号机尚未取得红灯关闭证明，拒绝区段故障解锁");
                }
                if (entry.guiding()) return ActionResult.reject("引导进路须办理引导人工解锁");
                if (ar.signalCommandedOpen || (ar.approachLocked && ar.closedTicks < releaseDelay(entry))
                        || ar.releaseTimerTicks > 0)
                    return ActionResult.reject("信号尚在开放或接近锁闭禁解时间未满");
                if (aheadOfTrain(ar, sectionId))
                    return ActionResult.reject("不能解锁车列前方区段");
                affected.add(ar);
            }
        }
        if (affected.isEmpty()) {
            return ActionResult.reject("该区段当前无锁闭");
        }
        for (var ar : affected) {
            var entry = table.route(ar.routeId).orElseThrow();
            ar.signalCommandedOpen = false;
            ar.commandedAspect = stopAspectFor(entry);
            // A partially released route can no longer prove the original path.
            ar.phase = RoutePhase.RELEASING;
            ar.passageInvalid = true;
            ar.lockedSections.remove(sectionId);
            ar.sectionProgress.put(sectionId, SectionReleaseState.CLEARED);
            if (ar.lockedSections.isEmpty()) {
                activeRoutes.remove(ar.routeId);
                onRouteFullyReleased(entry);
            }
        }
        saveDirty = true;
        return ActionResult.ok("已破封故障解锁区段: " + sectionId);
    }

    /** Current physical CBI output to one input of the adjacent block cabinet. */
    public Value cabinetDrive(String gateId, String pin) {
        var entry = table.blockGates().get(gateId);
        var state = blockGates.get(gateId);
        if (entry == null || state == null || !hostOnline()) return Value.UNKNOWN;
        var shunted = sectionShunts.get(entry.firstArrivalSectionId());
        return switch (pin) {
            case "#bsa" -> state.bsaDrive();
            case "#fua" -> state.fuaDrive();
            case "#sga" -> state.sgaDrive();
            case "#fla" -> Value.of(state.flaPulseTicks > 0);
            case "#fsbjClear" -> state.fsbjDrive();
            case "#lock" -> state.fsbjDrive().inverse();
            case "#jsbjHold", "#jsbjSet" -> state.jsbjDrive();
            case "#approach" -> {
                if (entry.approachSections().isEmpty()) yield state.approach;
                if (entry.approachSections().stream().anyMatch(this::trainDetected)) yield Value.ON;
                yield sectionShunts.keySet().containsAll(entry.approachSections()) ? Value.OFF : Value.UNKNOWN;
            }
            case "#gd" -> Value.of(Boolean.FALSE.equals(shunted));
            case "#firstOcc" -> Value.of(Boolean.TRUE.equals(shunted));
            default -> Value.UNKNOWN;
        };
    }

    private boolean held(BlockGateEntry gate, Role role) {
        var port = new BlockPort(gate.area(), gate.gateId(), role);
        return Boolean.TRUE.equals(latchedControls.get(port.encode()));
    }

    Value lineOutput(String id, Port port) {
        var gate = table.blockGates().get(id);
        var state = blockGates.get(id);
        return switch (port) {
            case FAJ -> Value.of(tickCount < state.departurePulseUntil);
            case FSJ -> state.fsbjDrive();
            case DIR -> Value.of(gate.profile().use() == StationDesign.Use.IN);
            case ALLOW_CHANGE -> Value.of(held(gate, Role.YGFA));
            case TOTAL_AUX -> Value.of(held(gate, Role.ZFZA));
            case RECEIVE_AUX -> Value.of(state.receiveAux);
            case SEND_AUX -> Value.of(state.sendAux);
            default -> evaluationContext().read(id, port.indication());
        };
    }

    public ActionResult triggerBlockButton(String gateId, Role role, boolean confirmed) {
        var state = blockGates.get(gateId);
        if (state == null) {
            return ActionResult.reject("未找到站口闭塞门: " + gateId);
        }
        var gate = table.blockGates().get(gateId);
        if (gate.profile().directionCircuit()) {
            if (role != Role.JFA && role != Role.FFA) return ActionResult.reject("本站口无此操作");
            if (!held(gate, Role.ZFZA)) return ActionResult.reject("请先按下总辅助");
            if (!confirmed) return ActionResult.confirm("已核实区间空闲，确认破封办理辅助改方？");
            state.receiveAux = role == Role.JFA;
            state.sendAux = role == Role.FFA;
            return ActionResult.ok("已办理辅助改方，请与邻站配合");
        }
        if (role == Role.FLA) {
            if (!state.axleRequired) return ActionResult.reject("本站口未设计计轴设备");
            if (!confirmed) return ActionResult.confirm("已人工确认列车完整到达、区间无车，破封办理计轴复零？");
            if (state.axleHealthy == Value.ON && state.axleOccupied == Value.ON)
                return ActionResult.reject("计轴有效占用，不能复零");
            boolean dual = table.blockGates().get(gateId).profile().automaticRequest();
            if (state.flaPulseTicks > 0) return ActionResult.reject("本站复零按钮尚未复位");
            state.flaPulseTicks = dual ? StandardPorts.AXLE_RESET_WINDOW_TICKS : BLOCK_DRIVE_PULSE_TICKS;
            return ActionResult.ok(dual ? "已按下计轴复零，两站须在 13 秒内分别办理" : "已发出计轴复零请求");
        }
        if (role == Role.SGA && !confirmed) {
            return ActionResult.confirm("闭塞事故按钮 SGA 属于破封操作，请二次确认");
        }
        switch (role) {
            case BSA -> state.bsaPulseTicks = BLOCK_DRIVE_PULSE_TICKS;
            case FUA -> state.fuaPulseTicks = BLOCK_DRIVE_PULSE_TICKS;
            case SGA -> state.sgaPulseTicks = BLOCK_DRIVE_PULSE_TICKS;
            default -> {
                return ActionResult.reject("不支持的闭塞按钮角色: " + role);
            }
        }
        saveDirty = true;
        return ActionResult.ok("已向 64D 闭塞柜发送 " + role.name() + " 60 tick 驱动脉冲");
    }

    // ---- Deterministic per-tick kernel ----

    public void tick() {
        tickCount++;
        pendingStartByClient.values().removeIf(p -> tickCount >= p.expiresAtTick());
        resetSafeOutputs();
        if (!online) {
            // Fail-safe: keep all locks and latches intact, hold all signals closed.
            tickBlockPulses();
            return;
        }

        // 1. Drain route requests in deterministic order with atomic all-or-nothing allocation.
        if (!pendingRouteRequests.isEmpty()) {
            var batch = List.copyOf(pendingRouteRequests);
            pendingRouteRequests.clear();
            for (String routeId : batch) {
                boolean existing = activeRoutes.containsKey(routeId);
                tryAllocateRouteAtomic(routeId);
                var allocated = activeRoutes.get(routeId);
                var result = !existing && allocated != null
                        ? ActionResult.ok(lastReason) : ActionResult.reject(lastReason);
                requestedByDesk.entrySet().removeIf(request -> {
                    if (!routeId.equals(request.getValue())) return false;
                    routeResults.put(request.getKey(), result);
                    return true;
                });
            }
        }

        // 2. Step every active route (iterate snapshot to permit clean removal on release).
        var currentIds = List.copyOf(activeRoutes.keySet());
        for (String routeId : currentIds) {
            var ar = activeRoutes.get(routeId);
            var entry = table.route(routeId).orElse(null);
            if (ar == null || entry == null) continue;
            stepActiveRoute(ar, entry);
        }

        // 3. Emit safe point drive commands, signal aspect commands, and cab-signal codes.
        // First apply un-locked manual point moves until feedback proves the requested position.
        var manualIt = manualPointTargets.entrySet().iterator();
        while (manualIt.hasNext()) {
            var e = manualIt.next();
            String forkId = e.getKey();
            PointDrive drive = e.getValue();
            // A double switch is one command. Loss of clearance on either member cancels
            // both targets, so clearing the track cannot restart an abandoned manual move.
            if (drive == PointDrive.HOLD || !manualPointProblem(forkId).isEmpty()) {
                manualIt.remove();
                continue;
            }
            boolean wantNormal = drive == PointDrive.NORMAL;
            if (pointFeedbackValue(forkId).provedAt(wantNormal)) {
                manualIt.remove();
            } else {
                pointCommands.put(forkId, drive);
            }
        }
        for (var ar : activeRoutes.values()) {
            var entry = table.route(ar.routeId).orElse(null);
            if (entry == null) continue;
            if (ar.phase == RoutePhase.DRIVING_POINTS && !ar.lampFailure
                    && allLockedSectionsClear(ar)
                    && clearanceProved(entry)
                    && allPointSectionsClear(ar)
                    && !routeGuidingLocked(ar)) {
                for (var pe : ar.requiredPoints.entrySet()) {
                    if (isPointSingleLocked(pe.getKey())
                            || pointLockedByAnotherRoute(ar, pe.getKey())) continue;
                    manualPointTargets.remove(pe.getKey());
                    pointCommands.put(pe.getKey(), pe.getValue() ? PointDrive.NORMAL : PointDrive.REVERSE);
                }
            }
            String startSig = entry.startPort().signalId();
            if (ar.signalCommandedOpen && ar.phase == RoutePhase.SIGNAL_OPEN) {
                signalAspectCommands.put(startSig, ar.commandedAspect);
                signalOpenCommands.put(startSig, true);
                // Cab-signal coding ONLY when real lamp feedback proves the commanded aspect!
                if (entry.trainRoute() && !entry.guiding() && provesCommandedCode(startSig, ar.commandedAspect)) {
                    for (String sec : ar.lockedSections) {
                        var graph = hooks.forDevice(sec).trackCode();
                        String code = graph == null ? automaticDefault(entry,
                                deriveTrackCode(entry, ar.commandedAspect))
                                : CbiConditionHooks.evaluateCode(graph, evaluationContext(), entry.direction());
                        if (!code.isEmpty()) trackCodeCommands.put(sec, code);
                    }
                }
            } else {
                signalAspectCommands.put(startSig, stopAspectFor(entry));
                signalOpenCommands.put(startSig, false);
            }
        }

        // A follower is a one-shot request, subordinate to every mandatory or manual move.
        for (var ar : activeRoutes.values()) {
            if (ar.enteredRoute || ar.intrusion || ar.needsReopen || ar.cancelRequested) ar.followers.clear();
            ar.followers.entrySet().removeIf(move -> {
                String id = move.getKey();
                if (pointCommand(id) != PointDrive.HOLD || !manualPointProblem(id).isEmpty()
                        || pointFeedbackValue(id).provedAt(move.getValue())) return true;
                pointCommands.put(id, move.getValue() ? PointDrive.NORMAL : PointDrive.REVERSE);
                return false;
            });
        }

        updateTotalGuides();
        // 4. Update 64D block drive pulses & #JSBJ / #FSBJ outputs.
        updateBlockOutputs();
        tickBlockPulses();
    }

    private void tryAllocateRouteAtomic(String routeId) {
        var entry = table.route(routeId).orElse(null);
        if (entry == null) return;
        if (activeRoutes.containsKey(routeId)) {
            lastReason = "进路已激活: " + routeId;
            return;
        }
        var reqPts = expandedRequiredPoints(entry);
        if (reqPts == null) {
            lastReason = "双动道岔要求位置矛盾: " + routeId;
            return;
        }
        // Check explicit conflicts, overlapping sections, conflicting points, shared endpoints.
        for (var existing : activeRoutes.values()) {
            var other = table.route(existing.routeId).orElse(null);
            if (other == null) continue;
            if (conflictsWithActiveRoute(entry, other, existing)) {
                lastReason = "敌对/冲突进路已锁闭: " + other.id();
                return;
            }
        }
        // An occupied or failed track can call for guiding. Never convert a point
        // through that failure. The operator must first establish the required position.
        if (entry.guiding() && (!hasRedProof(entry.startPort().signalId())
                || reqPts.entrySet().stream().anyMatch(p ->
                        !pointFeedbackValue(p.getKey()).provedAt(p.getValue())))) {
            lastReason = "引导需红灯证明及经由、防护道岔位置正确";
            return;
        }
        if (!entry.guiding()) for (String secId : entry.sections()) {
            if (sectionOccupiedValue(secId) != Value.OFF) {
                lastReason = "区段占用或异常: " + secId;
                return;
            }
        }
        if (!clearanceProved(entry)) {
            lastReason = "超限绝缘邻段未空闲且未隔开";
            return;
        }
        // Check single-locked points do not block required movement.
        for (var pe : reqPts.entrySet()) {
            if (!entry.guiding() && !pointSectionsClear(pe.getKey())) {
                lastReason = "道岔所属区段占用或异常: " + pe.getKey();
                return;
            }
            if (isPointSingleLocked(pe.getKey())
                    && !pointFeedbackValue(pe.getKey()).provedAt(pe.getValue())) {
                lastReason = "道岔已单锁且不在要求位置: " + pe.getKey();
                return;
            }
        }
        // Check throat guiding total lock blocks normal route selection.
        for (var zone : table.zones()) {
            if (isZoneGuidingLocked(zone)
                    && routeTouchesZone(entry.area(), entry.sections(), reqPts.keySet(), zone)) {
                lastReason = "咽喉引导总锁已锁闭";
                return;
            }
        }
        // Evaluate stage LogicGraph hooks strictly ANDed with kernel.
        var ctx = evaluationContext();
        var routeHooks = hooks.forRoute(routeId);
        if (CbiConditionHooks.evaluatePermission(routeHooks.canSelect(), ctx) != Value.ON) {
            lastReason = "选路 Hook 未许可: " + routeId;
            return;
        }
        if (CbiConditionHooks.evaluatePermission(routeHooks.canLock(), ctx) != Value.ON) {
            lastReason = "锁闭 Hook 未许可: " + routeId;
            return;
        }

        if (signalFeedbackValue(entry.startPort().signalId()).valid() != Value.ON) {
            lastReason = "始端信号机失联，不能办理 " + entry.name();
            return;
        }
        // All checks passed -> commit lock atomically.
        var ar = new ActiveRoute(entry, tickCount, stopAspectFor(entry));
        ar.requiredPoints.clear();
        ar.requiredPoints.putAll(reqPts);
        ar.followers.putAll(entry.followerPoints());
        ar.phase = allPointsProved(ar) ? RoutePhase.LOCKED : RoutePhase.DRIVING_POINTS;
        if (entry.isDeparture(table)) {
            var bg = blockGates.get(entry.blockGateId());
            if (bg != null) {
                bg.fsbj = false;
                if (table.blockGates().get(bg.gateId).profile().directionCircuit())
                    bg.departurePulseUntil = tickCount + 3 * 20;
            }
        }
        activeRoutes.put(routeId, ar);
        saveDirty = true;
        lastReason = (ar.phase == RoutePhase.DRIVING_POINTS ? "道岔转换中 " : "已锁闭进路 ") + routeId;
    }

    private void stepActiveRoute(ActiveRoute ar, RouteEntry entry) {
        String startSig = entry.startPort().signalId();
        String stopAspect = stopAspectFor(entry);
        if (entry.guiding()) {
            if (ar.cancelRequested) {
                if (hasRedProof(startSig) && ar.lockedSections.stream().noneMatch(this::trainDetected))
                    releaseWholeRoute(ar, entry);
                return;
            }
            if (ar.wasOpen && trainDetected(ar.lockedSections.getFirst())) {
                closeForFault(ar, entry);
                ar.enteredRoute = true;
                return;
            }
        }
        boolean alreadyLocked = ar.approachLocked;
        observeApproach(ar, entry);
        observeUnenteredOrder(ar);
        boolean closed = !ar.signalCommandedOpen && hasRedProof(startSig);
        boolean clear = allLockedSectionsClear(ar);
        if (ar.approachLocked) {
            int delay = releaseDelay(entry);
            ar.closedTicks = closed ? Math.min(delay, ar.closedTicks + 1) : 0;
        }
        boolean cancelling = ar.phase == RoutePhase.CANCELLING || ar.phase == RoutePhase.MANUAL_RELEASING;
        if (!entry.guiding() && ar.phase != RoutePhase.RELEASING
                && !ar.enteredRoute && !ar.lockedSections.isEmpty()
                && trainDetected(ar.lockedSections.getFirst())) {
            if (!ar.wasOpen) {
                // An intrusion does not establish a train passage. A motor already on its
                // holding circuit finishes its stroke independently of the route selection.
                ar.intrusion = true;
                ar.needsReopen = true;
                ar.phase = RoutePhase.LOCKED;
                ar.cancelRequested = false;
                saveDirty = true;
                return;
            }
            ar.enteredRoute = true;
            ar.signalCommandedOpen = false;
            ar.commandedAspect = stopAspect;
            ar.phase = RoutePhase.RELEASING;
            ar.releaseTimerTicks = 0;
            saveDirty = true;
        } else if (cancelling) {
            if (ar.approachLocked) {
                if (!alreadyLocked || !clear || !closed) ar.releaseTimerTicks = releaseDelay(entry);
                else if (ar.releaseTimerTicks > 0) ar.releaseTimerTicks--;
                saveDirty = true;
            }
            if (ar.releaseTimerTicks == 0 && closed && clear) releaseWholeRoute(ar, entry);
            return;
        }

        // A missing head during selection must not leave behind an automatic opening request.
        if ((ar.phase == RoutePhase.DRIVING_POINTS || ar.phase == RoutePhase.LOCKED)
                && signalFeedbackValue(startSig).valid() != Value.ON && !ar.needsReopen) {
            ar.needsReopen = true;
            saveDirty = true;
        }
        if (ar.phase == RoutePhase.DRIVING_POINTS) {
            ar.signalCommandedOpen = false;
            ar.commandedAspect = stopAspect;
            // Ensure sections remain clear while points are moving.
            if (ar.lampFailure || !allLockedSectionsClear(ar) || !clearanceProved(entry)) {
                return;
            }
            if (!routeGuidingLocked(ar) && allPointSectionsClear(ar) && allPointsProved(ar)) {
                ar.phase = RoutePhase.LOCKED;
                saveDirty = true;
            }
            return;
        }

        if (ar.phase == RoutePhase.RELEASING) {
            ar.signalCommandedOpen = false;
            ar.commandedAspect = stopAspect;
            stepThreePointRelease(ar, entry);
            return;
        }

        // LOCKED or SIGNAL_OPEN: continuous per-tick re-verification!
        boolean retry = ar.reopenRequested;
        ar.reopenRequested = false;
        if (ar.needsReopen && !retry) return;
        boolean safe = (!ar.lampFailure || retry) && !routeGuidingLocked(ar)
                && allLocksProved(ar) && signalFeedbackValue(startSig).valid() == Value.ON
                && (ar.signalCommandedOpen || hasRedProof(startSig))
                && allPointsProved(ar)
                && (entry.guiding() ? signalFeedbackValue(startSig).provedLamps().contains("H")
                        : allPointSectionsClear(ar) && allLockedSectionsClear(ar) && clearanceProved(entry));
        if (safe && entry.isDeparture(table)) {
            var bgEntry = table.blockGates().get(entry.blockGateId());
            if (bgEntry == null) {
                safe = false;
            } else {
                var profile = bgEntry.profile();
                var bg = blockGates.get(entry.blockGateId());
                safe = profile.problem().isEmpty()
                        && (profile.use() != StationDesign.Use.IN || profile.reverse());
                safe &= switch (profile.equipment()) {
                    case D64 -> bg != null && bg.departurePermitted();
                    // 64F permission is not currently sampled from a cabinet. Fail closed.
                    case F64, UNKNOWN -> false;
                    case AUTO_THREE, AUTO_FOUR -> bg != null && bg.automaticDeparture(profile);
                };
            }
        }
        var ctx = evaluationContext();
        var routeHooks = hooks.forRoute(ar.routeId);
        if (safe
                && CbiConditionHooks.evaluatePermission(routeHooks.canOpenAndHoldSignal(), ctx)
                        != Value.ON) {
            safe = false;
        }
        if (safe) {
            // Check device-level hook on start signal as well.
            var sigHooks = hooks.forDevice(startSig);
            if (CbiConditionHooks.evaluatePermission(sigHooks.canOpenAndHoldSignal(), ctx)
                    != Value.ON) {
                safe = false;
            }
        }

        if (!safe) {
            // Safety law: IMMEDIATELY close signal, NEVER release route lock!
            if (ar.signalCommandedOpen || ar.phase == RoutePhase.SIGNAL_OPEN) {
                closeForFault(ar, entry);
            }
            return;
        }

        // Determine display aspect (apply aspectOverride hooks if configured).
        String aspect = automaticDefault(entry, entry.targetAspect());
        var routeOverride =
                CbiConditionHooks.evaluateAspectOverride(
                        routeHooks.aspectOverride(), ctx, stopAspect);
        // A configured graph selects its first matching row. There is no total order on
        // indications for different routes. A stop from either graph remains a veto.
        if (routeOverride.isPresent()) aspect = routeOverride.get();
        if (!"H".equals(aspect) && !"A".equals(aspect)) {
            aspect = CbiConditionHooks.evaluateAspectOverride(
                    hooks.forDevice(startSig).aspectOverride(), ctx, stopAspect).orElse(aspect);
        }
        if ("HB".equals(aspect) != (entry.startPort().role() == Role.YA)
                || "B".equals(aspect) && entry.trainRoute()
                || !entry.trainRoute() && !"B".equals(aspect)
                || "H".equals(aspect) || "A".equals(aspect)) aspect = stopAspect;
        boolean isStop = "H".equals(aspect) || "A".equals(aspect);
        if (isStop && ar.signalCommandedOpen) {
            closeForFault(ar, entry);
            return;
        }
        if (!isStop && retry) {
            if (!isApproachOccupied(entry)) ar.approachLocked = false;
            ar.needsReopen = false;
            ar.lampFailure = false;
        }
        var nextPhase = isStop ? RoutePhase.LOCKED : RoutePhase.SIGNAL_OPEN;
        boolean nextOpen = !isStop;
        if (!Objects.equals(ar.commandedAspect, aspect)
                || ar.signalCommandedOpen != nextOpen
                || ar.phase != nextPhase) {
            ar.commandedAspect = aspect;
            ar.signalCommandedOpen = nextOpen;
            if (nextOpen) {
                ar.wasOpen = true;
                ar.closedTicks = 0;
                observeApproach(ar, entry);
            }
            ar.phase = nextPhase;
            saveDirty = true;
        }
    }

    private void stepThreePointRelease(ActiveRoute ar, RouteEntry entry) {
        if (ar.lockedSections.isEmpty()) {
            activeRoutes.remove(ar.routeId);
            onRouteFullyReleased(entry);
            saveDirty = true;
            return;
        }
        var ctx = evaluationContext();
        var routeHooks = hooks.forRoute(ar.routeId);

        // A later section cannot become occupied before its still-locked predecessor. Such an
        // observation cannot establish the identity or direction of the train; require sealed
        // fault release rather than treating a later overlap as fresh three-point evidence.
        for (int i = 1; i < ar.lockedSections.size(); i++) {
            String previous = ar.lockedSections.get(i - 1);
            String current = ar.lockedSections.get(i);
            if (trainDetected(current)
                    && sectionOccupiedValue(previous) == Value.OFF
                    && ar.sectionProgress.getOrDefault(previous, SectionReleaseState.CLEAR)
                            != SectionReleaseState.OCCUPIED_CURR) {
                ar.passageInvalid = true;
                saveDirty = true;
            }
        }
        if (ar.passageInvalid) return;

        // A missing sample breaks the continuity of the three-point proof. Likewise a train
        // leaving a section before reaching the next one cannot later resume the old proof.
        if (!sectionShunts.keySet().containsAll(ar.lockedSections)) {
            ar.clearTicks.clear();
            for (String sec : ar.lockedSections) {
                if (ar.sectionProgress.get(sec) != SectionReleaseState.CLEAR) {
                    ar.sectionProgress.put(sec, SectionReleaseState.CLEAR);
                    saveDirty = true;
                }
            }
            return;
        }

        // Record occupancy observations across all still-locked sections first.
        for (int i = 0; i < ar.allSections.size(); i++) {
            String sec = ar.allSections.get(i);
            if (!ar.lockedSections.contains(sec)) continue;
            Value occ = sectionOccupiedValue(sec);
            var st = ar.sectionProgress.getOrDefault(sec, SectionReleaseState.CLEAR);
            boolean isLast = (i == ar.allSections.size() - 1);
            if (occ == Value.ON && ar.clearTicks.remove(sec) != null) {
                ar.passageInvalid = true;
                saveDirty = true;
                return;
            }
            if (isLast) {
                if (occ == Value.ON && st == SectionReleaseState.CLEAR) {
                    ar.sectionProgress.put(sec, SectionReleaseState.OCCUPIED_CURR);
                    saveDirty = true;
                }
            } else {
                String nextSec = ar.allSections.get(i + 1);
                Value nextOcc = sectionOccupiedValue(nextSec);
                if (occ == Value.OFF && st == SectionReleaseState.OCCUPIED_CURR) {
                    ar.clearTicks.merge(sec, 1, (a, b) -> Math.min(SECTION_CLEAR_TICKS, a + b));
                    continue;
                }
                if (occ == Value.OFF && nextOcc == Value.OFF
                        && st != SectionReleaseState.CLEAR) {
                    ar.sectionProgress.put(sec, SectionReleaseState.CLEAR);
                    saveDirty = true;
                    continue;
                }
                if (occ == Value.ON && nextOcc == Value.OFF && st == SectionReleaseState.CLEAR) {
                    ar.sectionProgress.put(sec, SectionReleaseState.OCCUPIED_PREV);
                    saveDirty = true;
                }
                if (nextOcc == Value.ON
                        && occ == Value.ON
                        && st == SectionReleaseState.OCCUPIED_PREV) {
                    ar.sectionProgress.put(sec, SectionReleaseState.OCCUPIED_CURR);
                    saveDirty = true;
                }
            }
        }

        // Retain observations while waiting for proof. Never release on a close command alone.
        if (ar.releaseTimerTicks > 0 || !hasRedProof(entry.startPort().signalId())) return;
        // Release strictly from the front of the locked queue when three-point check is complete.
        while (!ar.lockedSections.isEmpty()) {
            String front = ar.lockedSections.getFirst();
            var st = ar.sectionProgress.getOrDefault(front, SectionReleaseState.CLEAR);
            Value occ = sectionOccupiedValue(front);
            if (st != SectionReleaseState.OCCUPIED_CURR || occ != Value.OFF) break;
            if (!front.equals(ar.allSections.getLast())
                    && ar.clearTicks.getOrDefault(front, 0) < SECTION_CLEAR_TICKS) break;
            if (CbiConditionHooks.evaluatePermission(routeHooks.canReleaseSection(), ctx)
                    != Value.ON) break;

            ar.lockedSections.removeFirst();
            ar.sectionProgress.put(front, SectionReleaseState.CLEARED);
            if (!ar.firstSectionReleased) {
                ar.firstSectionReleased = true;
                ar.approachLocked = false;
            }
            saveDirty = true;
        }

        if (ar.lockedSections.isEmpty()) {
            activeRoutes.remove(ar.routeId);
            onRouteFullyReleased(entry);
            saveDirty = true;
        }
    }

    void invalidatePassageEvidence() {
        invalidatePassageEvidence(null);
    }

    private boolean reliesOn(RouteEntry entry, String section) {
        if (entry.sections().contains(section) || entry.approachSections().contains(section)
                || entry.clearance().stream().anyMatch(c -> section.equals(c.track()))) return true;
        for (var id : entry.allRequiredPoints().keySet()) {
            var point = table.points().get(id);
            if (point != null && point.protectedSections().contains(section)) return true;
        }
        var gate = table.blockGates().get(entry.blockGateId());
        return gate != null && gate.approachSections().contains(section);
    }

    void invalidatePassageEvidence(String section) {
        for (var ar : activeRoutes.values()) {
            if (section != null && !reliesOn(table.route(ar.routeId).orElseThrow(), section)) continue;
            if (!ar.enteredRoute && !ar.passageInvalid) {
                ar.passageInvalid = true;
                saveDirty = true;
            }
            ar.clearTicks.clear();
            ar.closedTicks = 0;
            if (ar.releaseTimerTicks > 0)
                ar.releaseTimerTicks = releaseDelay(table.route(ar.routeId).orElseThrow());
            if (ar.phase != RoutePhase.RELEASING) continue;
            for (String sec : ar.lockedSections) {
                if (ar.sectionProgress.get(sec) != SectionReleaseState.CLEAR) {
                    ar.sectionProgress.put(sec, SectionReleaseState.CLEAR);
                    saveDirty = true;
                }
            }
        }
    }

    private void observeUnenteredOrder(ActiveRoute ar) {
        if (ar.enteredRoute || ar.phase == RoutePhase.RELEASING || ar.lockedSections.isEmpty()) return;
        if (allLockedSectionsClear(ar)) {
            if (ar.passageInvalid) {
                ar.passageInvalid = false;
                saveDirty = true;
            }
            return;
        }
        if (trainDetected(ar.lockedSections.getFirst())) return;
        for (int i = 1; i < ar.lockedSections.size(); i++) {
            if (sectionOccupiedValue(ar.lockedSections.get(i)) != Value.OFF) {
                if (!ar.passageInvalid) {
                    ar.passageInvalid = true;
                    saveDirty = true;
                }
                return;
            }
        }
    }

    private void releaseWholeRoute(ActiveRoute ar, RouteEntry entry) {
        ar.signalCommandedOpen = false;
        ar.commandedAspect = stopAspectFor(entry);
        ar.lockedSections.clear();
        activeRoutes.remove(ar.routeId);
        onRouteFullyReleased(entry);
        saveDirty = true;
    }

    private void onRouteFullyReleased(RouteEntry entry) {
        if (entry.isDeparture(table)) {
            boolean otherDepLocked = false;
            for (var other : activeRoutes.values()) {
                var oe = table.route(other.routeId).orElse(null);
                if (oe != null
                        && oe.isDeparture(table)
                        && entry.blockGateId().equals(oe.blockGateId())) {
                    otherDepLocked = true;
                    break;
                }
            }
            if (!otherDepLocked) {
                var bg = blockGates.get(entry.blockGateId());
                if (bg != null) bg.fsbj = true;
            }
        }
    }

    private void updateBlockOutputs() {
        for (var bg : blockGates.values()) {
            var entry = table.blockGates().get(bg.gateId);
            boolean depLocked = false;
            boolean arrActive = false;
            boolean arrivalHeld = false;
            boolean approachOcc = false;
            if (entry != null) {
                if (entry.approachSections().isEmpty()) approachOcc = bg.approach == Value.ON;
                for (String sec : entry.approachSections()) {
                    if (trainDetected(sec)) {
                        approachOcc = true;
                        break;
                    }
                }
            }
            for (var ar : activeRoutes.values()) {
                var re = table.route(ar.routeId).orElse(null);
                if (re == null || !bg.gateId.equals(re.blockGateId())) continue;
                if (re.isDeparture(table)) {
                    depLocked = true;
                }
                if (re.isArrival(table)) {
                    if (!ar.firstSectionReleased) {
                        arrivalHeld = true;
                        if (ar.signalCommandedOpen && ar.phase == RoutePhase.SIGNAL_OPEN)
                            arrActive = true;
                    }
                }
            }
            bg.fsbj = !depLocked;
            // Keep the arrival hold after the first section releases, even if the route
            // itself has already disappeared, until the automatic block proves clear.
            if (!arrivalHeld) {
                if (entry == null || !entry.profile().automaticRequest()
                        || (bg.axleHealthy == Value.ON && bg.axleClear == Value.ON
                                && bg.axleOccupied == Value.OFF))
                    bg.jsbj = false;
            } else if (arrActive && approachOcc && entry != null
                    && sectionOccupiedValue(entry.firstArrivalSectionId()) == Value.OFF) {
                bg.jsbj = true;
            }
        }
    }

    private void tickBlockPulses() {
        for (var bg : blockGates.values()) {
            bg.receiveAux = bg.sendAux = false;
            if (bg.bsaPulseTicks > 0) bg.bsaPulseTicks--;
            if (bg.fuaPulseTicks > 0) bg.fuaPulseTicks--;
            if (bg.sgaPulseTicks > 0) bg.sgaPulseTicks--;
            if (bg.flaPulseTicks > 0) bg.flaPulseTicks--;
        }
    }

    private boolean allLocksProved(ActiveRoute ar) {
        for (var id : ar.requiredPoints.keySet()) {
            if (routeStillLocksPoint(ar, id) && pointFeedbackValue(id).locked() != Value.ON)
                return false;
        }
        return true;
    }

    private boolean allPointsProved(ActiveRoute ar) {
        for (var pe : ar.requiredPoints.entrySet()) {
            if (!pointFeedbackValue(pe.getKey()).provedAt(pe.getValue())) return false;
        }
        return true;
    }

    private boolean routeStillLocksPoint(ActiveRoute ar, String forkId) {
        if (!ar.requiredPoints.containsKey(forkId)) return false;
        var pt = table.points().get(forkId);
        if (pt == null) return !ar.lockedSections.isEmpty();
        // Both front SJ contacts are in series in a paired turnout's start
        // circuit. A group remains held until its last involved Q releases.
        boolean local = false;
        for (String member : pt.groupForks()) {
            var end = table.points().get(member);
            if (end == null) return !ar.lockedSections.isEmpty();
            for (String section : end.protectedSections()) {
                if (ar.lockedSections.contains(section)) return true;
                if (ar.allSections.contains(section)) local = true;
            }
        }
        return !local && !ar.lockedSections.isEmpty();
    }

    private boolean pointSectionsClear(String forkId) {
        var pt = table.points().get(forkId);
        if (pt == null) return false;
        var protectedSections = new LinkedHashSet<>(pt.protectedSections());
        if (protectedSections.isEmpty()) {
            for (var route : table.routes().values()) {
                if (route.allRequiredPoints().containsKey(forkId)) protectedSections.addAll(route.sections());
            }
        }
        if (protectedSections.isEmpty()) {
            for (var section : table.sections().values()) {
                if (section.area().equals(pt.area())) protectedSections.add(section.sectionId());
            }
        }
        if (protectedSections.isEmpty()) return false;
        for (String sec : protectedSections) {
            if (sectionOccupiedValue(sec) != Value.OFF) return false;
        }
        return true;
    }

    private boolean allPointSectionsClear(ActiveRoute ar) {
        for (String forkId : ar.requiredPoints.keySet()) {
            if (!pointSectionsClear(forkId)) return false;
        }
        return true;
    }

    private ZoneEntry totalGuideZone(SignalPort start) {
        for (var zone : table.zones()) {
            if (!isZoneGuidingLocked(zone)) continue;
            for (var r : table.routes().values()) {
                if (r.startPort().equals(start) && startsIn(zone, r)) return zone;
            }
        }
        return null;
    }

    private List<RouteEntry> possibleGuides(String signal) {
        var candidates = table.routes().values().stream().filter(r -> r.guiding()
                && r.startPort().signalId().equals(signal)).toList();
        var aligned = candidates.stream().filter(r -> r.points().entrySet().stream()
                .noneMatch(p -> pointFeedbackValue(p.getKey()).provedAt(!p.getValue()))).toList();
        // With a lost indication the operator checks the actual route at the site.
        return aligned.isEmpty() ? candidates : aligned;
    }

    private boolean excludedGuide(String signal) {
        var routes = possibleGuides(signal);
        if (routes.isEmpty()) return true;
        for (var other : totalGuides.keySet()) {
            if (other.equals(signal)) continue;
            var peers = possibleGuides(other);
            if (routes.stream().allMatch(r -> peers.stream().allMatch(p -> table.conflicts(r, p))))
                return true;
        }
        for (var active : activeRoutes.values()) {
            var other = table.route(active.routeId).orElseThrow();
            if (routes.stream().allMatch(r -> conflictsWithActiveRoute(r, other, active))) return true;
        }
        return false;
    }

    private ActionResult openTotalGuide(SignalPort start, ZoneEntry zone) {
        String signal = start.signalId();
        if (!hasRedProof(signal) || excludedGuide(signal))
            return ActionResult.reject("红灯未证明或存在敌对进路");
        totalGuides.put(signal, zone);
        return ActionResult.ok("已人工确认咽喉总锁引导");
    }

    private void closeTotalGuide(String signal) {
        if (totalGuides.remove(signal) == null) return;
        signalOpenCommands.put(signal, false);
        signalAspectCommands.put(signal, "H");
    }

    private void updateTotalGuides() {
        for (var signal : List.copyOf(totalGuides.keySet())) {
            var zone = totalGuides.get(signal);
            var fb = signalFeedbackValue(signal);
            if (!isZoneGuidingLocked(zone)
                    || fb.valid() != Value.ON || !fb.provedLamps().contains("H")
                    || excludedGuide(signal) || possibleGuides(signal).stream()
                            .allMatch(r -> trainDetected(r.sections().getFirst()))) {
                closeTotalGuide(signal);
                continue;
            }
            signalAspectCommands.put(signal, "HB");
            signalOpenCommands.put(signal, true);
        }
    }

    private boolean routeGuidingLocked(ActiveRoute ar) {
        var entry = table.route(ar.routeId).orElse(null);
        if (entry == null) return true;
        for (var zone : table.zones()) {
            if (isZoneGuidingLocked(zone)
                    && routeTouchesZone(entry.area(), ar.lockedSections,
                            ar.requiredPoints.keySet(), zone)) return true;
        }
        return false;
    }

    private boolean routeTouchesZone(String area, Collection<String> sections,
                                     Collection<String> requiredPoints, ZoneEntry zone) {
        if (!zone.area().equals(area)) return false;
        if (!Collections.disjoint(zone.tracks(), sections)) return true;
        if (!Collections.disjoint(zone.forkIds(), requiredPoints)) return true;
        for (String forkId : zone.forkIds()) {
            var point = table.points().get(forkId);
            if (point != null && !sections.isEmpty()
                    && (point.protectedSections().isEmpty()
                    || !Collections.disjoint(point.protectedSections(), sections))) {
                return true;
            }
        }
        return false;
    }

    private boolean pointLockedByAnotherRoute(ActiveRoute owner, String forkId) {
        for (var other : activeRoutes.values()) {
            if (other != owner && routeStillLocksPoint(other, forkId)) return true;
        }
        return false;
    }

    private boolean conflictsWithActiveRoute(RouteEntry requested, RouteEntry current, ActiveRoute ar) {
        if (ar.lockedSections.size() == ar.allSections.size() || !ar.enteredRoute) {
            if (table.conflicts(requested, current)) return true;
            var points = expandedRequiredPoints(requested);
            if (points == null) return true;
            for (var point : points.entrySet()) {
                Boolean held = ar.requiredPoints.get(point.getKey());
                if (held != null && !held.equals(point.getValue())) return true;
            }
            return false;
        }
        if (!Collections.disjoint(requested.sections(), ar.lockedSections)) return true;
        for (var id : requested.points().keySet())
            if (current.points().containsKey(id) && routeStillLocksPoint(ar, id)) return true;
        if (requested.startPort().signalId().equals(current.startPort().signalId())) return true;
        if (requested.actualEndSignalId().equals(current.actualEndSignalId())) return true;
        var points = expandedRequiredPoints(requested);
        if (points == null) return true;
        for (var point : points.entrySet()) {
            if (routeStillLocksPoint(ar, point.getKey())
                    && !Objects.equals(point.getValue(), ar.requiredPoints.get(point.getKey()))) {
                return true;
            }
        }
        // Authored enemy relationships can represent hazards absent from the resource table.
        return requested.explicitConflicts().contains(current.id())
                || current.explicitConflicts().contains(requested.id());
    }

    private Map<String, Boolean> expandedRequiredPoints(RouteEntry entry) {
        var expanded = new LinkedHashMap<String, Boolean>(entry.allRequiredPoints());
        for (var requirement : entry.allRequiredPoints().entrySet()) {
            var point = table.points().get(requirement.getKey());
            if (point == null) return null;
            for (String member : point.groupForks()) {
                if (!table.points().containsKey(member)) return null;
                Boolean prior = expanded.putIfAbsent(member, requirement.getValue());
                if (prior != null && !prior.equals(requirement.getValue())) return null;
            }
        }
        return expanded;
    }

    // A fouling section supplies a proving contact only. Never reserve, release or code it.
    private boolean clearanceProved(RouteEntry entry) {
        if (entry.guiding()) return true;
        for (var check : entry.clearance()) {
            if (sectionOccupiedValue(check.track()) == Value.OFF) continue;
            var point = table.points().get(check.isolator());
            if (point == null) return false;
            for (String member : point.groupForks())
                if (!pointFeedbackValue(member).provedAt(check.isolateNormal())) return false;
        }
        return true;
    }

    private boolean allLockedSectionsClear(ActiveRoute ar) {
        for (String sec : ar.lockedSections) {
            if (sectionOccupiedValue(sec) != Value.OFF) return false;
        }
        return true;
    }

    private boolean isApproachOccupied(RouteEntry entry) {
        if (!entry.approachSections().isEmpty())
            return entry.approachSections().stream().anyMatch(sec -> sectionOccupiedValue(sec) != Value.OFF);
        var gate = table.blockGates().get(entry.blockGateId());
        if (gate != null && entry.isArrival(table)) {
            if (!gate.approachSections().isEmpty())
                return gate.approachSections().stream().anyMatch(sec -> sectionOccupiedValue(sec) != Value.OFF);
            return blockGates.get(gate.gateId()).approach != Value.OFF;
        }
        // An uninstrumented approach locks at signal opening.
        return true;
    }

    private boolean hasRedProof(String signalId) {
        var signal = table.signals().get(signalId);
        var fb = signalFeedbackValue(signalId);
        return signal != null && fb.hasRedOrBlueProof()
                && fb.provedLamps().equals(CbiField.lampTargets(signal.lamps(), signal.stopAspect()));
    }

    // ---- Evaluation context for LogicGraph hooks ----

    private final Set<LogicGraph> failedHooks = Collections.newSetFromMap(new IdentityHashMap<>());
    private final EvaluationContext conditions = new EvaluationContext() {
        @Override
        public Value read(String target, String port) {
            return Objects.requireNonNullElse(readContact(target, port), Value.UNKNOWN);
        }

        @Override
        public void evaluated(LogicGraph graph, RuntimeException failure) {
            if (failure == null) {
                if (failedHooks.remove(graph))
                    com.mojang.logging.LogUtils.getLogger().info("CBI {} {} 计算恢复", hostId, hookName(graph));
            } else if (failedHooks.add(graph)) {
                com.mojang.logging.LogUtils.getLogger().warn("CBI {} {} 计算异常，按未知或停车显示处理",
                        hostId, hookName(graph), failure);
            }
        }
    };

    private String hookName(LogicGraph graph) {
        for (var group : List.of(hooks.routeHooks(), hooks.deviceHooks()))
            for (var entry : group.entrySet())
                for (var slot : CbiConditionHooks.HookSlot.values())
                    if (entry.getValue().slot(slot) == graph) return entry.getKey() + "/" + slot;
        return plan.stationName();
    }

    public EvaluationContext evaluationContext() {
        return conditions;
    }

    private Value readContact(String target, String port) {
        if (target == null || port == null) return Value.UNKNOWN;
        Value direct = externalInputs.get(target + "/" + port);
        if (direct != null) return direct;
        Value exact = externalInputs.get(target);
        if (exact != null && port.isEmpty()) return exact;

        String id = target;
        if (target.startsWith("section/")) id = target.substring(8);
        else if (target.startsWith("point/")) id = target.substring(6);
        else if (target.startsWith("signal/")) id = target.substring(7);
        else if (target.startsWith("block/")) id = target.substring(6);

        if (table.routes().containsKey(id)) {
            var route = activeRoutes.get(id);
            return switch (port) {
                case "分配" -> Value.of(route != null);
                case "持锁" -> Value.of(route != null && !route.lockedSections.isEmpty());
                case "开放" -> Value.of(route != null && route.signalCommandedOpen
                        && provedAspects.containsKey(table.routes().get(id).startPort().signalId()));
                case "正常驶入" -> Value.of(route != null && route.enteredRoute && !route.passageInvalid);
                default -> Value.UNKNOWN;
            };
        }
        if (table.sections().containsKey(id)) {
            return switch (port) {
                case "occupied", "占用" -> sectionOccupiedValue(id);
                case "clear", "空闲" -> sectionOccupiedValue(id).inverse();
                case "locked", "锁闭" -> Value.of(isSectionLocked(id));
                case "解锁" -> Value.of(!isSectionLocked(id));
                case "valid", "有效", "接收有效", "占用已知" -> Value.of(sectionShunts.containsKey(id));
                default -> Value.UNKNOWN;
            };
        }
        if (table.points().containsKey(id)) {
            var fb = pointFeedbackValue(id);
            return switch (port) {
                case "normal", "定位", "定位表示" ->
                        fb.valid() == Value.ON
                                ? Value.of(fb.position() == PointPosition.NORMAL)
                                : Value.UNKNOWN;
                case "reverse", "反位", "反位表示" ->
                        fb.valid() == Value.ON
                                ? Value.of(fb.position() == PointPosition.REVERSE)
                                : Value.UNKNOWN;
                case "lost", "失表示" ->
                        Value.of(fb.valid() != Value.ON || fb.position() == PointPosition.LOST);
                case "singleLocked", "单锁" -> Value.of(isPointSingleLocked(id));
                case "解锁表示" -> fb.valid() == Value.ON ? fb.locked().inverse() : Value.UNKNOWN;
                case "locked", "锁闭表示" -> fb.valid() == Value.ON ? fb.locked() : Value.UNKNOWN;
                case "sectionLocked", "区段锁闭" -> Value.of(isPointSectionLocked(id));
                case "valid", "反馈有效" -> fb.valid();
                default -> Value.UNKNOWN;
            };
        }
        if (table.signals().containsKey(id)) {
            var fb = signalFeedbackValue(id);
            return switch (port) {
                case "open", "开放" ->
                        fb.valid() == Value.ON
                                ? Value.of(provedAspects.containsKey(id)
                                        && !"HB".equals(provedAspects.get(id)))
                                : Value.UNKNOWN;
                case "guide", "显示 HB", "引导开放" -> fb.valid() == Value.ON
                        ? Value.of("HB".equals(provedAspects.get(id)))
                        : Value.UNKNOWN;
                case "red", "红灯", "H" -> fb.valid() == Value.ON
                        ? Value.of(fb.provedLamps().stream().anyMatch(k -> k.startsWith("H")))
                        : Value.UNKNOWN;
                case "显示 H", "关闭" -> fb.valid() == Value.ON
                        ? Value.of(hasRedProof(id) && (port.equals("关闭")
                                || table.signals().get(id).stopAspect().equals("H")))
                        : Value.UNKNOWN;
                case "valid", "有效" -> fb.valid();
                default -> {
                    if (fb.valid() != Value.ON) yield Value.UNKNOWN;
                    if (port.startsWith("显示 "))
                        yield Value.of(port.substring(3).equals(provedAspects.get(id)));
                    if (table.signals().get(id).lamps().contains(port))
                        yield Value.of(fb.provedLamps().contains(port));
                    yield Value.UNKNOWN;
                }
            };
        }
        var bg = blockGates.get(id);
        if (bg != null) {
            return switch (port) {
                case "KTXZ", "@KTXZ" -> bg.ktxz;
                case "FSBJ_FB", "@FSBJ_FB" -> bg.fsbjFb;
                case "KTJ", "@KTJ" -> bg.ktj;
                case "XZJ", "@XZJ" -> bg.xzj;
                case "JBD_R", "@JBD_R" -> bg.jbdR;
                case "JBD_Y", "@JBD_Y" -> bg.jbdY;
                case "JBD_G", "@JBD_G" -> bg.jbdG;
                case "FBD_R", "@FBD_R" -> bg.fbdR;
                case "FBD_Y", "@FBD_Y" -> bg.fbdY;
                case "FBD_G", "@FBD_G" -> bg.fbdG;
                case "bell", "@bell" -> bg.bell;
                case "axleHealthy", "#axleHealthy" -> bg.axleHealthy;
                case "axleClear", "#axleClear" -> bg.axleClear;
                case "axleOccupied", "#axleOccupied" -> bg.axleOccupied;
                default -> Value.UNKNOWN;
            };
        }
        return externalInputs.getOrDefault(port, Value.UNKNOWN);
    }

    // ---- InterlockingHostEndpoint implementation ----

    @Override
    public UUID hostId() {
        return hostId;
    }

    @Override
    public String hostName() {
        return plan.stationName();
    }

    @Override
    public String hostKind() {
        return "CBI";
    }

    @Override
    public boolean hostOnline() {
        return online;
    }

    @Override
    public Set<String> managedAreas() {
        return plan.managedAreas();
    }

    @Override
    public List<PortBindingDescriptor> availablePorts() {
        return descriptors;
    }

    @Override
    public boolean latched(PortBindingDescriptor binding) {
        return Boolean.TRUE.equals(latchedControls.get(binding.primaryPort().encode()));
    }

    @Override
    public StationTelemetrySnapshot telemetrySnapshot() {
        return telemetrySnapshot(online);
    }

    public StationTelemetrySnapshot telemetrySnapshot(boolean effectiveOnline) {
        var sigs = new ArrayList<SignalSnapshot>(table.signals().size());
        for (var s : table.signals().values()) {
            var fb = effectiveOnline ? signalFeedbackValue(s.signalId()) : SignalFeedback.UNKNOWN;
            var aspects = new TreeSet<String>();
            String requested = s.indicationOnly() ? provedAspects.getOrDefault(s.signalId(), "")
                    : signalAspectCommand(s.signalId());
            boolean open = effectiveOnline && provesOpen(s.signalId(), requested);
            if (effectiveOnline && hasRedProof(s.signalId())) {
                aspects.add(fb.provedLamps().iterator().next().substring(0, 1));
            } else if (open || (fb.valid() == Value.ON && "HB".equals(requested)
                    && !fb.provedLamps().isEmpty()
                    && fb.provedLamps().equals(CbiField.lampTargets(s.lamps(), requested)))) {
                aspects.add(requested);
            }
            sigs.add(
                    new SignalSnapshot(
                            s.area(),
                            s.signalId(),
                            s.name(),
                            fb.provedLamps(),
                            aspects,
                            fb.valid(),
                            fb.valid() == Value.ON ? Value.of(open) : Value.UNKNOWN,
                            effectiveOnline));
        }

        var secs = new ArrayList<SectionSnapshot>(table.sections().size());
        for (var s : table.sections().values()) {
            boolean locked = isSectionLocked(s.sectionId());
            boolean unlocking =
                    activeRoutes.values().stream()
                            .anyMatch(
                                    ar ->
                                            ar.lockedSections.contains(s.sectionId())
                                                    && (ar.phase == RoutePhase.RELEASING
                                                            || ar.phase == RoutePhase.CANCELLING
                                                            || ar.phase
                                                                    == RoutePhase.MANUAL_RELEASING));
            secs.add(
                    new SectionSnapshot(
                            s.area(),
                            s.sectionId(),
                            s.name(),
                            sectionOccupiedValue(s.sectionId()),
                            Value.of(sectionShunts.containsKey(s.sectionId())),
                            Value.of(locked),
                            Value.of(unlocking),
                            effectiveOnline));
        }

        var pts = new ArrayList<PointSnapshot>(table.points().size());
        for (var p : table.points().values()) {
            var fb = effectiveOnline ? pointFeedbackValue(p.forkId()) : PointFeedback.UNKNOWN;
            pts.add(
                    new PointSnapshot(
                            p.area(),
                            p.forkId(),
                            p.name(),
                            p.groupForks(),
                            fb.position(),
                            fb.valid(),
                            Value.of(isPointSingleLocked(p.forkId())),
                            Value.of(isPointSectionLocked(p.forkId())),
                            effectiveOnline, p.inverted()));
        }

        var blks = new ArrayList<BlockSnapshot>(table.blockGates().size());
        for (var b : table.blockGates().values()) {
            var st = blockGates.get(b.gateId());
            var lamps = new LinkedHashMap<String, Value>();
            if (st != null && effectiveOnline) {
                if (b.profile().directionCircuit()) {
                    lamps.put("FQD", st.proof(Port.SEND));
                    lamps.put("JQD", st.proof(Port.RECEIVE));
                    lamps.put("JQD_R", st.proof(Port.SUPERVISION).inverse());
                    lamps.put("FZD", Value.of(held(b, Role.ZFZA)));
                }
                lamps.put("JBD_R", st.jbdR);
                lamps.put("JBD_Y", st.jbdY);
                lamps.put("JBD_G", st.jbdG);
                lamps.put("FBD_R", st.fbdR);
                lamps.put("FBD_Y", st.fbdY);
                lamps.put("FBD_G", st.fbdG);
                lamps.put("KTXZ", st.ktxz);
                lamps.put("FSBJ_FB", st.fsbjFb);
            }
            blks.add(
                    new BlockSnapshot(
                            b.area(),
                            b.gateId(),
                            b.name(),
                            lamps,
                            st == null || !effectiveOnline ? Value.UNKNOWN : st.bell,
                            st == null || !effectiveOnline ? Value.UNKNOWN : st.axleHealthy,
                            st == null || !effectiveOnline ? Value.UNKNOWN : st.axleClear,
                            st == null || !effectiveOnline ? Value.UNKNOWN : st.axleOccupied,
                            effectiveOnline && (b.profile().equipment() != StationDesign.BlockEquipment.D64
                                    || st != null && st.cabinetOnline())));
        }

        var zones = new ArrayList<ZoneSnapshot>(table.zones().size());
        for (var z : table.zones()) {
            boolean timer3m = false;
            boolean timer30s = false;
            boolean alarm = false;
            for (var ar : activeRoutes.values()) {
                if (!ar.lampFailure && ar.releaseTimerTicks <= 0) continue;
                var entry = table.route(ar.routeId).orElse(null);
                if (entry == null || !z.area().equals(entry.area())) continue;
                if (!startsIn(z, entry)) continue;
                alarm |= ar.lampFailure;
                if (ar.releaseTimerTicks <= 0) continue;
                if (releaseDelay(entry) == TRAIN_APPROACH_RELEASE_TICKS) timer3m = true;
                else timer30s = true;
            }
            zones.add(
                    new ZoneSnapshot(
                            z.area(),
                            z.forkIds(), z.zoneId(),
                            z.name(),
                            Value.of(isZoneGuidingLocked(z)),
                            Value.of(alarm),
                            Value.of(timer3m),
                            Value.of(timer30s),
                            effectiveOnline));
        }

        return new StationTelemetrySnapshot(
                sigs,
                secs,
                pts,
                blks,
                zones,
                effectiveOnline,
                effectiveOnline ? Set.of() : plan.managedAreas());
    }

    @Override
    public ActionResult pressPort(
            UUID clientSourceId, StandardPortId port, long now, boolean confirmed) {
        if (port == null) return ActionResult.reject("端口为空");
        if (!online) return ActionResult.reject("CBI 联锁机离线");
        if (PortBindingDescriptor.isMaintainedRole(port.role())) {
            boolean next = !Boolean.TRUE.equals(latchedControls.get(port.encode()));
            return setLatchPort(clientSourceId, port, next);
        }
        return switch (port) {
            case SignalPort sp -> {
                var prev = pendingStartByClient.remove(clientSourceId);
                if (prev != null && prev.expired(tickCount, now)) {
                    prev = null;
                }
                if (prev == null) {
                    if (sp.role() == Role.YA) {
                        if (!confirmed) yield ActionResult.confirm("请人工确认引导接车条件");
                        var zone = totalGuideZone(sp);
                        if (zone != null) yield openTotalGuide(sp, zone);
                    }
                    for (var ar : activeRoutes.values()) {
                        if (!ar.needsReopen || ar.intrusion || ar.enteredRoute || ar.cancelRequested
                                || ar.phase != RoutePhase.LOCKED) continue;
                        var route = table.route(ar.routeId).orElseThrow();
                        if (!route.startPort().equals(sp)) continue;
                        if (!hasRedProof(sp.signalId()) || !allLocksProved(ar) || !allPointsProved(ar)
                                || !allLockedSectionsClear(ar) || !clearanceProved(route))
                            yield ActionResult.reject("未满足重复开放条件");
                        ar.reopenRequested = true;
                        yield ActionResult.ok("已请求重复开放 " + route.name());
                    }
                    pendingStartByClient.put(
                            clientSourceId,
                            new PendingStart(
                                    sp, List.of(),
                                    tickCount + PENDING_START_TIMEOUT_TICKS,
                                    now + PENDING_START_TIMEOUT_TICKS));
                    yield ActionResult.ok("已选始端: " + sp.signalId());
                }
                var match = findRouteByButtons(prev.port(), sp, prev.via());
                if (match.isEmpty() && sp.role() == Role.DA
                        && selectVia(clientSourceId, prev, sp))
                    yield ActionResult.ok("已选变通 " + sp.signalId());
                if (match.isEmpty()) yield ActionResult.reject("未找到唯一匹配的进路，请重新选路");
                yield requestRoute(match.get().id(), clientSourceId);
            }
            case PointPort pp -> {
                pendingStartByClient.remove(clientSourceId);
                var fb = pointFeedbackValue(pp.forkId());
                boolean nextNormal = fb.position() != PointPosition.NORMAL;
                yield commandManualPoint(pp.forkId(), nextNormal);
            }
            case BlockPort bp -> {
                pendingStartByClient.remove(clientSourceId);
                yield triggerBlockButton(bp.gateId(), bp.role(), confirmed);
            }
            case SectionPort sp -> {
                var prev = pendingStartByClient.remove(clientSourceId);
                if (sp.role() == Role.BA) {
                    if (prev == null || prev.expired(tickCount, now) || !selectVia(clientSourceId, prev, sp))
                        yield ActionResult.reject("未选始端或变通按钮不匹配");
                    yield ActionResult.ok("已选变通 " + sp.sectionId());
                }
                yield ActionResult.reject("请先选本咽喉区解，再选区段");
            }
            case ZonePort zp -> {
                pendingStartByClient.remove(clientSourceId);
                yield ActionResult.reject("咽喉功能按钮请使用组合操作");
            }
        };
    }

    @Override
    public ActionResult setLatchPort(UUID clientSourceId, StandardPortId port, boolean locked) {
        if (port == null || !PortBindingDescriptor.isMaintainedRole(port.role())) {
            return ActionResult.reject("该端口不支持保持态");
        }
        if (!online) return ActionResult.reject("CBI 联锁机离线");
        pendingStartByClient.remove(clientSourceId);
        if (port instanceof BlockPort bp) {
            var gate = table.blockGates().get(bp.gateId());
            if (gate == null || !gate.area().equals(bp.area()) || !gate.profile().directionCircuit()
                    || bp.role() == Role.YGFA && !gate.profile().reverseDeparture())
                return ActionResult.reject("本站口无此改方按钮");
        }
        if (port instanceof ZonePort zp && zp.role() == Role.YZSA && !locked) {
            for (var e : List.copyOf(totalGuides.entrySet()))
                if (e.getValue().port(zp.role()).equals(zp))
                    closeTotalGuide(e.getKey());
        }
        if (port instanceof ZonePort zp && zp.role() == Role.YZSA && locked) {
            var zone = zoneFor(zp);
            if (zone == null) return ActionResult.reject("未找到咽喉岔区");
            for (var ar : activeRoutes.values()) {
                var route = table.route(ar.routeId).orElse(null);
                if (route != null && routeTouchesZone(route.area(), ar.lockedSections,
                        ar.requiredPoints.keySet(), zone)) {
                    return ActionResult.reject("进路仍锁闭该咽喉道岔，拒绝引导总锁");
                }
            }
        }
        if (port instanceof PointPort pp && pp.role() == Role.SINGLE_LOCK) {
            var pt = table.points().get(pp.forkId());
            if (pt != null) {
                for (var member : pt.groupForks()) {
                    latchedControls.put(
                            new PointPort(pt.area(), member, Role.SINGLE_LOCK).encode(), locked);
                }
            } else {
                latchedControls.put(port.encode(), locked);
            }
        } else {
            latchedControls.put(port.encode(), locked);
        }
        saveDirty = true;
        return ActionResult.ok((locked ? "已置位保持态: " : "已解除保持态: ") + port.role().name());
    }

    @Override
    public ActionResult pressComboPorts(
            UUID clientSourceId,
            StandardPortId prefix,
            StandardPortId target,
            long now,
            boolean confirmed) {
        if (prefix == null || target == null) return ActionResult.reject("组合键参数不完整");
        if (!online) return ActionResult.reject("CBI 联锁机离线");
        pendingStartByClient.remove(clientSourceId);
        if (prefix instanceof ZonePort selected && zoneFor(selected) == null)
            return ActionResult.reject("未找到对应咽喉或图纸已变更");
        if (prefix instanceof ZonePort zp
                && (zp.role() == Role.ZDA || zp.role() == Role.ZFA)
                && target instanceof PointPort pp
                && pp.role() == Role.CA) {
            var point = table.points().get(pp.forkId());
            if (point == null || !point.area().equals(pp.area()) || !zp.area().equals(pp.area())
                    || !zp.forkIds().contains(pp.forkId())) return ActionResult.reject("道岔不属于所选岔区");
            return commandManualPoint(pp.forkId(), zp.role() == Role.ZDA);
        }
        if (prefix instanceof ZonePort zp && target instanceof SectionPort sp
                && zp.role() == Role.QJA
                && sp.role() == Role.SGA) {
            if (!zp.area().equals(sp.area())) {
                return ActionResult.reject("区段不属于所选图幅");
            }
            var sec = table.sections().get(sp.sectionId());
            if (sec != null && !sec.area().equals(sp.area())) {
                return ActionResult.reject("区段不属于所选图幅");
            }
            var zone = zoneFor(zp);
            for (var ar : activeRoutes.values()) {
                if (!ar.lockedSections.contains(sp.sectionId())) continue;
                var route = table.route(ar.routeId).orElseThrow();
                boolean local = zone.tracks().contains(sp.sectionId());
                boolean shared = table.zones().stream().filter(z -> z.area().equals(sp.area()))
                        .filter(z -> z.tracks().contains(sp.sectionId())).count() != 1;
                if (shared ? !startsIn(zone, route) : !local)
                    return ActionResult.reject("该段锁闭不属于所选咽喉");
            }
            return triggerSectionFaultRelease(sp.sectionId(), confirmed);
        }
        if (prefix instanceof ZonePort zp
                && (zp.role() == Role.ZRA || zp.role() == Role.ZQA)
                && target instanceof SignalPort sig) {
            if (!zp.area().equals(sig.area())) {
                return ActionResult.reject("信号机不属于所选图幅");
            }
            var zone = zoneFor(zp);
            if (sig.role() == Role.YA && totalGuides.containsKey(sig.signalId())) {
                if (!zone.equals(totalGuides.get(sig.signalId()))) return ActionResult.reject("引导不属于所选咽喉");
                if (zp.role() == Role.ZRA && !confirmed) return ActionResult.confirm("请确认关闭引导信号");
                closeTotalGuide(sig.signalId());
                return ActionResult.ok("已关闭引导信号，咽喉仍总锁闭");
            }
            for (var ar : activeRoutes.values()) {
                var entry = table.route(ar.routeId).orElse(null);
                if (entry != null && entry.startPort().equals(sig)) {
                    if (!startsIn(zone, entry)) return ActionResult.reject("进路始端不属于所选咽喉");
                    if (zp.role() == Role.ZRA) {
                        if (!confirmed) {
                            return ActionResult.confirm("总人解属于破封操作，请二次确认");
                        }
                        return cancelRoute(ar.routeId, true);
                    }
                    return cancelRoute(ar.routeId, false);
                }
            }
            return ActionResult.reject("未找到由该信号机始端的活跃进路");
        }
        if (prefix instanceof SignalPort start && target instanceof SignalPort end) {
            if (start.role() == Role.YA && !confirmed) return ActionResult.confirm("请确认引导接车条件");
            var match = findRouteByButtons(start, end, List.of());
            return match.isPresent()
                    ? requestRoute(match.get().id(), clientSourceId)
                    : ActionResult.reject("未找到匹配进路");
        }
        return ActionResult.reject("不支持的组合操作");
    }

    @Override
    public ActionResult pollRouteResult(UUID desk) {
        return routeResults.remove(desk);
    }

    @Override
    public void discardRouteResult(UUID desk) {
        requestedByDesk.remove(desk);
        routeResults.remove(desk);
    }

    @Override
    public void clientDisconnected(UUID clientSourceId) {
        discardRouteResult(clientSourceId);
        pendingStartByClient.remove(clientSourceId);
        // Safety law: client disconnect NEVER releases latchedControls (single-lock, YZSA, etc.)!
    }

    private String manualPointProblem(String forkId) {
        var point = table.points().get(forkId);
        if (point == null) return "未找到道岔: " + forkId;
        for (String member : point.groupForks()) {
            if (isPointGuidingLocked(member)) return "咽喉引导总锁已锁闭，拒绝单操道岔";
            if (isPointSingleLocked(member) || isPointSectionLocked(member)) return "道岔已锁闭，拒绝单操";
            if (!pointSectionsClear(member)) return "道岔所属区段占用或异常，拒绝单操";
        }
        return "";
    }

    private ActionResult commandManualPoint(String forkId, boolean normal) {
        String problem = manualPointProblem(forkId);
        if (!problem.isEmpty()) return ActionResult.reject(problem);
        var point = table.points().get(forkId);
        PointDrive drive = normal ? PointDrive.NORMAL : PointDrive.REVERSE;
        for (String member : point.groupForks()) {
            manualPointTargets.put(member, drive);
            pointCommands.put(member, drive);
        }
        return ActionResult.ok((normal ? "单操定位  " : "单操反位  ") + point.name());
    }

    private boolean selectVia(UUID client, PendingStart prev, StandardPortId button) {
        if (!prev.port().area().equals(button.area())) return false;
        int n = prev.via().size();
        for (var route : table.routes().values()) {
            var via = route.viaButtons();
            if (!route.startPort().equals(prev.port()) || via.size() <= n
                    || !via.subList(0, n).equals(prev.via())) continue;
            if (route.viaPort(via.get(n)).equals(button)) {
                pendingStartByClient.put(client, new PendingStart(prev.port(), List.copyOf(via.subList(0, n + 1)),
                        prev.expiresAtTick(), prev.expiresAtNow()));
                return true;
            }
        }
        return false;
    }

    private Optional<RouteEntry> findRouteByButtons(SignalPort start, SignalPort end, List<String> via) {
        RouteEntry match = null;
        for (var r : table.routes().values()) {
            if (!r.startPort().equals(start) || !r.terminalPort().equals(end)
                    || !r.viaButtons().equals(via)) continue;
            if (match != null) return Optional.empty();
            match = r;
        }
        return Optional.ofNullable(match);
    }

    // ---- Full NBT persistence ----

    public CompoundTag save() {
        var root = new CompoundTag();
        root.putLong("TickCount", tickCount);

        var latched = new CompoundTag();
        latchedControls.forEach(latched::putBoolean);
        root.put("Latched", latched);

        var routes = new ListTag();
        for (var ar : activeRoutes.values()) {
            var rt = new CompoundTag();
            rt.putString("Id", ar.routeId);
            rt.putString("Phase", ar.phase.name());
            var locked = new ListTag();
            for (var s : ar.lockedSections) locked.add(StringTag.valueOf(s));
            rt.put("Locked", locked);
            rt.putBoolean("WasOpen", ar.wasOpen);
            rt.putBoolean("Intrusion", ar.intrusion);
            rt.putInt("Timer", ar.releaseTimerTicks);
            rt.putBoolean("Cancel", ar.cancelRequested);
            rt.putBoolean("Open", ar.signalCommandedOpen);
            rt.putBoolean("LampFailure", ar.lampFailure);
            rt.putBoolean("NeedsReopen", ar.needsReopen);
            rt.putBoolean("ApproachLocked", ar.approachLocked);
            rt.putBoolean("FirstReleased", ar.firstSectionReleased);
            rt.putBoolean("Entered", ar.enteredRoute);
            rt.putBoolean("PassageInvalid", ar.passageInvalid);
            rt.putString("Aspect", ar.commandedAspect == null ? "H" : ar.commandedAspect);
            rt.putLong("Started", ar.startedAtTick);
            routes.add(rt);
        }
        root.put("ActiveRoutes", routes);

        var gates = new ListTag();
        for (var bg : blockGates.values()) {
            var gt = new CompoundTag();
            gt.putString("Id", bg.gateId);
            gt.putBoolean("Jsbj", bg.jsbj);
            gt.putBoolean("Fsbj", bg.fsbj);
            gates.add(gt);
        }
        root.put("BlockGates", gates);
        saveDirty = false;
        return root;
    }

    public void load(CompoundTag root) {
        if (root == null) return;
        resetSafeOutputs();
        signalFeedback.clear();
        provedAspects.clear();
        boolean invalidLoadedRoute = false;
        totalGuides.clear();
        pendingStartByClient.clear();
        pendingRouteRequests.clear();
        requestedByDesk.clear();
        routeResults.clear();
        manualPointTargets.clear();
        tickCount = root.getLong("TickCount");
        latchedControls.clear();
        var latched = root.getCompound("Latched");
        for (String k : latched.getAllKeys()) latchedControls.put(k, latched.getBoolean(k));

        activeRoutes.clear();
        for (var el : root.getList("ActiveRoutes", Tag.TAG_COMPOUND)) {
            var rt = (CompoundTag) el;
            var entry = table.route(rt.getString("Id")).orElse(null);
            if (entry == null) continue;
            var requirements = expandedRequiredPoints(entry);
            var ar = new ActiveRoute(entry, rt.getLong("Started"), stopAspectFor(entry));
            if (requirements != null) {
                ar.requiredPoints.clear();
                ar.requiredPoints.putAll(requirements);
            }
            ar.phase = RoutePhase.valueOf(rt.getString("Phase"));
            ar.lockedSections.clear();
            for (var s : rt.getList("Locked", Tag.TAG_STRING)) ar.lockedSections.add(s.getAsString());
            // Restore lock ownership, never observations which span a sampling outage.
            ar.wasOpen = rt.getBoolean("WasOpen");
            ar.intrusion = rt.getBoolean("Intrusion");
            ar.releaseTimerTicks = rt.getInt("Timer") > 0 ? releaseDelay(entry) : 0;
            ar.cancelRequested = rt.getBoolean("Cancel");
            ar.signalCommandedOpen = rt.getBoolean("Open");
            ar.lampFailure = rt.getBoolean("LampFailure");
            ar.needsReopen = rt.getBoolean("NeedsReopen") || ar.lampFailure;
            if (requirements == null) {
                ar.lampFailure = true;
                invalidLoadedRoute = true;
            }
            ar.approachLocked = rt.getBoolean("ApproachLocked");
            ar.firstSectionReleased = rt.getBoolean("FirstReleased");
            ar.enteredRoute = rt.getBoolean("Entered");
            ar.passageInvalid = rt.getBoolean("PassageInvalid");
            ar.commandedAspect = rt.getString("Aspect");
            // Restoring route ownership cannot restore field continuity or an opening command.
            if (ar.phase == RoutePhase.SIGNAL_OPEN || ar.signalCommandedOpen) {
                ar.signalCommandedOpen = false;
                ar.commandedAspect = stopAspectFor(entry);
                if (ar.phase == RoutePhase.SIGNAL_OPEN) ar.phase = RoutePhase.LOCKED;
                ar.needsReopen = true;
                invalidLoadedRoute = true;
            }
            activeRoutes.put(ar.routeId, ar);
        }

        for (var el : root.getList("BlockGates", Tag.TAG_COMPOUND)) {
            var gt = (CompoundTag) el;
            var bg = blockGates.get(gt.getString("Id"));
            if (bg == null) continue;
            bg.dropButtons();
            bg.jsbj = gt.getBoolean("Jsbj");
            bg.fsbj = gt.getBoolean("Fsbj");
        }
        saveDirty = invalidLoadedRoute;
    }

    // Only the generated unrestricted default follows the forward indications.
    // User lamp and cab-code graphs are evaluated independently, after the permission check.
    private String automaticDefault(RouteEntry entry, String value) {
        if (!"L".equals(value) || !entry.isDeparture(table)) return value;
        var gate = table.blockGates().get(entry.blockGateId());
        return gate != null && gate.profile().equipment().automatic()
                ? blockGates.get(gate.gateId()).availableAspect(gate.profile()) : value;
    }

    static String deriveTrackCode(RouteEntry entry, String commandedAspect) {
        if (!entry.trainRoute() || entry.trackCode().isEmpty() || commandedAspect == null) {
            return "";
        }
        if (Set.of("H", "A", "B").contains(commandedAspect)
                || !CbiConditionHooks.isValidAspectCode(commandedAspect)) return "";
        String code = entry.trackCode();
        return RailwayOutputs.CAB_CODE.choices().contains(code) && !"无码".equals(code) ? code : "";
    }

    private boolean provesCommandedCode(String id, String requested) {
        if ("HB".equals(requested)) {
            var feedback = signalFeedbackValue(id);
            var signal = table.signals().get(id);
            if (signal == null || feedback.valid() != Value.ON || feedback.provedLamps().isEmpty()) {
                return false;
            }
            var expected = CbiField.lampTargets(signal.lamps(), requested);
            return !expected.isEmpty() && feedback.provedLamps().equals(expected);
        }
        return provesOpen(id, requested);
    }

    private boolean provesOpen(String id, String requested) {
        var feedback = signalFeedbackValue(id);
        var signal = table.signals().get(id);
        if (signal == null || !feedback.hasOpenAspectProof()
                || "UUS".equals(requested) != feedback.flashingYellow()) return false;
        return feedback.provedLamps().equals(CbiField.lampTargets(signal.lamps(), requested));
    }
}
