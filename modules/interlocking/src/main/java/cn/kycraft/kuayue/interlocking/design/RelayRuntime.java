package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value.*;
import static cn.kycraft.kuayue.interlocking.design.RelayKernel.*;
import static cn.kycraft.kuayue.interlocking.design.RelayPlan.*;

import java.util.*;

/** Server-side electrical state. Neither editor switches nor chunk ticks enter this class. */
final class RelayRuntime {
    final RelayPlan plan;
    private final RelayKernel k;
    final BitSet installed = new BitSet(), up = new BitSet();
    final int[] islands;
    final Map<String, Integer> endpoints = new HashMap<>();
    final Map<String, BitSet> multiEndpoints = new HashMap<>();
    final Map<Page, Value> inputs = new HashMap<>();
    private final Set<Page> explicitUnknown = new HashSet<>();
    final Map<String, Value> memory = new HashMap<>();

    final Map<String, LogicExecution.Pending> pending = new HashMap<>();
    final Map<String, Map<String, String>> lamps = new HashMap<>(), codes = new HashMap<>();
    final Map<String, OutputTypes.Command> outputs = new HashMap<>();
    final Map<String, DepartureDisplay.Selection> departures = new HashMap<>();
    final Map<String, Integer> selections = new HashMap<>();
    final Map<String, Integer> points = new HashMap<>();

    private static final class Panel {
        final Map<String, Integer> lights = new HashMap<>();
        final Set<String> bells = new HashSet<>();
    }

    private final Map<Integer, Panel> panels = new HashMap<>();

    Map<String, Integer> panel(int island) {
        var panel = panels.get(island);
        return panel == null ? Map.of() : panel.lights;
    }

    Set<String> ringing(int island) {
        var panel = panels.get(island);
        return panel == null ? Set.of() : panel.bells;
    }

    void clearPanels() {
        panels.clear();
    }
    long due = 0, evaluations;
    String fault = "";
    private final Set<Object> failedContacts = new HashSet<>();

    private void failed(Object contact, RuntimeException cause) {
        if (failedContacts.add(contact)) com.mojang.logging.LogUtils.getLogger()
                .warn("6502 {} 接点 {} 读取异常，本次为未知", plan.sheets, contact, cause);
    }

    private void restored(Object contact) {
        if (!failedContacts.isEmpty() && failedContacts.remove(contact))
            com.mojang.logging.LogUtils.getLogger().info("6502 {} 接点 {} 已恢复", plan.sheets, contact);
    }
    boolean persistentChanged;

    // Flat arrays indexed by RelayKernel IDs
    private final int[] ownerIsland;
    private final BitSet[] ownerIslands;
    private final BitSet connectedIslands = new BitSet();
    private boolean topologyDirty = true;
    private final byte[] inputVal;
    private final boolean[] inputKnown;
    private final boolean[] explicitUnknownArr;
    private final byte[] coilMemory;
    private final LogicExecution.Pending[] coilPending;
    // One membership bit per winding, including removal and reinsertion between ticks.
    private final BitSet pendingCoils = new BitSet();

    // Incremental dirty tracking
    private boolean fullEval = true;
    private final int[] pendingDirtyPages;
    private int pendingDirtyPageCount;
    private final int[] pendingDirtyCoils;
    private int pendingDirtyCoilCount;
    private final int[] nextDirtyPages;
    private int nextDirtyPageCount;
    private final int[] nextDirtyCoils;
    private int nextDirtyCoilCount;
    private final int[] dirtyPageQueuedStamp;
    private final int[] dirtyCoilQueuedStamp;
    private int pendingQueueStamp = 1;
    private int nextQueueStamp = Integer.MAX_VALUE / 2;

    // Reusable propagation scratch buffers
    private final int[] propQueue;
    private final int[] propStampArr;
    private final int[] dirtyCoilsBuf;
    private final int[] dirtyCoilMark;
    private final int[] dirtyOutputsBuf;
    private final int[] dirtyOutputMark;
    private final int[] dirtyDeparturesBuf;
    private final int[] dirtyDepartureMark;
    private final int[] dirtyPanelsBuf;
    private final int[] dirtyPanelMark;
    private int propStamp = 1;

    // Reusable Frame evaluation scratch buffers (stamped per evaluation frame)
    private int frameStamp = 1;
    private final byte[] cacheVal;
    private final int[] cacheStamp;
    private final int[] busyStamp;
    private final byte[] tapVal;
    private final int[] tapStamp;
    private final byte[] driveVal;
    private final int[] driveStamp;
    private final int[] activeDriveStamp;
    private final int[] bfsQueue;
    private final boolean[] inTapQueue;
    private final int[] reachStamp;
    private final boolean[] reachCertain;
    private final int[] reachedList;
    private int activeDriveCount;
    private boolean sawCycle;
    private int curIsland;

    // Reusable external write frame buffer per tick/collect
    private int extEvalIsland = Integer.MIN_VALUE;
    private int extEvalStamp = -1;

    // Incremental standard telemetry cache
    boolean indicationDirty = true;
    private final BitSet dirtyIndications;
    private final BitSet lastTelemetryMask = new BitSet();
    private boolean hasTelemetryMask;
    private StationTelemetry.SignalSnapshot[] cachedSigSnaps;
    private StationTelemetry.SectionSnapshot[] cachedSecSnaps;
    private StationTelemetry.PointSnapshot[] cachedPtSnaps;
    private StationTelemetry.BlockSnapshot[] cachedBlkSnaps;
    private StationTelemetry.ZoneSnapshot[] cachedZoneSnaps;
    private StationTelemetry.StationTelemetrySnapshot cachedTelemetry;

    RelayRuntime(RelayPlan plan) {
        this.plan = plan;
        this.k = plan.kernel;
        islands = new int[plan.racks];
        Arrays.fill(islands, -1);

        ownerIsland = new int[k.ownerCount];
        Arrays.fill(ownerIsland, -1);
        ownerIslands = new BitSet[k.ownerCount];
        dirtyIndications = new BitSet(k.indTotalCount);
        cachedSigSnaps = new StationTelemetry.SignalSnapshot[k.indSigCount];
        cachedSecSnaps = new StationTelemetry.SectionSnapshot[k.indSecCount];
        cachedPtSnaps = new StationTelemetry.PointSnapshot[k.indPtCount];
        cachedBlkSnaps = new StationTelemetry.BlockSnapshot[k.indBlkCount];
        cachedZoneSnaps = new StationTelemetry.ZoneSnapshot[k.indZoneCount];
        inputVal = new byte[k.pageCount];
        Arrays.fill(inputVal, VAL_UNKNOWN);
        inputKnown = new boolean[k.pageCount];
        explicitUnknownArr = new boolean[k.pageCount];
        coilMemory = new byte[k.coilCount];
        coilPending = new LogicExecution.Pending[k.coilCount];
        pendingDirtyPages = new int[Math.max(1, k.pageCount)];
        pendingDirtyCoils = new int[Math.max(1, k.coilCount)];
        nextDirtyPages = new int[Math.max(1, k.pageCount)];
        nextDirtyCoils = new int[Math.max(1, k.coilCount)];
        dirtyPageQueuedStamp = new int[k.pageCount];
        dirtyCoilQueuedStamp = new int[k.coilCount];

        propQueue = new int[Math.max(1, k.revNodeCount)];
        propStampArr = new int[k.revNodeCount];
        dirtyCoilsBuf = new int[Math.max(1, k.coilCount)];
        dirtyCoilMark = new int[k.coilCount];
        dirtyOutputsBuf = new int[Math.max(1, k.outputCount)];
        dirtyOutputMark = new int[k.outputCount];
        dirtyDeparturesBuf = new int[Math.max(1, k.departureCount)];
        dirtyDepartureMark = new int[k.departureCount];
        dirtyPanelsBuf = new int[Math.max(1, k.panelCount)];
        dirtyPanelMark = new int[k.panelCount];

        cacheVal = new byte[k.pageCount];
        cacheStamp = new int[k.pageCount];
        busyStamp = new int[k.pageCount];
        tapVal = new byte[k.tapCount];
        tapStamp = new int[k.tapCount];
        driveVal = new byte[k.sourceCount];
        driveStamp = new int[k.sourceCount];
        activeDriveStamp = new int[k.sourceCount];
        bfsQueue = new int[Math.max(1, k.tapCount)];
        inTapQueue = new boolean[k.tapCount];
        reachStamp = new int[k.tapCount];
        reachCertain = new boolean[k.tapCount];
        reachedList = new int[Math.max(1, k.tapCount)];
    }

    void wake() {
        topologyDirty = true;
        extEvalStamp = -1;
        due = 0;
        fullEval = true;
        markAllIndicationsDirty();
    }

    private void markAllIndicationsDirty() {
        indicationDirty = true;
        if (k.indTotalCount > 0) dirtyIndications.set(0, k.indTotalCount);
        cachedTelemetry = null;
    }

    private void markNodeIndicationsDirty(int node) {
        if (node < 0 || node >= k.revNodeCount) return;
        int start = k.revIndicationHead[node];
        int end = k.revIndicationHead[node + 1];
        if (start < end) {
            indicationDirty = true;
            cachedTelemetry = null;
            for (int i = start; i < end; i++) dirtyIndications.set(k.revIndicationTo[i]);
        }
    }

    private void propagateIndications(int[] changedCoils, int count) {
        if (count == 0 || k.indTotalCount == 0) return;
        int mark = nextPropStamp();
        int qHead = 0, qTail = 0;
        for (int i = 0; i < count; i++) {
            int page = k.coilPage[changedCoils[i]];
            if (page < 0 || page >= k.revNodeCount || propStampArr[page] == mark) continue;
            propStampArr[page] = mark;
            propQueue[qTail++] = page;
        }
        while (qHead < qTail) {
            int node = propQueue[qHead++];
            markNodeIndicationsDirty(node);
            for (int i = k.revNodeHead[node]; i < k.revNodeHead[node + 1]; i++) {
                int next = k.revNodeTo[i];
                if (propStampArr[next] != mark) {
                    propStampArr[next] = mark;
                    propQueue[qTail++] = next;
                }
            }
        }
    }

    private void queueDirtyPage(int pid) {
        if (pid < 0 || fullEval) return;
        if (dirtyPageQueuedStamp[pid] != pendingQueueStamp) {
            dirtyPageQueuedStamp[pid] = pendingQueueStamp;
            pendingDirtyPages[pendingDirtyPageCount++] = pid;
        }
    }

    private void queueDirtyCoil(int c) {
        if (c < 0 || fullEval) return;
        if (dirtyCoilQueuedStamp[c] != pendingQueueStamp) {
            dirtyCoilQueuedStamp[c] = pendingQueueStamp;
            pendingDirtyCoils[pendingDirtyCoilCount++] = c;
        }
    }

    private void queueNextDirtyPage(int pid) {
        if (pid < 0) return;
        if (dirtyPageQueuedStamp[pid] != nextQueueStamp) {
            dirtyPageQueuedStamp[pid] = nextQueueStamp;
            nextDirtyPages[nextDirtyPageCount++] = pid;
        }
    }

    private void queueNextDirtyCoil(int c) {
        if (c < 0) return;
        if (dirtyCoilQueuedStamp[c] != nextQueueStamp) {
            dirtyCoilQueuedStamp[c] = nextQueueStamp;
            nextDirtyCoils[nextDirtyCoilCount++] = c;
        }
    }

    private void notifyInputChanged(int pid, boolean wasKnown, boolean isKnown) {
        queueDirtyPage(pid);
        markNodeIndicationsDirty(pid);
        if (wasKnown != isKnown) {
            for (int i = k.observedByBaseHead[pid]; i < k.observedByBaseHead[pid + 1]; i++) {
                int obs = k.observedByBaseList[i];
                queueDirtyPage(obs);
                markNodeIndicationsDirty(obs);
            }
        }
        due = 0;
        extEvalStamp = -1;
    }

    void input(String owner, String port, Value value) {
        var key = new Page(owner, port);
        Integer pidObj = k.pageIds.get(key);
        boolean wasExplicit = explicitUnknown.remove(key);
        Value old = value == UNKNOWN ? inputs.remove(key) : inputs.put(key, value);
        Value oldEff = old == null ? UNKNOWN : old;
        if (pidObj != null) {
            int pid = pidObj;
            boolean wasKnown = inputKnown[pid];
            boolean isKnown = InterlockingProject.inputKnown(port, value);
            inputKnown[pid] = isKnown;
            inputVal[pid] = fromValue(value);
            explicitUnknownArr[pid] = false;
            if (oldEff != value || wasExplicit || wasKnown != isKnown) {
                notifyInputChanged(pid, wasKnown, isKnown);
            }
        } else if (oldEff != value || wasExplicit) {
            due = 0;
            extEvalStamp = -1;
        }
    }

    void deliverExternal(Page key, Value value) {
        boolean changedExplicit;
        if (value == UNKNOWN) changedExplicit = explicitUnknown.add(key);
        else changedExplicit = explicitUnknown.remove(key);
        Value old = value == UNKNOWN ? inputs.remove(key) : inputs.put(key, value);
        Value oldEff = old == null ? UNKNOWN : old;
        Integer pidObj = k.pageIds.get(key);
        if (pidObj != null) {
            int pid = pidObj;
            boolean wasKnown = inputKnown[pid];
            boolean isKnown = InterlockingProject.inputKnown(key.member(), value);
            inputKnown[pid] = isKnown;
            inputVal[pid] = fromValue(value);
            explicitUnknownArr[pid] = value == UNKNOWN;
            if (oldEff != value || changedExplicit || wasKnown != isKnown) {
                notifyInputChanged(pid, wasKnown, isKnown);
            }
        } else if (oldEff != value || changedExplicit) {
            due = 0;
            extEvalStamp = -1;
        }
    }

    void clearOwnerInputs(String owner) {
        boolean removed = false;
        var it = inputs.keySet().iterator();
        while (it.hasNext()) {
            Page p = it.next();
            if (p.owner().equals(owner)) {
                it.remove();
                removed = true;
                Integer pid = k.pageIds.get(p);
                if (pid != null) {
                    boolean wasKnown = inputKnown[pid];
                    inputVal[pid] = VAL_UNKNOWN;
                    inputKnown[pid] = false;
                    explicitUnknownArr[pid] = false;
                    notifyInputChanged(pid, wasKnown, false);
                }
            }
        }
        var eit = explicitUnknown.iterator();
        while (eit.hasNext()) {
            Page p = eit.next();
            if (p.owner().equals(owner)) {
                eit.remove();
                removed = true;
                Integer pid = k.pageIds.get(p);
                if (pid != null) {
                    explicitUnknownArr[pid] = false;
                    notifyInputChanged(pid, inputKnown[pid], inputKnown[pid]);
                }
            }
        }
        if (removed) {
            due = 0;
            extEvalStamp = -1;
        }
    }

    void disconnect(String owner) {
        endpoints.remove(owner);
        multiEndpoints.remove(owner);
        Integer oid = k.ownerIds.get(owner);
        if (oid != null) {
            ownerIsland[oid] = -1;
            ownerIslands[oid] = null;
        }
        clearOwnerInputs(owner);
        wake();
        extEvalStamp = -1;
    }

    void setOwnerIslands(String owner, int... islandIds) {
        var bits = new BitSet();
        if (islandIds != null) {
            for (int id : islandIds) if (id >= 0) bits.set(id);
        }
        if (bits.isEmpty()) {
            clearOwnerIslands(owner);
            return;
        }
        int first = bits.nextSetBit(0);
        endpoints.put(owner, first);
        if (bits.cardinality() == 1) {
            multiEndpoints.remove(owner);
        } else {
            multiEndpoints.put(owner, bits);
        }
        Integer oid = k.ownerIds.get(owner);
        if (oid != null) {
            if (bits.cardinality() == 1) {
                ownerIsland[oid] = first;
                ownerIslands[oid] = null;
            } else {
                ownerIsland[oid] = -2;
                ownerIslands[oid] = (BitSet) bits.clone();
            }
        }
        wake();
    }

    void addOwnerIsland(String owner, int islandId) {
        if (islandId < 0) return;
        var bits = new BitSet();
        var existingMulti = multiEndpoints.get(owner);
        if (existingMulti != null) bits.or(existingMulti);
        Integer existing = endpoints.get(owner);
        if (existing != null && existing >= 0) bits.set(existing);
        bits.set(islandId);
        int first = bits.nextSetBit(0);
        endpoints.put(owner, first);
        if (bits.cardinality() == 1) {
            multiEndpoints.remove(owner);
        } else {
            multiEndpoints.put(owner, bits);
        }
        Integer oid = k.ownerIds.get(owner);
        if (oid != null) {
            if (bits.cardinality() == 1) {
                ownerIsland[oid] = first;
                ownerIslands[oid] = null;
            } else {
                ownerIsland[oid] = -2;
                ownerIslands[oid] = (BitSet) bits.clone();
            }
        }
        wake();
    }

    /** Interrupt continuous excitation on an actual fault. Release delays retain their deadline. */
    void interruptPickup() {
        if (pending.entrySet().removeIf(e -> e.getValue().target() == Value.ON)) {
            persistentChanged = true;
            wake();
        }
    }

    void clearOwnerIslands(String owner) {
        endpoints.remove(owner);
        multiEndpoints.remove(owner);
        Integer oid = k.ownerIds.get(owner);
        if (oid != null) {
            ownerIsland[oid] = -1;
            ownerIslands[oid] = null;
        }
        wake();
    }

    boolean hasOwnerIsland(String owner) {
        if (plan.rackOf.containsKey(owner)) return islands[plan.rackOf.get(owner)] >= 0;
        if (multiEndpoints.containsKey(owner)) return !multiEndpoints.get(owner).isEmpty();
        return endpoints.getOrDefault(owner, -1) >= 0;
    }

    boolean isOwnerConnectedToIsland(int ownerId, int island) {
        if (island < 0 || ownerId < 0 || ownerId >= k.ownerCount) return false;
        int rack = k.ownerRack[ownerId];
        if (rack >= 0) return islands[rack] == island;
        int ep = ownerIsland[ownerId];
        if (ep >= 0) return ep == island;
        if (ep == -2) return ownerIslands[ownerId] != null && ownerIslands[ownerId].get(island);
        return false;
    }

    void insert(Socket s, boolean present) {
        boolean changed = installed.get(s.index()) != present;
        installed.set(s.index(), present);
        if (s.copy() == 0 && !present) {
            var w = plan.coils.get(s.page());
            var kind = w == null ? RelayKind.NEUTRAL_COIL : w.out().relayKind(s.page());
            if (kind != RelayKind.LATCH_COIL) {
                memory.put(s.page().id(), OFF);
                Integer pid = k.pageIds.get(s.page());
                if (pid != null && k.pageCoilIdx[pid] >= 0) {
                    coilMemory[k.pageCoilIdx[pid]] = VAL_OFF;
                }
            }
            pending.remove(s.page().id());
            Integer pid = k.pageIds.get(s.page());
            if (pid != null && k.pageCoilIdx[pid] >= 0) {
                int c = k.pageCoilIdx[pid];
                coilPending[c] = null;
                pendingCoils.clear(c);
            }
        }
        if (changed) {
            Integer pid = k.pageIds.get(s.page());
            if (pid != null && k.pageCoilIdx[pid] >= 0) {
                queueDirtyPage(pid);
                queueDirtyCoil(k.pageCoilIdx[pid]);
            }
            persistentChanged = true;
            due = 0;
            extEvalStamp = -1;
        } else {
            due = 0;
        }
    }

    int island(String owner) {
        var i = plan.rackOf.get(owner);
        return i != null ? islands[i] : endpoints.getOrDefault(owner, -1);
    }

    private int islandById(int ownerId) {
        int rack = k.ownerRack[ownerId];
        if (rack >= 0) return islands[rack];
        int ep = ownerIsland[ownerId];
        if (ep == -2) {
            var bits = ownerIslands[ownerId];
            return bits == null ? -1 : bits.nextSetBit(0);
        }
        return ep;
    }

    private void collectOwnerIslands(int ownerId, Set<Integer> out) {
        int rack = k.ownerRack[ownerId];
        if (rack >= 0) {
            if (islands[rack] >= 0) out.add(islands[rack]);
            return;
        }
        int ep = ownerIsland[ownerId];
        if (ep >= 0) out.add(ep);
        else if (ep == -2 && ownerIslands[ownerId] != null) {
            var bits = ownerIslands[ownerId];
            for (int b = bits.nextSetBit(0); b >= 0; b = bits.nextSetBit(b + 1)) out.add(b);
        }
    }

    int writeIsland(ExternalWrite write) {
        String owner = write.sourceOwner();
        if (plan.rackOf.containsKey(owner)
                || plan.terminals.contains(owner)
                || plan.panelElements.containsKey(owner)) {
            return island(owner);
        }
        int referenced = findExprIsland(write.expr());
        if (referenced != Integer.MIN_VALUE) return referenced;
        for (int part : islands) if (part >= 0) return part;
        return -1;
    }

    private int findExprIsland(Expr e) {
        if (e.ref() != null) {
            String owner = e.ref().owner();
            int found = island(owner);
            if (found >= 0) return found;
            if (plan.rackOf.containsKey(owner)
                    || plan.terminals.contains(owner)
                    || plan.panelElements.containsKey(owner)) {
                return -1;
            }
        }
        for (var part : e.parts()) {
            int found = findExprIsland(part);
            if (found != Integer.MIN_VALUE) return found;
        }
        return Integer.MIN_VALUE;
    }

    void resetExternalEvalCache() {
        extEvalStamp = -1;
        extEvalIsland = Integer.MIN_VALUE;
    }

    Value evaluateExternal(ExternalWrite write) {
        int part = writeIsland(write);
        if (part < 0) return UNKNOWN;
        Integer idx = k.extWriteIds.get(write);
        if (idx == null) return UNKNOWN;
        try {
            if (extEvalStamp != frameStamp || extEvalIsland != part) {
                syncOwnerIslands();
                if (fullEval) syncMapsToArrays();
                beginFrame(part);
                extEvalStamp = frameStamp;
                extEvalIsland = part;
            }
            var result = toValue(eval(k.extWriteExpr[idx]));
            restored(write);
            return result;
        } catch (IllegalStateException | IllegalArgumentException invalid) {
            failed(write, invalid);
            return UNKNOWN;
        }
    }

    private void syncOwnerIslands() {
        if (!topologyDirty) return;
        connectedIslands.clear();
        for (int part : islands) if (part >= 0) connectedIslands.set(part);
        Arrays.fill(ownerIsland, -1);
        Arrays.fill(ownerIslands, null);
        for (var entry : endpoints.entrySet()) {
            Integer oid = k.ownerIds.get(entry.getKey());
            if (oid != null && entry.getValue() != null && entry.getValue() >= 0) {
                ownerIsland[oid] = entry.getValue();
                connectedIslands.set(entry.getValue());
            }
        }
        for (var entry : multiEndpoints.entrySet()) {
            Integer oid = k.ownerIds.get(entry.getKey());
            var bits = entry.getValue();
            if (oid == null || bits == null || bits.isEmpty()) continue;
            connectedIslands.or(bits);
            if (bits.cardinality() == 1) {
                ownerIsland[oid] = bits.nextSetBit(0);
                ownerIslands[oid] = null;
            } else {
                ownerIsland[oid] = -2;
                ownerIslands[oid] = (BitSet) bits.clone();
            }
        }
        topologyDirty = false;
    }

    private void syncMapsToArrays() {
        Arrays.fill(inputVal, VAL_UNKNOWN);
        Arrays.fill(inputKnown, false);
        Arrays.fill(explicitUnknownArr, false);
        for (var entry : inputs.entrySet()) {
            Integer pid = k.pageIds.get(entry.getKey());
            if (pid != null) {
                inputVal[pid] = fromValue(entry.getValue());
                inputKnown[pid] =
                        InterlockingProject.inputKnown(entry.getKey().member(), entry.getValue());
            }
        }
        for (var p : explicitUnknown) {
            Integer pid = k.pageIds.get(p);
            if (pid != null) explicitUnknownArr[pid] = true;
        }
        pendingCoils.clear();
        for (int c = 0; c < k.coilCount; c++) {
            var v = memory.get(k.coilPageIdStr[c]);
            coilMemory[c] = v == null ? k.coilInitial[c] : fromValue(v);
            var pend = pending.get(k.coilPageIdStr[c]);
            coilPending[c] = pend;
            if (pend != null) pendingCoils.set(c);
        }
    }

    private void beginFrame(int island) {
        this.curIsland = island;
        this.activeDriveCount = 0;
        this.sawCycle = false;
        frameStamp++;
        if (frameStamp >= Integer.MAX_VALUE - 16) {
            Arrays.fill(cacheStamp, 0);
            Arrays.fill(busyStamp, 0);
            Arrays.fill(tapStamp, 0);
            Arrays.fill(driveStamp, 0);
            Arrays.fill(activeDriveStamp, 0);
            Arrays.fill(reachStamp, 0);
            frameStamp = 1;
        }
    }

    private boolean connected(int ownerId) {
        int rack = k.ownerRack[ownerId];
        if (rack >= 0) return islands[rack] == curIsland;
        int ep = ownerIsland[ownerId];
        if (ep >= 0) return ep == curIsland;
        if (ep == -1) return true;
        return ownerIslands[ownerId] != null && ownerIslands[ownerId].get(curIsland);
    }

    private byte drive(int srcId) {
        if (driveStamp[srcId] == frameStamp) return driveVal[srcId];
        if (activeDriveStamp[srcId] == frameStamp) {
            sawCycle = true;
            return VAL_UNKNOWN;
        }
        activeDriveStamp[srcId] = frameStamp;
        activeDriveCount++;
        boolean outerCycle = sawCycle;
        sawCycle = false;
        byte value;
        try {
            int expr = k.sourceExprRoot[srcId];
            value = connected(k.sourceOwner[srcId]) && expr >= 0 ? eval(expr) : VAL_UNKNOWN;
        } finally {
            activeDriveStamp[srcId] = 0;
            activeDriveCount--;
        }
        boolean selfCycled = sawCycle;
        sawCycle = outerCycle || selfCycled;
        if (!selfCycled) {
            driveVal[srcId] = value;
            driveStamp[srcId] = frameStamp;
        }
        return value;
    }

    private byte solveTap(int tapId) {
        if (tapStamp[tapId] == frameStamp) return tapVal[tapId];
        if (!connected(k.tapOwner[tapId])) return VAL_UNKNOWN;
        boolean outerCycle = sawCycle;
        sawCycle = false;
        int stamp = frameStamp;
        // Use a dedicated local reach stamp? Wait: recursive drive() can call solveTap()!
        // So allocate only if nested (rare), otherwise use the fast reusable arrays.
        byte result;
        if (activeDriveCount == 0) {
            result = solveTapFlat(tapId, stamp);
        } else {
            result = solveTapIsolated(tapId);
        }
        sawCycle |= outerCycle;
        return result;
    }

    private byte solveTapFlat(int start, int stamp) {
        int qHead = 0, qTail = 0;
        int reached = 0;
        // A tap may become certain after an uncertain path has already reached it.
        // Only one pending visit per tap, but propagate an upgrade even after dequeue.
        int rs = nextPropStamp();
        bfsQueue[qTail++] = start;
        inTapQueue[start] = true;
        reachStamp[start] = rs;
        reachCertain[start] = true;
        reachedList[reached++] = start;
        byte result = VAL_OFF;
        while (qHead < qTail) {
            int at = bfsQueue[qHead++ % bfsQueue.length];
            inTapQueue[at] = false;
            boolean sure = reachCertain[at];
            for (int fi = k.feedHead[at]; fi < k.feedHead[at + 1]; fi++) {
                byte v = drive(k.feedSource[fi]);
                if (sure && v == VAL_ON) result = VAL_ON;
                else if (v != VAL_OFF && result == VAL_OFF) result = VAL_UNKNOWN;
            }
            for (int ei = k.edgeHead[at]; ei < k.edgeHead[at + 1]; ei++) {
                int to = k.edgeTo[ei];
                if (!connected(k.tapOwner[to])) continue;
                int ctrl = k.edgeControl[ei];
                byte pos = ctrl < 0 ? VAL_ON : drive(ctrl);
                if (k.edgeInverted[ei]) pos = invert(pos);
                if (pos == VAL_OFF) continue;
                boolean certain = sure && pos == VAL_ON;
                if (reachStamp[to] != rs) {
                    reachStamp[to] = rs;
                    reachCertain[to] = certain;
                    reachedList[reached++] = to;
                } else if (!reachCertain[to] && certain) {
                    reachCertain[to] = true;
                    if (inTapQueue[to]) continue;
                } else continue;
                inTapQueue[to] = true;
                bfsQueue[qTail++ % bfsQueue.length] = to;
            }
        }
        if (!sawCycle) {
            for (int i = 0; i < reached; i++) {
                int t = reachedList[i];
                if (reachCertain[t]) {
                    tapVal[t] = result;
                    tapStamp[t] = stamp;
                }
            }
        }
        return result;
    }

    private byte solveTapIsolated(int start) {
        var reach = new HashMap<Integer, Boolean>();
        var queue = new ArrayDeque<Integer>();
        queue.add(start);
        reach.put(start, true);
        byte result = VAL_OFF;
        while (!queue.isEmpty()) {
            int at = queue.removeFirst();
            boolean sure = reach.get(at);
            for (int fi = k.feedHead[at]; fi < k.feedHead[at + 1]; fi++) {
                byte v = drive(k.feedSource[fi]);
                if (sure && v == VAL_ON) result = VAL_ON;
                else if (v != VAL_OFF && result == VAL_OFF) result = VAL_UNKNOWN;
            }
            for (int ei = k.edgeHead[at]; ei < k.edgeHead[at + 1]; ei++) {
                int to = k.edgeTo[ei];
                if (!connected(k.tapOwner[to])) continue;
                int ctrl = k.edgeControl[ei];
                byte pos = ctrl < 0 ? VAL_ON : drive(ctrl);
                if (k.edgeInverted[ei]) pos = invert(pos);
                if (pos == VAL_OFF) continue;
                boolean certain = sure && pos == VAL_ON;
                var old = reach.get(to);
                if (old == null || !old && certain) {
                    reach.put(to, certain);
                    queue.addLast(to);
                }
            }
        }
        if (!sawCycle) {
            int stamp = frameStamp;
            for (var e : reach.entrySet()) {
                if (e.getValue()) {
                    int t = e.getKey();
                    tapVal[t] = result;
                    tapStamp[t] = stamp;
                }
            }
        }
        return result;
    }

    private byte readPage(int pid, int group) {
        if (!connected(k.pageOwner[pid])) return VAL_UNKNOWN;
        int sLen = k.pageSocketLen[pid];
        if (sLen > 0) {
            int bank = RelayKernel.bank(group, sLen);
            int sStart = k.pageSocketStart[pid];
            for (int i = 0; i <= bank; i++) {
                if (!installed.get(k.socketIdxFlat[sStart + i])) return VAL_UNKNOWN;
            }
        }
        if (cacheStamp[pid] == frameStamp) return cacheVal[pid];
        if (busyStamp[pid] == frameStamp) {
            Page p = k.pages[pid];
            throw new IllegalStateException(
                    "电路循环 " + plan.name(p.owner()) + " · " + plan.title(p));
        }
        busyStamp[pid] = frameStamp;
        byte value;
        switch (k.pageKind[pid]) {
            case KIND_STATE_COIL -> value = coilMemory[k.pageCoilIdx[pid]];
            case KIND_COMB_COIL -> value = eval(k.pageExprRoot[pid]);
            case KIND_LOGIC -> value = eval(k.pageExprRoot[pid]);
            case KIND_TAP -> {
                int tapId = k.pageTapId[pid];
                value = tapId >= 0 ? solveTap(tapId) : VAL_UNKNOWN;
            }
            case KIND_OBSERVED -> value = inputKnown[k.pageObservedOf[pid]] ? VAL_ON : VAL_OFF;
            default -> {
                value = inputVal[pid];
                if (value == VAL_UNKNOWN && !explicitUnknownArr[pid]) {
                    byte extInit = k.pageExtInitial[pid];
                    if (extInit != VAL_UNSET) value = extInit;
                }
            }
        }
        busyStamp[pid] = 0;
        if (activeDriveCount == 0 && !sawCycle) {
            cacheVal[pid] = value;
            cacheStamp[pid] = frameStamp;
        }
        return value;
    }

    private byte eval(int nodeId) {
        return switch (k.exprOp[nodeId]) {
            case OP_READ -> {
                int ref = k.exprRef[nodeId];
                yield ref < 0 ? VAL_UNKNOWN : readPage(ref, k.exprGroup[nodeId]);
            }
            case OP_TRUE -> VAL_ON;
            case OP_FALSE -> VAL_OFF;
            case OP_NOT ->
                    k.exprChildLen[nodeId] == 0
                            ? VAL_UNKNOWN
                            : invert(eval(k.exprChildren[k.exprChildStart[nodeId]]));
            case OP_AND -> {
                int len = k.exprChildLen[nodeId];
                if (len == 0) yield VAL_UNKNOWN;
                int start = k.exprChildStart[nodeId];
                boolean unknown = false;
                for (int i = 0; i < len; i++) {
                    byte v = eval(k.exprChildren[start + i]);
                    if (v == VAL_OFF) yield VAL_OFF;
                    if (v == VAL_UNKNOWN) unknown = true;
                }
                yield unknown ? VAL_UNKNOWN : VAL_ON;
            }
            case OP_OR -> {
                int len = k.exprChildLen[nodeId];
                if (len == 0) yield VAL_UNKNOWN;
                int start = k.exprChildStart[nodeId];
                boolean unknown = false;
                for (int i = 0; i < len; i++) {
                    byte v = eval(k.exprChildren[start + i]);
                    if (v == VAL_ON) yield VAL_ON;
                    if (v == VAL_UNKNOWN) unknown = true;
                }
                yield unknown ? VAL_UNKNOWN : VAL_OFF;
            }
            case OP_XOR -> {
                int len = k.exprChildLen[nodeId];
                if (len == 0) yield VAL_UNKNOWN;
                int start = k.exprChildStart[nodeId];
                boolean unknown = false, parity = false;
                for (int i = 0; i < len; i++) {
                    byte v = eval(k.exprChildren[start + i]);
                    if (v == VAL_UNKNOWN) unknown = true;
                    else if (v == VAL_ON) parity = !parity;
                }
                yield unknown ? VAL_UNKNOWN : parity ? VAL_ON : VAL_OFF;
            }
            default -> VAL_UNKNOWN;
        };
    }

    private int nextPropStamp() {
        propStamp++;
        if (propStamp >= Integer.MAX_VALUE - 16) {
            Arrays.fill(propStampArr, 0);
            Arrays.fill(reachStamp, 0);
            Arrays.fill(dirtyCoilMark, 0);
            Arrays.fill(dirtyOutputMark, 0);
            Arrays.fill(dirtyDepartureMark, 0);
            Arrays.fill(dirtyPanelMark, 0);
            propStamp = 1;
        }
        return propStamp;
    }

    private void evalOutput(int o) {
        var w = k.outputWinding[o];
        var n = w.out();
        String owner = k.outputOwner[o];
        int rStart = k.outputRowStart[o];
        int rLen = k.outputRowLen[o];
        if (k.outputIsPoints[o]) {
            int mask = LogicExecution.pointMask(4,
                    i -> toValue(eval(k.outputRowExpr[rStart + i])),
                    i -> k.outputRowWired[rStart + i]);
            points.put(owner, mask);
        } else if (n.op().rules()) {
            var bands = n.select(i -> toValue(eval(k.outputRowExpr[rStart + i])));
            var command = n.outputType().command(plan.schemas.get(owner), bands);
            outputs.put(owner, command);
            if (k.outputIsLamp[o]) lamps.put(owner, command.fields());
            if (k.outputIsCode[o]) {
                var recs = k.outputRecipients[o];
                var recIds = k.outputRecipientIds[o];
                for (int i = 0; i < recs.length; i++) {
                    if (islandById(recIds[i]) == curIsland) codes.put(recs[i], command.fields());
                }
            }
        }
    }

    private void evalDeparture(int d) {
        String owner = k.departureOwner[d];
        int part = islandById(k.departureOwnerId[d]);
        if (part < 0) {
            departures.remove(owner);
            selections.remove(owner);
            return;
        }
        var lookup = k.departureExitLookup[d];
        var pick = k.departureDisplay[d].select(page -> readPage(lookup.get(page.member()), 0) == VAL_ON);
        if (pick != DepartureDisplay.Selection.NONE) departures.put(owner, pick);
        else departures.remove(owner);
        if (pick.selected() != 0) selections.put(owner, pick.selected());
        else selections.remove(owner);
    }

    private void evalPanel(int pe) {
        String owner = k.panelOwner[pe];
        // The same element can be wired to independent rack groups through different desks.
        var display = panels.computeIfAbsent(curIsland, ignored -> new Panel());
        var ringing = display.bells;
        var panel = display.lights;
        if (readPage(k.panelBellPage[pe], 0) == VAL_ON) ringing.add(owner);
        else ringing.remove(owner);
        byte redVal = readPage(k.panelRedPage[pe], 0);
        boolean red = redVal == VAL_ON || (redVal == VAL_UNKNOWN && k.panelHasRed[pe]);
        if (red
                || readPage(k.panelWhitePage[pe], 0) == VAL_ON
                || readPage(k.panelLitPage[pe], 0) == VAL_ON) {
            panel.put(owner, (red ? 3 : 1) + (readPage(k.panelFlashPage[pe], 0) == VAL_ON ? 1 : 0));
        } else {
            panel.remove(owner);
        }
    }

    boolean tick(long now) {
        if (now < due) return false;
        evaluations++;
        extEvalStamp = -1;
        long nextDue = Long.MAX_VALUE;
        fault = "";
        boolean doFull = fullEval;
        fullEval = false;
        boolean memOrPendChanged = false;

        try {
            if (doFull) {
                syncOwnerIslands();
                syncMapsToArrays();
                outputs.clear();
                lamps.clear();
                selections.clear();
                departures.clear();
                points.clear();
                codes.clear();
                clearPanels();
                up.clear();
                pendingDirtyPageCount = 0;
                pendingDirtyCoilCount = 0;
                nextDirtyPageCount = 0;
                nextDirtyCoilCount = 0;
                pendingQueueStamp++;
                if (pendingQueueStamp >= Integer.MAX_VALUE / 2 - 16) {
                    Arrays.fill(dirtyPageQueuedStamp, 0);
                    Arrays.fill(dirtyCoilQueuedStamp, 0);
                    pendingQueueStamp = 1;
                    nextQueueStamp = Integer.MAX_VALUE / 2;
                }

                // Evaluate per-island (reuse one stamp per island)
                var islandSet = new HashSet<Integer>();
                for (int part : islands) if (part >= 0) islandSet.add(part);
                for (int oid = 0; oid < k.ownerCount; oid++) {
                    int ep = ownerIsland[oid];
                    if (ep >= 0) islandSet.add(ep);
                    else if (ep == -2 && ownerIslands[oid] != null) {
                        var bits = ownerIslands[oid];
                        for (int b = bits.nextSetBit(0); b >= 0; b = bits.nextSetBit(b + 1))
                            islandSet.add(b);
                    }
                }

                var activeIslands = new int[islandSet.size()];
                int ai = 0;
                for (int part : islandSet) activeIslands[ai++] = part;

                // Track changed state coils directly
                var changedCoils = new int[Math.max(1, k.coilCount)];
                var changedVals = new byte[Math.max(1, k.coilCount)];
                int changedCount = 0;
                pendingCoils.clear();

                for (int part : activeIslands) {
                    beginFrame(part);
                    for (int c = 0; c < k.coilCount; c++) {
                        if (islandById(k.coilOwner[c]) != part) continue;
                        byte old = readPage(k.coilPage[c], 0);
                        if (old == VAL_ON) {
                            int sStart = k.coilSocketStart[c];
                            int sEnd = sStart + k.coilSocketLen[c];
                            for (int si = sStart; si < sEnd; si++) {
                                int idx = k.socketIdxFlat[si];
                                if (!installed.get(idx)) break;
                                up.set(idx);
                            }
                        }
                        if (old == VAL_UNKNOWN || !k.coilIsState[c]) continue;
                        var prev = coilPending[c];
                        var result =
                                LogicExecution.transition(
                                        now,
                                        VALUES[old],
                                        toValue(eval(k.coilSetExpr[c])),
                                        toValue(eval(k.coilResetExpr[c])),
                                        k.coilConflict[c],
                                        k.coilRelayKind[c],
                                        k.coilSetDelay[c],
                                        k.coilResetDelay[c],
                                        prev);
                        var np = result.pending();
                        if (!Objects.equals(prev, np)) memOrPendChanged = true;
                        coilPending[c] = np;
                        if (np != null) {
                            pendingCoils.set(c);
                            nextDue = Math.min(nextDue, np.due());
                        }
                        byte nv = fromValue(result.value());
                        if (nv != old) {
                            changedCoils[changedCount] = c;
                            changedVals[changedCount] = nv;
                            changedCount++;
                            nextDue = Math.min(nextDue, now + 1);
                            memOrPendChanged = true;
                        }
                    }
                    for (int o = 0; o < k.outputCount; o++) {
                        if (k.outputIsCode[o]) {
                            boolean applies = false;
                            for (int recId : k.outputRecipientIds[o]) {
                                if (isOwnerConnectedToIsland(recId, part)) {
                                    applies = true;
                                    break;
                                }
                            }
                            if (applies) evalOutput(o);
                        } else if (isOwnerConnectedToIsland(k.outputOwnerId[o], part)) {
                            evalOutput(o);
                        }
                    }
                    for (int d = 0; d < k.departureCount; d++) {
                        if (isOwnerConnectedToIsland(k.departureOwnerId[d], part)) evalDeparture(d);
                    }
                    for (int pe = 0; pe < k.panelCount; pe++) {
                        if (isOwnerConnectedToIsland(k.panelOwnerId[pe], part)) evalPanel(pe);
                    }
                }

                // Commit state changes and sync maps
                pending.clear();
                for (int c = pendingCoils.nextSetBit(0); c >= 0; c = pendingCoils.nextSetBit(c + 1)) {
                    pending.put(k.coilPageIdStr[c], coilPending[c]);
                }
                for (int i = 0; i < changedCount; i++) {
                    int c = changedCoils[i];
                    byte nv = changedVals[i];
                    coilMemory[c] = nv;
                    memory.put(k.coilPageIdStr[c], VALUES[nv]);
                    queueNextDirtyPage(k.coilPage[c]);
                    queueNextDirtyCoil(c);
                }
                propagateIndications(changedCoils, changedCount);
            } else {
                // Incremental tick: propagate from queued dirty pages/coils + due pending timers
                int mark = nextPropStamp();
                int qHead = 0, qTail = 0;
                int dCoils = 0, dOutputs = 0, dDeps = 0, dPanels = 0;

                for (int i = 0; i < pendingDirtyPageCount; i++) {
                    int pid = pendingDirtyPages[i];
                    if (propStampArr[pid] != mark) {
                        propStampArr[pid] = mark;
                        propQueue[qTail++] = pid;
                    }
                }
                pendingDirtyPageCount = 0;
                for (int i = 0; i < pendingDirtyCoilCount; i++) {
                    int c = pendingDirtyCoils[i];
                    if (dirtyCoilMark[c] != mark) {
                        dirtyCoilMark[c] = mark;
                        dirtyCoilsBuf[dCoils++] = c;
                    }
                }
                pendingDirtyCoilCount = 0;
                pendingQueueStamp++;
                if (pendingQueueStamp >= Integer.MAX_VALUE / 2 - 16) {
                    Arrays.fill(dirtyPageQueuedStamp, 0);
                    Arrays.fill(dirtyCoilQueuedStamp, 0);
                    pendingQueueStamp = 1;
                    nextQueueStamp = Integer.MAX_VALUE / 2;
                }

                // Any pending timer that is due <= now must be re-evaluated
                for (int c = pendingCoils.nextSetBit(0); c >= 0; c = pendingCoils.nextSetBit(c + 1)) {
                    var pend = coilPending[c];
                    if (pend != null && pend.due() <= now && dirtyCoilMark[c] != mark) {
                        dirtyCoilMark[c] = mark;
                        dirtyCoilsBuf[dCoils++] = c;
                    }
                }

                // BFS over direct reverse dependency graph
                while (qHead < qTail) {
                    int node = propQueue[qHead++];
                    markNodeIndicationsDirty(node);
                    for (int i = k.revCoilHead[node]; i < k.revCoilHead[node + 1]; i++) {
                        int c = k.revCoilTo[i];
                        if (dirtyCoilMark[c] != mark) {
                            dirtyCoilMark[c] = mark;
                            dirtyCoilsBuf[dCoils++] = c;
                        }
                    }
                    for (int i = k.revOutputHead[node]; i < k.revOutputHead[node + 1]; i++) {
                        int o = k.revOutputTo[i];
                        if (dirtyOutputMark[o] != mark) {
                            dirtyOutputMark[o] = mark;
                            dirtyOutputsBuf[dOutputs++] = o;
                        }
                    }
                    for (int i = k.revDepartureHead[node]; i < k.revDepartureHead[node + 1]; i++) {
                        int d = k.revDepartureTo[i];
                        if (dirtyDepartureMark[d] != mark) {
                            dirtyDepartureMark[d] = mark;
                            dirtyDeparturesBuf[dDeps++] = d;
                        }
                    }
                    for (int i = k.revPanelHead[node]; i < k.revPanelHead[node + 1]; i++) {
                        int pe = k.revPanelTo[i];
                        if (dirtyPanelMark[pe] != mark) {
                            dirtyPanelMark[pe] = mark;
                            dirtyPanelsBuf[dPanels++] = pe;
                        }
                    }
                    for (int i = k.revNodeHead[node]; i < k.revNodeHead[node + 1]; i++) {
                        int next = k.revNodeTo[i];
                        if (propStampArr[next] != mark) {
                            propStampArr[next] = mark;
                            propQueue[qTail++] = next;
                        }
                    }
                }

                // Collect unique islands touched by dirty items
                var touched = new HashSet<Integer>();
                for (int i = 0; i < dCoils; i++) {
                    collectOwnerIslands(k.coilOwner[dirtyCoilsBuf[i]], touched);
                }
                for (int i = 0; i < dOutputs; i++) {
                    int o = dirtyOutputsBuf[i];
                    if (k.outputIsCode[o]) {
                        for (int recId : k.outputRecipientIds[o])
                            collectOwnerIslands(recId, touched);
                    } else {
                        collectOwnerIslands(k.outputOwnerId[o], touched);
                    }
                }
                for (int i = 0; i < dDeps; i++) {
                    collectOwnerIslands(k.departureOwnerId[dirtyDeparturesBuf[i]], touched);
                }
                for (int i = 0; i < dPanels; i++) {
                    collectOwnerIslands(k.panelOwnerId[dirtyPanelsBuf[i]], touched);
                }

                var changedCoils = new int[Math.max(1, dCoils)];
                var changedVals = new byte[Math.max(1, dCoils)];
                int changedCount = 0;

                for (int part : touched) {
                    beginFrame(part);
                    for (int i = 0; i < dCoils; i++) {
                        int c = dirtyCoilsBuf[i];
                        if (islandById(k.coilOwner[c]) != part) continue;
                        byte old = readPage(k.coilPage[c], 0);
                        int sStart = k.coilSocketStart[c];
                        int sEnd = sStart + k.coilSocketLen[c];
                        if (old == VAL_ON) {
                            boolean live = true;
                            for (int si = sStart; si < sEnd; si++) {
                                int idx = k.socketIdxFlat[si];
                                if (!installed.get(idx)) live = false;
                                if (live) up.set(idx);
                                else up.clear(idx);
                            }
                        } else {
                            for (int si = sStart; si < sEnd; si++) {
                                up.clear(k.socketIdxFlat[si]);
                            }
                        }
                        if (old == VAL_UNKNOWN || !k.coilIsState[c]) continue;
                        var prev = coilPending[c];
                        var result =
                                LogicExecution.transition(
                                        now,
                                        VALUES[old],
                                        toValue(eval(k.coilSetExpr[c])),
                                        toValue(eval(k.coilResetExpr[c])),
                                        k.coilConflict[c],
                                        k.coilRelayKind[c],
                                        k.coilSetDelay[c],
                                        k.coilResetDelay[c],
                                        prev);
                        var np = result.pending();
                        if (!Objects.equals(prev, np)) {
                            memOrPendChanged = true;
                            coilPending[c] = np;
                            if (np != null) {
                                pending.put(k.coilPageIdStr[c], np);
                                pendingCoils.set(c);
                            } else {
                                pending.remove(k.coilPageIdStr[c]);
                                pendingCoils.clear(c);
                            }
                        }
                        byte nv = fromValue(result.value());
                        if (nv != old) {
                            changedCoils[changedCount] = c;
                            changedVals[changedCount] = nv;
                            changedCount++;
                            nextDue = Math.min(nextDue, now + 1);
                            memOrPendChanged = true;
                        }
                    }
                    for (int i = 0; i < dOutputs; i++) {
                        int o = dirtyOutputsBuf[i];
                        if (k.outputIsCode[o]) {
                            boolean applies = false;
                            for (int recId : k.outputRecipientIds[o]) {
                                if (isOwnerConnectedToIsland(recId, part)) {
                                    applies = true;
                                    break;
                                }
                            }
                            if (applies) evalOutput(o);
                        } else if (isOwnerConnectedToIsland(k.outputOwnerId[o], part)) {
                            evalOutput(o);
                        }
                    }
                    for (int i = 0; i < dDeps; i++) {
                        int d = dirtyDeparturesBuf[i];
                        if (isOwnerConnectedToIsland(k.departureOwnerId[d], part)) evalDeparture(d);
                    }
                    for (int i = 0; i < dPanels; i++) {
                        int pe = dirtyPanelsBuf[i];
                        if (isOwnerConnectedToIsland(k.panelOwnerId[pe], part)) evalPanel(pe);
                    }
                }

                for (int c = pendingCoils.nextSetBit(0); c >= 0; c = pendingCoils.nextSetBit(c + 1))
                    nextDue = Math.min(nextDue, coilPending[c].due());

                for (int i = 0; i < changedCount; i++) {
                    int c = changedCoils[i];
                    byte nv = changedVals[i];
                    coilMemory[c] = nv;
                    memory.put(k.coilPageIdStr[c], VALUES[nv]);
                    queueNextDirtyPage(k.coilPage[c]);
                    queueNextDirtyCoil(c);
                }
                propagateIndications(changedCoils, changedCount);
            }

            // Move next-tick dirty seeds into pendingDirty for the following tick
            for (int i = 0; i < nextDirtyPageCount; i++) queueDirtyPage(nextDirtyPages[i]);
            nextDirtyPageCount = 0;
            for (int i = 0; i < nextDirtyCoilCount; i++) queueDirtyCoil(nextDirtyCoils[i]);
            nextDirtyCoilCount = 0;
            nextQueueStamp++;
            if (nextQueueStamp >= Integer.MAX_VALUE - 16) {
                Arrays.fill(dirtyPageQueuedStamp, 0);
                Arrays.fill(dirtyCoilQueuedStamp, 0);
                pendingQueueStamp = 1;
                nextQueueStamp = Integer.MAX_VALUE / 2;
            }

            due = nextDue;
            if (memOrPendChanged) persistentChanged = true;
        } catch (IllegalStateException | IllegalArgumentException invalid) {
            fault = invalid.getMessage();
            outputs.clear();
            lamps.clear();
            selections.clear();
            departures.clear();
            points.clear();
            codes.clear();
            clearPanels();
            up.clear();
            if (!pending.isEmpty()) persistentChanged = true;
            pending.clear();
            Arrays.fill(coilPending, null);
            pendingCoils.clear();
            due = Long.MAX_VALUE;
            fullEval = true;
            markAllIndicationsDirty();
        }
        return true;
    }

    private int allowedIslandForOwner(
            int ownerId, java.util.function.IntPredicate islandAllowed) {
        if (ownerId < 0 || ownerId >= k.ownerCount) return -1;
        int rack = k.ownerRack[ownerId];
        if (rack >= 0) {
            int isl = islands[rack];
            return isl >= 0 && islandAllowed.test(isl) ? isl : -1;
        }
        int ep = ownerIsland[ownerId];
        if (ep >= 0) return islandAllowed.test(ep) ? ep : -1;
        if (ep == -2 && ownerIslands[ownerId] != null) {
            var bits = ownerIslands[ownerId];
            for (int b = bits.nextSetBit(0); b >= 0; b = bits.nextSetBit(b + 1)) {
                if (islandAllowed.test(b)) return b;
            }
        }
        return -1;
    }

    private byte sampleIndPage(
            int pid,
            java.util.function.IntPredicate islandAllowed,
            int[] lastFrameIsland) {
        if (pid < 0 || !fault.isEmpty()) return VAL_UNKNOWN;
        int isl = allowedIslandForOwner(k.pageOwner[pid], islandAllowed);
        if (isl < 0) return VAL_UNKNOWN;
        try {
            if (lastFrameIsland[0] != isl) {
                beginFrame(isl);
                lastFrameIsland[0] = isl;
            }
            byte result = readPage(pid, 0);
            restored(k.pages[pid]);
            return result;
        } catch (IllegalStateException | IllegalArgumentException invalid) {
            failed(k.pages[pid], invalid);
            return VAL_UNKNOWN;
        }
    }

    private BitSet computeAllowedMask(java.util.function.IntPredicate islandAllowed) {
        var mask = new BitSet();
        for (int part = connectedIslands.nextSetBit(0); part >= 0;
                part = connectedIslands.nextSetBit(part + 1))
            if (islandAllowed.test(part)) mask.set(part);
        return mask;
    }

    /**
     * Incrementally samples {@link RelayPlan#indications()} for owners connected to islands
     * permitted by {@code visible}. Disconnected owners report {@link Value#UNKNOWN} /
     * {@code online = false} and never fabricate open signal aspects from lamp commands.
     */
    StationTelemetry.StationTelemetrySnapshot sampleTelemetry(
            java.util.function.IntPredicate visible) {
        Objects.requireNonNull(visible, "visible");
        syncOwnerIslands();
        if (fullEval) syncMapsToArrays();
        var allowedMask = computeAllowedMask(visible);
        boolean maskChanged = !hasTelemetryMask || !allowedMask.equals(lastTelemetryMask);
        if (!maskChanged && !indicationDirty && cachedTelemetry != null) {
            return cachedTelemetry;
        }
        if (maskChanged) {
            lastTelemetryMask.clear();
            lastTelemetryMask.or(allowedMask);
            hasTelemetryMask = true;
            if (k.indTotalCount > 0) dirtyIndications.set(0, k.indTotalCount);
        }
        java.util.function.IntPredicate islandAllowed = allowedMask::get;
        var ind = plan.indications;
        int[] frameIsl = {Integer.MIN_VALUE};
        int baseSec = k.indSigCount;
        int basePt = baseSec + k.indSecCount;
        int baseBlk = basePt + k.indPtCount;
        int baseZone = baseBlk + k.indBlkCount;
        boolean faulted = !fault.isEmpty();

        for (int i = 0; i < k.indSigCount; i++) {
            if (!dirtyIndications.get(i) && cachedSigSnaps[i] != null) continue;
            var decl = ind.signals().get(i);
            boolean online =
                    !faulted && allowedIslandForOwner(k.indSigOwnerId[i], islandAllowed) >= 0;
            if (!online) {
                cachedSigSnaps[i] =
                        new StationTelemetry.SignalSnapshot(
                                decl.area(),
                                decl.signalId(),
                                decl.name(),
                                Set.of(),
                                Set.of(),
                                UNKNOWN,
                                UNKNOWN,
                                false);
            } else {
                byte validB = sampleIndPage(k.indSigValidPage[i], islandAllowed, frameIsl);
                byte openB = sampleIndPage(k.indSigOpenPage[i], islandAllowed, frameIsl);
                var litLamps = new TreeSet<String>();
                var aspects = new TreeSet<String>();
                var keys = k.indSigLampKeys[i];
                var pgs = k.indSigLampPages[i];
                for (int j = 0; j < keys.length; j++) {
                    byte v = sampleIndPage(pgs[j], islandAllowed, frameIsl);
                    if (v != VAL_ON) continue;
                    String key = keys[j];
                    if (key.startsWith("显示 ")) aspects.add(StationTelemetry.aspectCode(key));
                    else if (!"关闭".equals(key)) litLamps.add(key);
                }
                if (validB != VAL_ON) {
                    litLamps.clear();
                    aspects.clear();
                }
                cachedSigSnaps[i] =
                        new StationTelemetry.SignalSnapshot(
                                decl.area(),
                                decl.signalId(),
                                decl.name(),
                                litLamps,
                                aspects,
                                toValue(validB),
                                validB == VAL_ON ? toValue(openB) : UNKNOWN,
                                true);
            }
        }

        for (int i = 0; i < k.indSecCount; i++) {
            if (!dirtyIndications.get(baseSec + i) && cachedSecSnaps[i] != null) continue;
            var decl = ind.sections().get(i);
            byte occ = sampleIndPage(k.indSecOccupiedPage[i], islandAllowed, frameIsl);
            byte valid = sampleIndPage(k.indSecValidPage[i], islandAllowed, frameIsl);
            byte sj = sampleIndPage(k.indSecLockedPage[i], islandAllowed, frameIsl);
            var unlocking = toValue(sampleIndPage(k.indSecUnlockingPage[i], islandAllowed, frameIsl));
            var locked = toValue(sj).inverse();
            // Standard Q combinations (including saved plans) supply QJJ on this pin.
            // QJJ is held during a proved route. It drops before SJ releases the section.
            if (decl.unlockingPage() != null && "@QJJ".equals(decl.unlockingPage().member()))
                unlocking = locked == ON ? unlocking.inverse() : locked;
            boolean online =
                    !faulted
                            && (k.indSecOccupiedPage[i] < 0
                                    || allowedIslandForOwner(
                                                    k.pageOwner[k.indSecOccupiedPage[i]],
                                                    islandAllowed)
                                            >= 0);
            cachedSecSnaps[i] =
                    new StationTelemetry.SectionSnapshot(
                            decl.area(),
                            decl.sectionId(),
                            decl.name(),
                            toValue(occ),
                            toValue(valid),
                            locked,
                            unlocking,
                            online);
        }

        for (int i = 0; i < k.indPtCount; i++) {
            if (!dirtyIndications.get(basePt + i) && cachedPtSnaps[i] != null) continue;
            var decl = ind.points().get(i);
            boolean online =
                    !faulted && allowedIslandForOwner(k.indPtOwnerId[i], islandAllowed) >= 0;
            byte normal = sampleIndPage(k.indPtNormalPage[i], islandAllowed, frameIsl);
            byte reverse = sampleIndPage(k.indPtReversePage[i], islandAllowed, frameIsl);
            byte valid = sampleIndPage(k.indPtValidPage[i], islandAllowed, frameIsl);
            byte singleLock = sampleIndPage(k.indPtSingleLockedPage[i], islandAllowed, frameIsl);
            byte sj = sampleIndPage(k.indPtSectionLockedPage[i], islandAllowed, frameIsl);
            byte secLock = sj == VAL_ON ? VAL_OFF : sj == VAL_OFF ? VAL_ON : VAL_UNKNOWN;
            StationTelemetry.PointPosition pos = StationTelemetry.PointPosition.UNKNOWN;
            if (online && valid == VAL_ON) {
                if (normal == VAL_ON && reverse == VAL_OFF)
                    pos = StationTelemetry.PointPosition.NORMAL;
                else if (reverse == VAL_ON && normal == VAL_OFF)
                    pos = StationTelemetry.PointPosition.REVERSE;
                else if (normal == VAL_OFF && reverse == VAL_OFF)
                    pos = StationTelemetry.PointPosition.LOST;
            }
            cachedPtSnaps[i] =
                    new StationTelemetry.PointSnapshot(
                            decl.area(),
                            decl.forkId(),
                            decl.name(),
                            decl.groupForks(),
                            pos,
                            toValue(valid),
                            toValue(singleLock),
                            toValue(secLock),
                            online,
                            plan.sites.containsKey(decl.forkId()) && plan.sites.get(decl.forkId()).inverted());
        }

        for (int i = 0; i < k.indBlkCount; i++) {
            if (!dirtyIndications.get(baseBlk + i) && cachedBlkSnaps[i] != null) continue;
            var decl = ind.blocks().get(i);
            var lampsMap = new LinkedHashMap<String, Value>();
            boolean anyOnline = false;
            var keys = k.indBlkLampKeys[i];
            var pgs = k.indBlkLampPages[i];
            for (int j = 0; j < keys.length; j++) {
                int isl = allowedIslandForOwner(k.pageOwner[pgs[j]], islandAllowed);
                if (isl >= 0) anyOnline = true;
                lampsMap.put(keys[j], toValue(sampleIndPage(pgs[j], islandAllowed, frameIsl)));
            }
            byte bell = sampleIndPage(k.indBlkBellPage[i], islandAllowed, frameIsl);
            byte ah = sampleIndPage(k.indBlkAxleHealthyPage[i], islandAllowed, frameIsl);
            byte ac = sampleIndPage(k.indBlkAxleClearPage[i], islandAllowed, frameIsl);
            byte ao = sampleIndPage(k.indBlkAxleOccupiedPage[i], islandAllowed, frameIsl);
            if (!anyOnline
                    && k.indBlkAxleHealthyPage[i] >= 0
                    && allowedIslandForOwner(k.pageOwner[k.indBlkAxleHealthyPage[i]], islandAllowed)
                            >= 0) anyOnline = true;
            cachedBlkSnaps[i] =
                    new StationTelemetry.BlockSnapshot(
                            decl.area(),
                            decl.gateId(),
                            decl.name(),
                            lampsMap,
                            toValue(bell),
                            toValue(ah),
                            toValue(ac),
                            toValue(ao),
                            !faulted && anyOnline);
        }

        for (int i = 0; i < k.indZoneCount; i++) {
            if (!dirtyIndications.get(baseZone + i) && cachedZoneSnaps[i] != null) continue;
            var decl = ind.zones().get(i);
            byte yz = sampleIndPage(k.indZoneYzsjPage[i], islandAllowed, frameIsl);
            byte al = sampleIndPage(k.indZoneAlarmPage[i], islandAllowed, frameIsl);
            byte t3m = sampleIndPage(k.indZoneTimer3mPage[i], islandAllowed, frameIsl);
            byte t30 = sampleIndPage(k.indZoneTimer30sPage[i], islandAllowed, frameIsl);
            boolean online =
                    !faulted
                            && ((k.indZoneYzsjPage[i] >= 0
                                            && allowedIslandForOwner(
                                                            k.pageOwner[k.indZoneYzsjPage[i]],
                                                            islandAllowed)
                                                    >= 0)
                                    || (k.indZoneAlarmPage[i] >= 0
                                            && allowedIslandForOwner(
                                                            k.pageOwner[k.indZoneAlarmPage[i]],
                                                            islandAllowed)
                                                    >= 0)
                                    || (k.indZoneTimer3mPage[i] >= 0
                                            && allowedIslandForOwner(
                                                            k.pageOwner[k.indZoneTimer3mPage[i]],
                                                            islandAllowed)
                                                    >= 0)
                                    || (k.indZoneTimer30sPage[i] >= 0
                                            && allowedIslandForOwner(
                                                            k.pageOwner[k.indZoneTimer30sPage[i]],
                                                            islandAllowed)
                                                    >= 0));
            cachedZoneSnaps[i] =
                    new StationTelemetry.ZoneSnapshot(
                            decl.area(),
                            decl.forkIds(), decl.zoneId(),
                            decl.name(),
                            toValue(yz),
                            toValue(al),
                            toValue(t3m),
                            toValue(t30),
                            online);
        }

        dirtyIndications.clear();
        indicationDirty = false;
        var disconnected = new TreeSet<String>();
        for (var s : cachedSigSnaps) if (!s.online()) disconnected.add(s.area());
        for (var s : cachedSecSnaps) if (!s.online()) disconnected.add(s.area());
        for (var p : cachedPtSnaps) if (!p.online()) disconnected.add(p.area());
        for (var b : cachedBlkSnaps) if (!b.online()) disconnected.add(b.area());
        for (var z : cachedZoneSnaps) if (!z.online()) disconnected.add(z.area());
        boolean allOnline = !faulted && disconnected.isEmpty();
        cachedTelemetry =
                new StationTelemetry.StationTelemetrySnapshot(
                        Arrays.asList(cachedSigSnaps),
                        Arrays.asList(cachedSecSnaps),
                        Arrays.asList(cachedPtSnaps),
                        Arrays.asList(cachedBlkSnaps),
                        Arrays.asList(cachedZoneSnaps),
                        allOnline,
                        disconnected);
        return cachedTelemetry;
    }
}
