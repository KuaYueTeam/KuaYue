package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;
import static cn.kycraft.kuayue.interlocking.design.RelayPlan.*;

import java.util.*;

/**
 * Dense integer-indexed runtime representation compiled once from an immutable {@link RelayPlan}.
 * Never serialized; rebuilt cheaply when a {@link RelayPlan} is constructed or decoded.
 */
final class RelayKernel {
    static final byte VAL_UNSET = 0;
    static final byte VAL_UNKNOWN = 1;
    static final byte VAL_OFF = 2;
    static final byte VAL_ON = 3;

    static final int KIND_INPUT = 0;
    static final int KIND_STATE_COIL = 1;
    static final int KIND_COMB_COIL = 2;
    static final int KIND_LOGIC = 3;
    static final int KIND_TAP = 4;
    static final int KIND_OBSERVED = 5;

    static final byte OP_READ = 0;
    static final byte OP_TRUE = 1;
    static final byte OP_FALSE = 2;
    static final byte OP_NOT = 3;
    static final byte OP_AND = 4;
    static final byte OP_OR = 5;
    static final byte OP_XOR = 6;

    static final Value[] VALUES = {null, Value.UNKNOWN, Value.OFF, Value.ON};

    static byte fromValue(Value v) {
        if (v == null) return VAL_UNKNOWN;
        return switch (v) {
            case UNKNOWN -> VAL_UNKNOWN;
            case OFF -> VAL_OFF;
            case ON -> VAL_ON;
        };
    }

    static Value toValue(byte b) {
        return b == VAL_UNSET ? Value.UNKNOWN : VALUES[b];
    }

    static byte invert(byte b) {
        return b <= VAL_UNKNOWN ? b : (byte) (5 - b);
    }

    // Owners
    final int ownerCount;
    final Map<String, Integer> ownerIds;
    final String[] owners;
    final int[] ownerRack;
    final boolean[] ownerStructural; // in rackOf || terminals || panelElements

    // Pages
    final int pageCount;
    final Map<Page, Integer> pageIds;
    final Page[] pages;
    final int[] pageOwner;
    final int[] pageKind;
    final int[] pageObservedOf;
    final int[] pageCoilIdx;
    final int[] pageExprRoot;
    final boolean[] pageDefaultOnIfUnknown;
    final byte[] pageExtInitial; // 0 = requireLinked/none, VAL_OFF, VAL_ON
    final int[] pageSocketStart;
    final int[] pageSocketLen;
    final int[] pageTapId;
    final int[] socketIdxFlat;

    // Reverse map: basePageId -> observedPageIds (for "按下已知" etc.)
    final int[] observedByBaseHead;
    final int[] observedByBaseList;

    // Flat expression pool
    final byte[] exprOp;
    final int[] exprRef;
    final int[] exprGroup;
    final int[] exprChildStart;
    final int[] exprChildLen;
    final int[] exprChildren;

    // Sources & CSR network
    final int sourceCount;
    final int[] sourceOwner;
    final int[] sourceExprRoot;

    final int tapCount;
    final int[] tapPage;
    final int[] tapOwner;
    final int[] tapComp;
    final int compCount;
    final int[] edgeHead;
    final int[] edgeTo;
    final int[] edgeControl; // sourceId or -1
    final boolean[] edgeInverted;
    final int[] feedHead;
    final int[] feedSource;

    // Coils (in exact plan.sockets iteration order)
    final int coilCount;
    final int[] coilPage;
    final int[] coilOwner;
    final String[] coilPageIdStr;
    final boolean[] coilIsState;
    final byte[] coilInitial;
    final int[] coilSetExpr;
    final int[] coilResetExpr;
    final int[] coilSetDelay;
    final int[] coilResetDelay;
    final RelayKind[] coilRelayKind;
    final Conflict[] coilConflict;
    final int[] coilSocketStart;
    final int[] coilSocketLen;

    // Outputs
    final int outputCount;
    final Winding[] outputWinding;
    final String[] outputOwner;
    final int[] outputOwnerId;
    final boolean[] outputIsCode;
    final boolean[] outputIsLamp;
    final boolean[] outputIsPoints;
    final int[] outputRowStart;
    final int[] outputRowLen;
    final int[] outputRowExpr;
    final boolean[] outputRowWired;
    final String[][] outputRecipients;
    final int[][] outputRecipientIds;

    // Departures
    final int departureCount;
    final String[] departureOwner;
    final int[] departureOwnerId;
    final DepartureDisplay[] departureDisplay;
    final int[][] departureExitPages; // index-aligned with display.exits().keySet()
    final Map<String, Integer>[] departureExitLookup;

    // Panel elements
    final int panelCount;
    final String[] panelOwner;
    final int[] panelOwnerId;
    final int[] panelBellPage;
    final int[] panelRedPage;
    final int[] panelWhitePage;
    final int[] panelLitPage;
    final int[] panelFlashPage;
    final boolean[] panelHasRed;

    // External writes (aligned with plan.externalWrites)
    final int[] extWriteExpr;
    final int[] extWriteSourceOwnerId;
    final int[] extWriteFirstRefOwnerId; // -1 if none
    final boolean[] extWriteFirstRefStructural;
    final Map<ExternalWrite, Integer> extWriteIds;

    // Standard indications (dense page IDs aligned with plan.indications)
    final int indSigCount, indSecCount, indPtCount, indBlkCount, indZoneCount, indTotalCount;
    final int[] indSigOwnerId;
    final String[][] indSigLampKeys;
    final int[][] indSigLampPages;
    final int[] indSigValidPage;
    final int[] indSigOpenPage;
    final int[] indSecOccupiedPage;
    final int[] indSecValidPage;
    final int[] indSecLockedPage;
    final int[] indSecUnlockingPage;
    final int[] indPtOwnerId;
    final int[] indPtNormalPage;
    final int[] indPtReversePage;
    final int[] indPtValidPage;
    final int[] indPtSingleLockedPage;
    final int[] indPtSectionLockedPage;
    final int[] indBlkOwnerId;
    final String[][] indBlkLampKeys;
    final int[][] indBlkLampPages;
    final int[] indBlkBellPage;
    final int[] indBlkAxleHealthyPage;
    final int[] indBlkAxleClearPage;
    final int[] indBlkAxleOccupiedPage;
    final int[] indZoneYzsjPage;
    final int[] indZoneAlarmPage;
    final int[] indZoneTimer3mPage;
    final int[] indZoneTimer30sPage;

    // Direct reverse dependency graph over nodes:
    //   [0 .. pageCount-1]                             = pages
    //   [pageCount .. pageCount+sourceCount-1]         = sources
    //   [pageCount+sourceCount .. revNodeCount-1]      = static network components
    final int revNodeCount;
    final int[] revNodeHead;
    final int[] revNodeTo;
    final int[] revCoilHead;
    final int[] revCoilTo;
    final int[] revOutputHead;
    final int[] revOutputTo;
    final int[] revDepartureHead;
    final int[] revDepartureTo;
    final int[] revPanelHead;
    final int[] revPanelTo;
    final int[] revIndicationHead;
    final int[] revIndicationTo;

    private static final class IntBuf {
        int[] data;
        int size;

        IntBuf(int cap) {
            data = new int[Math.max(4, cap)];
        }

        void add(int v) {
            if (size == data.length) data = Arrays.copyOf(data, data.length << 1);
            data[size++] = v;
        }

        int[] toArray() {
            return Arrays.copyOf(data, size);
        }
    }

    private static final class ByteBuf {
        byte[] data;
        int size;

        ByteBuf(int cap) {
            data = new byte[Math.max(4, cap)];
        }

        void add(byte v) {
            if (size == data.length) data = Arrays.copyOf(data, data.length << 1);
            data[size++] = v;
        }

        byte[] toArray() {
            return Arrays.copyOf(data, size);
        }
    }

    private static final class BoolBuf {
        boolean[] data;
        int size;

        BoolBuf(int cap) {
            data = new boolean[Math.max(4, cap)];
        }

        void add(boolean v) {
            if (size == data.length) data = Arrays.copyOf(data, data.length << 1);
            data[size++] = v;
        }

        boolean[] toArray() {
            return Arrays.copyOf(data, size);
        }
    }

    private static final class AdjBuilder {
        final List<IntBuf> lists;

        AdjBuilder(int n) {
            lists = new ArrayList<>(n);
            for (int i = 0; i < n; i++) lists.add(null);
        }

        void add(int from, int to) {
            if (from < 0 || from >= lists.size()) return;
            var b = lists.get(from);
            if (b == null) {
                b = new IntBuf(4);
                lists.set(from, b);
            }
            for (int i = 0; i < b.size; i++) if (b.data[i] == to) return;
            b.add(to);
        }

        int[][] freeze() {
            int n = lists.size();
            var head = new int[n + 1];
            int total = 0;
            for (int i = 0; i < n; i++) {
                head[i] = total;
                var b = lists.get(i);
                if (b != null) total += b.size;
            }
            head[n] = total;
            var flat = new int[total];
            int pos = 0;
            for (int i = 0; i < n; i++) {
                var b = lists.get(i);
                if (b != null) {
                    System.arraycopy(b.data, 0, flat, pos, b.size);
                    pos += b.size;
                }
            }
            return new int[][] {head, flat};
        }
    }

    private static int findRoot(int[] parent, int x) {
        int r = x;
        while (parent[r] != r) r = parent[r];
        while (parent[x] != r) {
            int next = parent[x];
            parent[x] = r;
            x = next;
        }
        return r;
    }

    private static void union(int[] parent, int a, int b) {
        int ra = findRoot(parent, a);
        int rb = findRoot(parent, b);
        if (ra != rb) parent[rb] = ra;
    }

    private static int internOwner(
            String owner, Map<String, Integer> map, List<String> list) {
        Integer id = map.get(owner);
        if (id != null) return id;
        int next = list.size();
        map.put(owner, next);
        list.add(owner);
        return next;
    }

    private static int internPage(
            Page page,
            Map<Page, Integer> pageMap,
            List<Page> pageList,
            Map<String, Integer> ownerMap,
            List<String> ownerList) {
        Integer id = pageMap.get(page);
        if (id != null) return id;
        internOwner(page.owner(), ownerMap, ownerList);
        int next = pageList.size();
        pageMap.put(page, next);
        pageList.add(page);
        return next;
    }

    private static final class ExprCompiler {
        final Map<Page, Integer> pageMap;
        final List<Page> pageList;
        final Map<String, Integer> ownerMap;
        final List<String> ownerList;
        final ByteBuf ops = new ByteBuf(1024);
        final IntBuf refs = new IntBuf(1024);
        final IntBuf groups = new IntBuf(1024);
        final IntBuf childStarts = new IntBuf(1024);
        final IntBuf childLens = new IntBuf(1024);
        final IntBuf children = new IntBuf(2048);

        ExprCompiler(
                Map<Page, Integer> pageMap,
                List<Page> pageList,
                Map<String, Integer> ownerMap,
                List<String> ownerList) {
            this.pageMap = pageMap;
            this.pageList = pageList;
            this.ownerMap = ownerMap;
            this.ownerList = ownerList;
        }

        int compile(Expr e) {
            var parts = e.parts();
            int n = parts.size();
            int[] childIds = n == 0 ? null : new int[n];
            for (int i = 0; i < n; i++) childIds[i] = compile(parts.get(i));
            int id = ops.size;
            byte op =
                    switch (e.op()) {
                        case READ -> OP_READ;
                        case TRUE -> OP_TRUE;
                        case FALSE -> OP_FALSE;
                        case NOT -> OP_NOT;
                        case AND -> OP_AND;
                        case OR -> OP_OR;
                        case XOR -> OP_XOR;
                        default -> OP_READ;
                    };
            ops.add(op);
            refs.add(
                    op == OP_READ && e.ref() != null
                            ? internPage(e.ref(), pageMap, pageList, ownerMap, ownerList)
                            : -1);
            groups.add(e.group());
            int start = children.size;
            childStarts.add(start);
            childLens.add(n);
            for (int i = 0; i < n; i++) children.add(childIds[i]);
            return id;
        }

        void collectReads(int nodeId, IntBuf out) {
            byte op = ops.data[nodeId];
            if (op == OP_READ) {
                int r = refs.data[nodeId];
                if (r >= 0) out.add(r);
                return;
            }
            int s = childStarts.data[nodeId];
            int len = childLens.data[nodeId];
            for (int i = 0; i < len; i++) collectReads(children.data[s + i], out);
        }
    }

    @SuppressWarnings("unchecked")
    RelayKernel(RelayPlan plan) {
        var ownerMap = new HashMap<String, Integer>();
        var ownerList = new ArrayList<String>();
        var pageMap = new HashMap<Page, Integer>();
        var pageList = new ArrayList<Page>();

        // 1. Register owners from structural maps
        for (var o : plan.rackOf.keySet()) internOwner(o, ownerMap, ownerList);
        for (var o : plan.terminals) internOwner(o, ownerMap, ownerList);
        for (var o : plan.panelElements.keySet()) internOwner(o, ownerMap, ownerList);
        for (var o : plan.sites.keySet()) internOwner(o, ownerMap, ownerList);
        for (var o : plan.departures.keySet()) internOwner(o, ownerMap, ownerList);
        for (var list : plan.recipients.values())
            for (var o : list) internOwner(o, ownerMap, ownerList);

        // 2. Register known pages
        for (var p : plan.sockets.keySet()) internPage(p, pageMap, pageList, ownerMap, ownerList);
        for (var p : plan.coils.keySet()) internPage(p, pageMap, pageList, ownerMap, ownerList);
        for (var p : plan.logic.keySet()) internPage(p, pageMap, pageList, ownerMap, ownerList);
        for (var p : plan.externalReads.keySet())
            internPage(p, pageMap, pageList, ownerMap, ownerList);

        // Network topology taps & sources
        var topo = plan.network.topology();
        var tapPageList = new IntBuf(topo.edges().size());
        var sourceMap = new HashMap<CircuitNetwork.Source, Integer>();
        var sourceList = new ArrayList<CircuitNetwork.Source>();
        for (var p : topo.edges().keySet()) {
            int pid = internPage(p, pageMap, pageList, ownerMap, ownerList);
            tapPageList.add(pid);
        }
        for (var s : plan.supply.keySet()) {
            internOwner(s.owner(), ownerMap, ownerList);
            sourceMap.put(s, sourceList.size());
            sourceList.add(s);
        }
        for (var paths : topo.edges().values())
            for (var path : paths)
                if (path.control() != null && !sourceMap.containsKey(path.control())) {
                    internOwner(path.control().owner(), ownerMap, ownerList);
                    sourceMap.put(path.control(), sourceList.size());
                    sourceList.add(path.control());
                }
        for (var srcs : topo.feeds().values())
            for (var s : srcs)
                if (!sourceMap.containsKey(s)) {
                    internOwner(s.owner(), ownerMap, ownerList);
                    sourceMap.put(s, sourceList.size());
                    sourceList.add(s);
                }

        // 3. Compile expressions (this may intern additional input/observed pages)
        var ec = new ExprCompiler(pageMap, pageList, ownerMap, ownerList);

        // Coils
        coilCount = plan.sockets.size();
        var coilPageTmp = new int[coilCount];
        var coilOwnerTmp = new int[coilCount];
        coilPageIdStr = new String[coilCount];
        coilIsState = new boolean[coilCount];
        coilInitial = new byte[coilCount];
        coilSetExpr = new int[coilCount];
        coilResetExpr = new int[coilCount];
        coilSetDelay = new int[coilCount];
        coilResetDelay = new int[coilCount];
        coilRelayKind = new RelayKind[coilCount];
        coilConflict = new Conflict[coilCount];
        coilSocketStart = new int[coilCount];
        coilSocketLen = new int[coilCount];
        Arrays.fill(coilSetExpr, -1);
        Arrays.fill(coilResetExpr, -1);

        var socketsFlatBuf = new IntBuf(plan.list.size());
        var coilSocketMap = new HashMap<Integer, Integer>();
        int ci = 0;
        for (var entry : plan.sockets.entrySet()) {
            var k = entry.getKey();
            var list = entry.getValue();
            int pid = internPage(k, pageMap, pageList, ownerMap, ownerList);
            coilPageTmp[ci] = pid;
            coilOwnerTmp[ci] = ownerMap.get(k.owner());
            coilPageIdStr[ci] = k.id();
            coilSocketMap.put(pid, ci);
            coilSocketStart[ci] = socketsFlatBuf.size;
            coilSocketLen[ci] = list.size();
            for (var s : list) socketsFlatBuf.add(s.index());
            var w = plan.coils.get(k);
            var n = w.out();
            boolean isState = n.op() == Op.STATE;
            coilIsState[ci] = isState;
            coilInitial[ci] = n.initial() ? VAL_ON : VAL_OFF;
            coilSetDelay[ci] = n.setDelayTicks();
            coilResetDelay[ci] = n.resetDelayTicks();
            coilRelayKind[ci] = n.relayKind(k);
            coilConflict[ci] = n.conflict();
            if (isState) {
                coilSetExpr[ci] = ec.compile(w.rows().get(0));
                coilResetExpr[ci] = ec.compile(w.rows().get(1));
            } else {
                coilSetExpr[ci] = ec.compile(w.rows().getFirst());
            }
            ci++;
        }
        coilPage = coilPageTmp;
        coilOwner = coilOwnerTmp;
        socketIdxFlat = socketsFlatBuf.toArray();

        // Logic expressions
        var logicExprByPage = new HashMap<Integer, Integer>(plan.logic.size() * 2);
        for (var entry : plan.logic.entrySet()) {
            int pid = internPage(entry.getKey(), pageMap, pageList, ownerMap, ownerList);
            logicExprByPage.put(pid, ec.compile(entry.getValue()));
        }

        // Supply expressions
        sourceCount = sourceList.size();
        var sourceOwnerTmp = new int[sourceCount];
        sourceExprRoot = new int[sourceCount];
        Arrays.fill(sourceExprRoot, -1);
        for (int i = 0; i < sourceCount; i++) {
            var s = sourceList.get(i);
            sourceOwnerTmp[i] = ownerMap.get(s.owner());
            var expr = plan.supply.get(s);
            if (expr != null) sourceExprRoot[i] = ec.compile(expr);
        }

        // Outputs
        outputCount = plan.outputs.size();
        outputWinding = new Winding[outputCount];
        outputOwner = new String[outputCount];
        outputOwnerId = new int[outputCount];
        outputIsCode = new boolean[outputCount];
        outputIsLamp = new boolean[outputCount];
        outputIsPoints = new boolean[outputCount];
        outputRowStart = new int[outputCount];
        outputRowLen = new int[outputCount];
        outputRecipients = new String[outputCount][];
        var outRowExprBuf = new IntBuf(outputCount * 4);
        var outRowWiredBuf = new BoolBuf(outputCount * 4);
        int oi = 0;
        for (var w : plan.outputs.values()) {
            outputWinding[oi] = w;
            String owner = w.page().owner();
            outputOwner[oi] = owner;
            outputOwnerId[oi] = internOwner(owner, ownerMap, ownerList);
            var op = w.out().op();
            outputIsCode[oi] = op == Op.CODE;
            outputIsLamp[oi] = op == Op.LAMP;
            outputIsPoints[oi] = op == Op.POINTS;
            outputRowStart[oi] = outRowExprBuf.size;
            var rows = w.rows();
            outputRowLen[oi] = rows.size();
            for (var r : rows) {
                outRowExprBuf.add(ec.compile(r));
                outRowWiredBuf.add(r.op() != Op.FALSE);
            }
            if (op == Op.CODE) {
                var recs = plan.recipients.getOrDefault(owner, List.of());
                var arr = recs.toArray(String[]::new);
                outputRecipients[oi] = arr;
                for (var r : arr) internOwner(r, ownerMap, ownerList);
            } else {
                outputRecipients[oi] = new String[0];
            }
            oi++;
        }
        outputRowExpr = outRowExprBuf.toArray();
        outputRowWired = outRowWiredBuf.toArray();
        outputRecipientIds = new int[outputCount][];
        for (int i = 0; i < outputCount; i++) {
            var recs = outputRecipients[i];
            var ids = new int[recs.length];
            for (int j = 0; j < recs.length; j++) ids[j] = ownerMap.get(recs[j]);
            outputRecipientIds[i] = ids;
        }

        // Departures
        departureCount = plan.departures.size();
        departureOwner = new String[departureCount];
        departureOwnerId = new int[departureCount];
        departureDisplay = new DepartureDisplay[departureCount];
        departureExitPages = new int[departureCount][];
        departureExitLookup = new Map[departureCount];
        int di = 0;
        for (var entry : plan.departures.entrySet()) {
            String owner = entry.getKey();
            var disp = entry.getValue();
            departureOwner[di] = owner;
            departureOwnerId[di] = internOwner(owner, ownerMap, ownerList);
            departureDisplay[di] = disp;
            var exits = disp.exits().keySet();
            var arr = new int[exits.size()];
            var lookup = new HashMap<String, Integer>(exits.size() * 2 + 1);
            int ei = 0;
            for (var ep : exits) {
                int pid = internPage(new Page(owner, ep.member()), pageMap, pageList, ownerMap, ownerList);
                arr[ei++] = pid;
                lookup.put(ep.member(), pid);
            }
            departureExitPages[di] = arr;
            departureExitLookup[di] = lookup;
            di++;
        }

        // Panel elements
        panelCount = plan.panelElements.size();
        panelOwner = new String[panelCount];
        panelOwnerId = new int[panelCount];
        panelBellPage = new int[panelCount];
        panelRedPage = new int[panelCount];
        panelWhitePage = new int[panelCount];
        panelLitPage = new int[panelCount];
        panelFlashPage = new int[panelCount];
        panelHasRed = new boolean[panelCount];
        int pi = 0;
        for (String owner : plan.panelElements.keySet()) {
            panelOwner[pi] = owner;
            panelOwnerId[pi] = internOwner(owner, ownerMap, ownerList);
            panelBellPage[pi] =
                    internPage(new Page(owner, RailwayPorts.BELL), pageMap, pageList, ownerMap, ownerList);
            var redPage = new Page(owner, RailwayPorts.RED_BAND);
            panelRedPage[pi] = internPage(redPage, pageMap, pageList, ownerMap, ownerList);
            panelHasRed[pi] = plan.logic.containsKey(redPage) || plan.coils.containsKey(redPage);
            panelWhitePage[pi] =
                    internPage(
                            new Page(owner, RailwayPorts.WHITE_BAND), pageMap, pageList, ownerMap, ownerList);
            panelLitPage[pi] =
                    internPage(
                            new Page(owner, RailwayPorts.LIT_LAMP), pageMap, pageList, ownerMap, ownerList);
            panelFlashPage[pi] =
                    internPage(
                            new Page(owner, RailwayPorts.FLASH_LAMP), pageMap, pageList, ownerMap, ownerList);
            pi++;
        }

        // External writes
        extWriteExpr = new int[plan.externalWrites.size()];
        extWriteSourceOwnerId = new int[plan.externalWrites.size()];
        extWriteFirstRefOwnerId = new int[plan.externalWrites.size()];
        extWriteFirstRefStructural = new boolean[plan.externalWrites.size()];
        extWriteIds = new IdentityHashMap<>(plan.externalWrites.size() * 2 + 1);
        for (int i = 0; i < plan.externalWrites.size(); i++) {
            var w = plan.externalWrites.get(i);
            extWriteIds.put(w, i);
            extWriteSourceOwnerId[i] = internOwner(w.sourceOwner(), ownerMap, ownerList);
            extWriteExpr[i] = ec.compile(w.expr());
            String refOwner = firstRefOwner(w.expr());
            if (refOwner != null) {
                extWriteFirstRefOwnerId[i] = internOwner(refOwner, ownerMap, ownerList);
                extWriteFirstRefStructural[i] =
                        plan.rackOf.containsKey(refOwner)
                                || plan.terminals.contains(refOwner)
                                || plan.panelElements.containsKey(refOwner);
            } else {
                extWriteFirstRefOwnerId[i] = -1;
            }
        }

        // Standard indications
        var ind = plan.indications;
        indSigCount = ind.signals().size();
        indSecCount = ind.sections().size();
        indPtCount = ind.points().size();
        indBlkCount = ind.blocks().size();
        indZoneCount = ind.zones().size();
        indTotalCount = indSigCount + indSecCount + indPtCount + indBlkCount + indZoneCount;

        indSigOwnerId = new int[indSigCount];
        indSigLampKeys = new String[indSigCount][];
        indSigLampPages = new int[indSigCount][];
        indSigValidPage = new int[indSigCount];
        indSigOpenPage = new int[indSigCount];
        for (int i = 0; i < indSigCount; i++) {
            var s = ind.signals().get(i);
            indSigOwnerId[i] = internOwner(s.signalId(), ownerMap, ownerList);
            var keys = new String[s.lampFeedbackPages().size()];
            var pgs = new int[s.lampFeedbackPages().size()];
            int j = 0;
            for (var e : s.lampFeedbackPages().entrySet()) {
                keys[j] = e.getKey();
                pgs[j] = internPage(e.getValue(), pageMap, pageList, ownerMap, ownerList);
                j++;
            }
            indSigLampKeys[i] = keys;
            indSigLampPages[i] = pgs;
            indSigValidPage[i] =
                    s.validPage() == null
                            ? -1
                            : internPage(s.validPage(), pageMap, pageList, ownerMap, ownerList);
            indSigOpenPage[i] =
                    s.openPage() == null
                            ? -1
                            : internPage(s.openPage(), pageMap, pageList, ownerMap, ownerList);
        }

        indSecOccupiedPage = new int[indSecCount];
        indSecValidPage = new int[indSecCount];
        indSecLockedPage = new int[indSecCount];
        indSecUnlockingPage = new int[indSecCount];
        for (int i = 0; i < indSecCount; i++) {
            var s = ind.sections().get(i);
            indSecOccupiedPage[i] =
                    s.occupiedPage() == null
                            ? -1
                            : internPage(s.occupiedPage(), pageMap, pageList, ownerMap, ownerList);
            indSecValidPage[i] =
                    s.validPage() == null
                            ? -1
                            : internPage(s.validPage(), pageMap, pageList, ownerMap, ownerList);
            indSecLockedPage[i] =
                    s.lockedPage() == null
                            ? -1
                            : internPage(s.lockedPage(), pageMap, pageList, ownerMap, ownerList);
            indSecUnlockingPage[i] =
                    s.unlockingPage() == null
                            ? -1
                            : internPage(s.unlockingPage(), pageMap, pageList, ownerMap, ownerList);
        }

        indPtOwnerId = new int[indPtCount];
        indPtNormalPage = new int[indPtCount];
        indPtReversePage = new int[indPtCount];
        indPtValidPage = new int[indPtCount];
        indPtSingleLockedPage = new int[indPtCount];
        indPtSectionLockedPage = new int[indPtCount];
        for (int i = 0; i < indPtCount; i++) {
            var pt = ind.points().get(i);
            indPtOwnerId[i] = internOwner(pt.forkId(), ownerMap, ownerList);
            indPtNormalPage[i] =
                    pt.normalPage() == null
                            ? -1
                            : internPage(pt.normalPage(), pageMap, pageList, ownerMap, ownerList);
            indPtReversePage[i] =
                    pt.reversePage() == null
                            ? -1
                            : internPage(pt.reversePage(), pageMap, pageList, ownerMap, ownerList);
            indPtValidPage[i] =
                    pt.validPage() == null
                            ? -1
                            : internPage(pt.validPage(), pageMap, pageList, ownerMap, ownerList);
            indPtSingleLockedPage[i] =
                    pt.singleLockedPage() == null
                            ? -1
                            : internPage(
                                    pt.singleLockedPage(), pageMap, pageList, ownerMap, ownerList);
            indPtSectionLockedPage[i] =
                    pt.sectionLockedPage() == null
                            ? -1
                            : internPage(
                                    pt.sectionLockedPage(), pageMap, pageList, ownerMap, ownerList);
        }

        indBlkOwnerId = new int[indBlkCount];
        indBlkLampKeys = new String[indBlkCount][];
        indBlkLampPages = new int[indBlkCount][];
        indBlkBellPage = new int[indBlkCount];
        indBlkAxleHealthyPage = new int[indBlkCount];
        indBlkAxleClearPage = new int[indBlkCount];
        indBlkAxleOccupiedPage = new int[indBlkCount];
        for (int i = 0; i < indBlkCount; i++) {
            var b = ind.blocks().get(i);
            indBlkOwnerId[i] = internOwner(b.gateId(), ownerMap, ownerList);
            var keys = new String[b.lampPages().size()];
            var pgs = new int[b.lampPages().size()];
            int j = 0;
            for (var e : b.lampPages().entrySet()) {
                keys[j] = e.getKey();
                pgs[j] = internPage(e.getValue(), pageMap, pageList, ownerMap, ownerList);
                j++;
            }
            indBlkLampKeys[i] = keys;
            indBlkLampPages[i] = pgs;
            indBlkBellPage[i] =
                    b.bellPage() == null
                            ? -1
                            : internPage(b.bellPage(), pageMap, pageList, ownerMap, ownerList);
            indBlkAxleHealthyPage[i] =
                    b.axleHealthyPage() == null
                            ? -1
                            : internPage(
                                    b.axleHealthyPage(), pageMap, pageList, ownerMap, ownerList);
            indBlkAxleClearPage[i] =
                    b.axleClearPage() == null
                            ? -1
                            : internPage(
                                    b.axleClearPage(), pageMap, pageList, ownerMap, ownerList);
            indBlkAxleOccupiedPage[i] =
                    b.axleOccupiedPage() == null
                            ? -1
                            : internPage(
                                    b.axleOccupiedPage(), pageMap, pageList, ownerMap, ownerList);
        }

        indZoneYzsjPage = new int[indZoneCount];
        indZoneAlarmPage = new int[indZoneCount];
        indZoneTimer3mPage = new int[indZoneCount];
        indZoneTimer30sPage = new int[indZoneCount];
        for (int i = 0; i < indZoneCount; i++) {
            var z = ind.zones().get(i);
            indZoneYzsjPage[i] =
                    z.yzsjPage() == null
                            ? -1
                            : internPage(z.yzsjPage(), pageMap, pageList, ownerMap, ownerList);
            indZoneAlarmPage[i] =
                    z.alarmPage() == null
                            ? -1
                            : internPage(z.alarmPage(), pageMap, pageList, ownerMap, ownerList);
            indZoneTimer3mPage[i] =
                    z.timer3mPage() == null
                            ? -1
                            : internPage(z.timer3mPage(), pageMap, pageList, ownerMap, ownerList);
            indZoneTimer30sPage[i] =
                    z.timer30sPage() == null
                            ? -1
                            : internPage(z.timer30sPage(), pageMap, pageList, ownerMap, ownerList);
        }

        // 4. Register underlying pages for any observedPort pages (loop safely as we append)
        for (int i = 0; i < pageList.size(); i++) {
            var p = pageList.get(i);
            String observed = InterlockingProject.observedPort(p.member());
            if (observed != null) {
                internPage(new Page(p.owner(), observed), pageMap, pageList, ownerMap, ownerList);
            }
        }

        // 5. Finalize owner arrays
        ownerCount = ownerList.size();
        owners = ownerList.toArray(String[]::new);
        ownerIds = ownerMap;
        ownerRack = new int[ownerCount];
        Arrays.fill(ownerRack, -1);
        ownerStructural = new boolean[ownerCount];
        for (var e : plan.rackOf.entrySet()) {
            int oid = ownerMap.get(e.getKey());
            ownerRack[oid] = e.getValue();
            ownerStructural[oid] = true;
        }
        for (var t : plan.terminals) ownerStructural[ownerMap.get(t)] = true;
        for (var pe : plan.panelElements.keySet()) ownerStructural[ownerMap.get(pe)] = true;

        sourceOwner = sourceOwnerTmp;

        // 6. Finalize expression arrays
        exprOp = ec.ops.toArray();
        exprRef = ec.refs.toArray();
        exprGroup = ec.groups.toArray();
        exprChildStart = ec.childStarts.toArray();
        exprChildLen = ec.childLens.toArray();
        exprChildren = ec.children.toArray();

        // 7. Finalize page arrays
        pageCount = pageList.size();
        pages = pageList.toArray(Page[]::new);
        pageIds = pageMap;
        pageOwner = new int[pageCount];
        pageKind = new int[pageCount];
        pageObservedOf = new int[pageCount];
        pageCoilIdx = new int[pageCount];
        pageExprRoot = new int[pageCount];
        pageDefaultOnIfUnknown = new boolean[pageCount];
        pageExtInitial = new byte[pageCount];
        pageSocketStart = new int[pageCount];
        pageSocketLen = new int[pageCount];
        pageTapId = new int[pageCount];
        Arrays.fill(pageObservedOf, -1);
        Arrays.fill(pageCoilIdx, -1);
        Arrays.fill(pageExprRoot, -1);
        Arrays.fill(pageTapId, -1);

        // CSR network build
        tapCount = tapPageList.size;
        tapPage = tapPageList.toArray();
        tapOwner = new int[tapCount];
        for (int t = 0; t < tapCount; t++) {
            int pid = tapPage[t];
            pageTapId[pid] = t;
            tapOwner[t] = ownerMap.get(pages[pid].owner());
        }

        edgeHead = new int[tapCount + 1];
        feedHead = new int[tapCount + 1];
        var edgeToBuf = new IntBuf(tapCount * 2);
        var edgeCtrlBuf = new IntBuf(tapCount * 2);
        var edgeInvBuf = new BoolBuf(tapCount * 2);
        var feedSrcBuf = new IntBuf(sourceCount);
        int[] uf = new int[tapCount];
        for (int i = 0; i < tapCount; i++) uf[i] = i;

        for (int t = 0; t < tapCount; t++) {
            Page p = pages[tapPage[t]];
            edgeHead[t] = edgeToBuf.size;
            var paths = topo.edges().get(p);
            if (paths != null) {
                for (var path : paths) {
                    int toPid = pageMap.get(path.to());
                    int toTap = pageTapId[toPid];
                    edgeToBuf.add(toTap);
                    edgeCtrlBuf.add(path.control() == null ? -1 : sourceMap.get(path.control()));
                    edgeInvBuf.add(path.inverted());
                    union(uf, t, toTap);
                }
            }
            feedHead[t] = feedSrcBuf.size;
            var feeds = topo.feeds().get(p);
            if (feeds != null) {
                for (var s : feeds) feedSrcBuf.add(sourceMap.get(s));
            }
        }
        edgeHead[tapCount] = edgeToBuf.size;
        feedHead[tapCount] = feedSrcBuf.size;
        edgeTo = edgeToBuf.toArray();
        edgeControl = edgeCtrlBuf.toArray();
        edgeInverted = edgeInvBuf.toArray();
        feedSource = feedSrcBuf.toArray();

        // Assign compact component IDs
        var rootToComp = new HashMap<Integer, Integer>();
        tapComp = new int[tapCount];
        for (int t = 0; t < tapCount; t++) {
            int r = findRoot(uf, t);
            tapComp[t] = rootToComp.computeIfAbsent(r, k -> rootToComp.size());
        }
        compCount = rootToComp.size();

        // Fill per-page metadata
        var obsBuilder = new AdjBuilder(pageCount);
        for (int pid = 0; pid < pageCount; pid++) {
            var p = pages[pid];
            pageOwner[pid] = ownerMap.get(p.owner());
            Integer cIdx = coilSocketMap.get(pid);
            if (cIdx != null) {
                pageCoilIdx[pid] = cIdx;
                pageSocketStart[pid] = coilSocketStart[cIdx];
                pageSocketLen[pid] = coilSocketLen[cIdx];
                pageKind[pid] = coilIsState[cIdx] ? KIND_STATE_COIL : KIND_COMB_COIL;
                if (!coilIsState[cIdx]) pageExprRoot[pid] = coilSetExpr[cIdx];
            } else if (logicExprByPage.containsKey(pid)) {
                pageKind[pid] = KIND_LOGIC;
                pageExprRoot[pid] = logicExprByPage.get(pid);
                pageDefaultOnIfUnknown[pid] =
                        "@red".equals(p.member()) || "@local".equals(p.member());
            } else if (pageTapId[pid] >= 0 || CircuitBoard.isTap(p.member())) {
                pageKind[pid] = KIND_TAP;
            } else {
                String observed = InterlockingProject.observedPort(p.member());
                if (observed != null) {
                    int basePid = pageMap.get(new Page(p.owner(), observed));
                    pageKind[pid] = KIND_OBSERVED;
                    pageObservedOf[pid] = basePid;
                    obsBuilder.add(basePid, pid);
                } else {
                    pageKind[pid] = KIND_INPUT;
                    var ext = plan.externalReads.get(p);
                    if (ext != null && !ext.requireLinked()) {
                        pageExtInitial[pid] = ext.initial() ? VAL_ON : VAL_OFF;
                    }
                }
            }
        }
        var obsFrozen = obsBuilder.freeze();
        observedByBaseHead = obsFrozen[0];
        observedByBaseList = obsFrozen[1];

        // 8. Build exact direct reverse dependency graph
        int srcBase = pageCount;
        int compBase = pageCount + sourceCount;
        revNodeCount = pageCount + sourceCount + compCount;

        var revNode = new AdjBuilder(revNodeCount);
        var revCoil = new AdjBuilder(revNodeCount);
        var revOutput = new AdjBuilder(revNodeCount);
        var revDeparture = new AdjBuilder(revNodeCount);
        var revPanel = new AdjBuilder(revNodeCount);
        var revInd = new AdjBuilder(revNodeCount);
        var readsBuf = new IntBuf(32);

        // Observed port wrapper edges
        for (int pid = 0; pid < pageCount; pid++) {
            if (pageObservedOf[pid] >= 0) revNode.add(pageObservedOf[pid], pid);
        }

        // Logic page edges
        for (var entry : logicExprByPage.entrySet()) {
            int dst = entry.getKey();
            readsBuf.size = 0;
            ec.collectReads(entry.getValue(), readsBuf);
            for (int i = 0; i < readsBuf.size; i++) revNode.add(readsBuf.data[i], dst);
        }

        // Coil edges
        for (int c = 0; c < coilCount; c++) {
            int cPage = coilPage[c];
            revCoil.add(cPage, c);
            if (coilIsState[c]) {
                readsBuf.size = 0;
                ec.collectReads(coilSetExpr[c], readsBuf);
                ec.collectReads(coilResetExpr[c], readsBuf);
                for (int i = 0; i < readsBuf.size; i++) revCoil.add(readsBuf.data[i], c);
            } else {
                readsBuf.size = 0;
                ec.collectReads(coilSetExpr[c], readsBuf);
                for (int i = 0; i < readsBuf.size; i++) {
                    int r = readsBuf.data[i];
                    revNode.add(r, cPage);
                    revCoil.add(r, c);
                }
            }
        }

        // Supply -> source node, source node -> comp node, comp node -> tap page
        for (int s = 0; s < sourceCount; s++) {
            if (sourceExprRoot[s] >= 0) {
                readsBuf.size = 0;
                ec.collectReads(sourceExprRoot[s], readsBuf);
                for (int i = 0; i < readsBuf.size; i++) revNode.add(readsBuf.data[i], srcBase + s);
            }
        }
        for (int t = 0; t < tapCount; t++) {
            int compNode = compBase + tapComp[t];
            revNode.add(compNode, tapPage[t]);
            for (int fi = feedHead[t]; fi < feedHead[t + 1]; fi++) {
                revNode.add(srcBase + feedSource[fi], compNode);
            }
            for (int ei = edgeHead[t]; ei < edgeHead[t + 1]; ei++) {
                int ctrl = edgeControl[ei];
                if (ctrl >= 0) revNode.add(srcBase + ctrl, compNode);
            }
        }

        // Output consumers
        for (int o = 0; o < outputCount; o++) {
            readsBuf.size = 0;
            for (int r = 0; r < outputRowLen[o]; r++) {
                ec.collectReads(outputRowExpr[outputRowStart[o] + r], readsBuf);
            }
            for (int i = 0; i < readsBuf.size; i++) revOutput.add(readsBuf.data[i], o);
        }

        // Departure consumers
        for (int d = 0; d < departureCount; d++) {
            for (int ep : departureExitPages[d]) revDeparture.add(ep, d);
        }

        // Panel element consumers
        for (int pe = 0; pe < panelCount; pe++) {
            revPanel.add(panelBellPage[pe], pe);
            revPanel.add(panelRedPage[pe], pe);
            revPanel.add(panelWhitePage[pe], pe);
            revPanel.add(panelLitPage[pe], pe);
            revPanel.add(panelFlashPage[pe], pe);
        }

        // Standard indication consumers
        int indIdx = 0;
        for (int i = 0; i < indSigCount; i++, indIdx++) {
            for (int pg : indSigLampPages[i]) revInd.add(pg, indIdx);
            revInd.add(indSigValidPage[i], indIdx);
            revInd.add(indSigOpenPage[i], indIdx);
        }
        for (int i = 0; i < indSecCount; i++, indIdx++) {
            revInd.add(indSecOccupiedPage[i], indIdx);
            revInd.add(indSecValidPage[i], indIdx);
            revInd.add(indSecLockedPage[i], indIdx);
            revInd.add(indSecUnlockingPage[i], indIdx);
        }
        for (int i = 0; i < indPtCount; i++, indIdx++) {
            revInd.add(indPtNormalPage[i], indIdx);
            revInd.add(indPtReversePage[i], indIdx);
            revInd.add(indPtValidPage[i], indIdx);
            revInd.add(indPtSingleLockedPage[i], indIdx);
            revInd.add(indPtSectionLockedPage[i], indIdx);
        }
        for (int i = 0; i < indBlkCount; i++, indIdx++) {
            for (int pg : indBlkLampPages[i]) revInd.add(pg, indIdx);
            revInd.add(indBlkBellPage[i], indIdx);
            revInd.add(indBlkAxleHealthyPage[i], indIdx);
            revInd.add(indBlkAxleClearPage[i], indIdx);
            revInd.add(indBlkAxleOccupiedPage[i], indIdx);
        }
        for (int i = 0; i < indZoneCount; i++, indIdx++) {
            revInd.add(indZoneYzsjPage[i], indIdx);
            revInd.add(indZoneAlarmPage[i], indIdx);
            revInd.add(indZoneTimer3mPage[i], indIdx);
            revInd.add(indZoneTimer30sPage[i], indIdx);
        }

        var rn = revNode.freeze();
        revNodeHead = rn[0];
        revNodeTo = rn[1];
        var rc = revCoil.freeze();
        revCoilHead = rc[0];
        revCoilTo = rc[1];
        var ro = revOutput.freeze();
        revOutputHead = ro[0];
        revOutputTo = ro[1];
        var rd = revDeparture.freeze();
        revDepartureHead = rd[0];
        revDepartureTo = rd[1];
        var rp = revPanel.freeze();
        revPanelHead = rp[0];
        revPanelTo = rp[1];
        var ri = revInd.freeze();
        revIndicationHead = ri[0];
        revIndicationTo = ri[1];
    }

    private static String firstRefOwner(Expr e) {
        if (e.ref() != null) return e.ref().owner();
        for (var p : e.parts()) {
            String found = firstRefOwner(p);
            if (found != null) return found;
        }
        return null;
    }

    static int bank(int group, int banks) {
        return Math.min(banks - 1, Math.max(0, group - 1) / (CONTACTS - 1));
    }
}
