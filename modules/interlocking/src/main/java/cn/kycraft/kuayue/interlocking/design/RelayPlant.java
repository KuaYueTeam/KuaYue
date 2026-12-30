package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;

import cn.kycraft.kuayue.interlocking.plan.Td5Layout;

import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Face the cabinet. Racks count up from the lower left, TD5 drawings down from the upper left. */
final class RelayPlant implements AutomaticBlock.Interval {
    enum Kind {
        RACK(Direction.UP),
        FRAME(Direction.UP),
        DESK(Direction.DOWN);

        final Direction rows;

        Kind(Direction rows) {
            this.rows = rows;
        }
    }

    record Unit(
            UUID id,
            Kind kind,
            int number,
            BlockPos origin,
            Direction front,
            int width,
            int height) {
        BlockPos at(int col, int row) {
            return origin.relative(front.getCounterClockWise(), col).relative(kind.rows, row);
        }

        int col(BlockPos pos) {
            return (int) Math.floor(x(pos.getCenter()));
        }

        int row(BlockPos pos) {
            return (int) Math.floor(y(pos.getCenter()));
        }

        double x(Vec3 hit) {
            return .5
                    + hit.subtract(origin.getCenter())
                            .dot(Vec3.atLowerCornerOf(front.getCounterClockWise().getNormal()));
        }

        double y(Vec3 hit) {
            return .5 + (hit.y - origin.getY() - .5) * kind.rows.getStepY();
        }

        String label() {
            return switch (kind) {
                case RACK -> RelayPlan.rackNumber(number) + " 架";
                case FRAME -> "分线盘 " + (number + 1);
                case DESK -> "控制盘 " + (number + 1);
            };
        }
    }

    record Link(UUID a, UUID b) {
        static Link of(UUID x, UUID y) {
            return x.compareTo(y) < 0 ? new Link(x, y) : new Link(y, x);
        }
    }

    private static final UUID LEGACY_SOURCE = new UUID(0L, 0L);

    private record ExtraControlSource(int fixedIsland, UUID rackUnitId, Set<String> elementKeys) {}

    final UUID id;
    final String dimension, name, contentHash;
    private final List<RelayExchange.LineTerminal> lineTerminals;
    private final List<AutomaticBlock> circuits;

    @Override
    public List<AutomaticBlock> circuits() {
        return circuits;
    }
    final RelayPlan plan;
    final RelayRuntime sim;
    final Map<String, List<RelayPlan.ExternalRead>> blockDrives;
    final Map<UUID, Unit> units = new LinkedHashMap<>();
    final Set<Link> links = new LinkedHashSet<>();
    final Map<String, UUID> bindings = new LinkedHashMap<>();
    /** Rack-hosted maintained button state (persisted in NBT "Retained"). */
    final Map<String, Boolean> latchedControls = new LinkedHashMap<>();
    /** Transient button presses tracked per source physical unit UUID -> expiry tick. */
    final Map<String, Map<UUID, Long>> activePresses = new HashMap<>();
    /** Derived view mirroring latchedControls + activePresses for legacy callers (e.g. RelayTile). */
    final Map<String, Long> pressed = new HashMap<>();
    final Map<UUID, Integer> parts = new HashMap<>();
    /** Physical unit UUID -> connected electrical island index. */
    final Map<UUID, Integer> unitIslands = new HashMap<>();
    private final Map<UUID, ExtraControlSource> extraControlSources = new LinkedHashMap<>();
    final RelayField field;
    final Map<BlockPos, Unit> tiles = new HashMap<>();
    boolean refresh = true;
    private boolean reloading = false;
    private final Map<UUID, UUID> cabinetClients = new HashMap<>();
    private final Map<UUID, Set<String>> seals = new HashMap<>();
    private final Map<String, StandardPorts.PortBindingDescriptor> buttonTargets = new HashMap<>();
    private final Map<String, Set<String>> outgoingTerminals = new HashMap<>();
    private final BitSet displayed = new BitSet(), present = new BitSet(), dirty = new BitSet();
    final Map<Integer, RelayRackSync.Delta> rackChanges = new HashMap<>();
    private static final class DeskDisplay {
        final ButtonFlash buttons = new ButtonFlash();
        final Map<String, Integer> shown = new HashMap<>();
        long nextBell;
        boolean changed;
    }

    private final Map<UUID, DeskDisplay> displays = new HashMap<>();
    private boolean all;
    private boolean saveDirty = true;
    private CompoundTag savedCache;

    void markSaveDirty() {
        saveDirty = true;
        savedCache = null;
    }

    boolean isSaveDirty() {
        return saveDirty;
    }

    boolean redraw(Unit u) {
        return all
                || switch (u.kind) {
                    case RACK -> rackChanges.containsKey(u.number);
                    case DESK -> displays.containsKey(u.id) && displays.get(u.id).changed;
                    case FRAME -> false;
                };
    }

    RelayPlant(UUID id, String name, String dimension, RelayPlan plan) {
        this(id, name, dimension, plan, "");
    }

    RelayPlant(UUID id, String name, String dimension, RelayPlan plan, String contentHash) {
        this.id = id;
        this.name = name;
        this.dimension = dimension;
        this.contentHash = contentHash == null ? "" : contentHash;
        this.plan = plan;
        circuits = plan.lineLinks.stream().map(AutomaticBlock::new).toList();
        lineTerminals = RelayExchange.LineTerminal.collect(dimension, plan.sites.values(), false).stream()
                .filter(t -> plan.terminals.contains(t.terminal().toString())).toList();
        sim = new RelayRuntime(plan);
        for (var d : plan.portBindings) buttonTargets.put(d.elementKey(), d);
        for (var w : plan.externalWrites)
            if (!w.terminalDevice().isEmpty()) traceButton(w.expr(), w.terminalDevice());
        blockDrives = BlockCabinet.drives(plan);
        field = new RelayField(this);
    }

    int next(Kind kind) {
        var used = new HashSet<Integer>();
        for (var unit : units.values()) if (unit.kind == kind) used.add(unit.number);
        int n = 0;
        while (used.contains(n)) n++;
        if (kind == Kind.DESK && n >= plan.panels.size())
            throw new IllegalArgumentException("没有待安装的控制盘图");
        if (kind == Kind.RACK && n >= plan.racks)
            throw new IllegalArgumentException("本图纸的组合架已全部安装");
        return n;
    }

    Unit install(Kind kind, BlockPos origin, Direction front, int width, int height) {
        int n = next(kind);
        if (kind == Kind.DESK) {
            var board = plan.panels.get(n);
            if (width < PanelSurface.width(board) || height < PanelSurface.height(board))
                throw new IllegalArgumentException(RelayPlan.size(board));
        } else if (width != 2 || height != 3) throw new IllegalArgumentException("请拼成 2x3 的柜体");
        var unit = new Unit(UUID.randomUUID(), kind, n, origin.immutable(), front, width, height);
        add(unit);
        rebuild();
        return unit;
    }

    void add(Unit u) {
        for (int i = 0; i < u.width; i++)
            for (int j = 0; j < u.height; j++)
                if (tiles.containsKey(u.at(i, j))) throw new IllegalArgumentException("柜体已有图纸");
        units.put(u.id, u);
        for (int i = 0; i < u.width; i++)
            for (int j = 0; j < u.height; j++) tiles.put(u.at(i, j), u);
        markSaveDirty();
    }

    List<RelayPlan.Socket> remove(Unit u) {
        var dropped = new ArrayList<RelayPlan.Socket>();
        if (u.kind == Kind.RACK)
            for (var s : plan.list)
                if (s.rack() == u.number && sim.installed.get(s.index())) {
                    sim.insert(s, false);
                    dropped.add(s);
                }
        if (u.kind == Kind.DESK) dropTransientPresses(u.id);
        seals.remove(u.id);
        for (var entry : List.copyOf(extraControlSources.entrySet())) {
            if (u.id.equals(entry.getValue().rackUnitId())) {
                extraControlSources.remove(entry.getKey());
                forgetSource(entry.getKey());
            }
        }
        for (var entry : List.copyOf(bindings.entrySet()))
            if (entry.getValue().equals(u.id)) unbind(entry.getKey());
        units.remove(u.id);
        tiles.values().removeIf(v -> v.equals(u));
        links.removeIf(l -> l.a.equals(u.id) || l.b.equals(u.id));
        if (units.isEmpty()) field.control.close();
        markSaveDirty();
        rebuild();
        return dropped;
    }

    void bind(Unit u, String key) {
        if (u.kind != Kind.FRAME || !plan.terminals.contains(key))
            throw new IllegalArgumentException("图纸中没有该端子");
        if (bindings.containsKey(key)) throw new IllegalArgumentException("该设备已有绑定");
        bindings.put(key, u.id);
        markSaveDirty();
        rebuild();
    }

    void unbind(String key) {
        bindings.remove(key);
        field.clear(key);
        if (bindings.isEmpty()) field.control.close();
        sim.disconnect(key);
        markSaveDirty();
        rebuild();
    }

    boolean link(Unit a, Unit b, boolean disconnect) {
        if (a.id.equals(b.id) || a.kind != Kind.RACK && b.kind != Kind.RACK)
            throw new IllegalArgumentException("信号线的一端须接组合架");
        var l = Link.of(a.id, b.id);
        boolean changed = disconnect ? links.remove(l) : links.add(l);
        if (changed) {
            markSaveDirty();
            rebuild();
        }
        return changed;
    }

    void attachControlSource(UUID sourceUnit, int island, Collection<String> elementKeys) {
        Objects.requireNonNull(sourceUnit, "sourceUnit");
        if (island < 0 || elementKeys == null || elementKeys.isEmpty()) {
            detachControlSource(sourceUnit);
            return;
        }
        var keys = new LinkedHashSet<String>();
        for (String key : elementKeys)
            if (key != null && plan.panelElements.containsKey(key)) keys.add(key);
        if (keys.isEmpty()) {
            detachControlSource(sourceUnit);
            return;
        }
        extraControlSources.put(sourceUnit, new ExtraControlSource(island, null, Set.copyOf(keys)));
        rebuild();
    }

    /** Attach a control source bound to a specific rack unit so it follows that rack's island. */
    void attachControlSource(UUID sourceUnit, UUID rackUnitId, Collection<String> elementKeys) {
        Objects.requireNonNull(sourceUnit, "sourceUnit");
        if (rackUnitId == null || elementKeys == null || elementKeys.isEmpty()) {
            detachControlSource(sourceUnit);
            return;
        }
        var keys = new LinkedHashSet<String>();
        for (String key : elementKeys)
            if (key != null && plan.panelElements.containsKey(key)) keys.add(key);
        if (keys.isEmpty()) {
            detachControlSource(sourceUnit);
            return;
        }
        extraControlSources.put(sourceUnit, new ExtraControlSource(-1, rackUnitId, Set.copyOf(keys)));
        rebuild();
    }

    int sourceIsland(UUID sourceUnit) {
        if (sourceUnit == null || !active()) return -1;
        var src = extraControlSources.get(sourceUnit);
        if (src == null) return -1;
        Integer isl = src.rackUnitId() != null ? unitIslands.getOrDefault(src.rackUnitId(), -1) : src.fixedIsland();
        if (isl == null || isl < 0) return -1;
        for (int rackIsl : sim.islands) {
            if (rackIsl == isl) return isl;
        }
        return -1;
    }

    boolean isLatched(String elementKey) {
        return Boolean.TRUE.equals(latchedControls.get(elementKey));
    }

    void detachControlSource(UUID sourceUnit) {
        if (sourceUnit == null) return;
        forgetSource(sourceUnit);
        if (extraControlSources.remove(sourceUnit) != null) rebuild();
    }

    private void forgetSource(UUID source) {
        dropTransientPresses(source);
        for (var client : List.copyOf(cabinetClients.entrySet()))
            if (source.equals(client.getValue())) dropTransientPresses(client.getKey());
    }

    UUID cabinetClient(UUID cabinet, UUID client) {
        if (!cabinet.equals(client)) cabinetClients.put(client, cabinet);
        return client;
    }

    void dropTransientPresses(UUID sourceUnit) {
        cabinetClients.remove(sourceUnit);
        var it = activePresses.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            String key = e.getKey();
            if (e.getValue().remove(sourceUnit) != null && e.getValue().isEmpty()) {
                it.remove();
                syncPressedMirror(key);
                if (!Boolean.TRUE.equals(latchedControls.get(key)) && sim.hasOwnerIsland(key)) {
                    sim.input(key, "按下", Value.OFF);
                    refresh = true;
                }
            } else {
                syncPressedMirror(key);
            }
        }
    }

    private boolean isTransientActive(String key) {
        var map = activePresses.get(key);
        return map != null && !map.isEmpty();
    }

    private void syncPressedMirror(String key) {
        if (Boolean.TRUE.equals(latchedControls.get(key))) {
            pressed.put(key, Long.MAX_VALUE);
            return;
        }
        var map = activePresses.get(key);
        if (map == null || map.isEmpty()) {
            pressed.remove(key);
            return;
        }
        long max = Long.MIN_VALUE;
        for (long until : map.values()) if (until > max) max = until;
        pressed.put(key, max);
    }

    /** Drop momentary commands when field authority is lost; maintained safety latches remain. */
    void dropFieldCommands() {
        for (String key : List.copyOf(activePresses.keySet())) {
            activePresses.remove(key);
            syncPressedMirror(key);
            if (!Boolean.TRUE.equals(latchedControls.get(key)) && sim.hasOwnerIsland(key))
                sim.input(key, "按下", Value.OFF);
        }
        refresh = true;
    }

    private static int[] toIntArray(BitSet bits) {
        int[] out = new int[bits.cardinality()];
        int idx = 0;
        for (int b = bits.nextSetBit(0); b >= 0; b = bits.nextSetBit(b + 1)) out[idx++] = b;
        return out;
    }

    void rebuild() {
        parts.clear();
        // Numeric island ids are local to this wiring pass. Never reuse their old indications.
        sim.clearPanels();
        displays.keySet().retainAll(units.keySet());
        unitIslands.clear();
        sim.endpoints.clear();
        sim.multiEndpoints.clear();
        Arrays.fill(sim.islands, -1);
        int part = 0;
        for (var start : units.keySet())
            if (!parts.containsKey(start)) {
                var q = new ArrayDeque<UUID>();
                q.add(start);
                while (!q.isEmpty()) {
                    var id = q.removeFirst();
                    if (parts.putIfAbsent(id, part) != null) continue;
                    for (var l : links) {
                        if (l.a.equals(id)) q.add(l.b);
                        if (l.b.equals(id)) q.add(l.a);
                    }
                }
                part++;
            }
        unitIslands.putAll(parts);
        for (var u : units.values())
            if (u.kind == Kind.RACK) sim.islands[u.number] = unitIslands.get(u.id);
        var active = new HashSet<Integer>();
        for (int group : sim.islands) if (group >= 0) active.add(group);
        var ownerSources = new LinkedHashMap<String, BitSet>();
        for (var u : units.values()) {
            int isl = unitIslands.get(u.id);
            if (u.kind == Kind.DESK && active.contains(isl)) {
                for (String k : plan.panels.get(u.number).elements().keySet()) {
                    ownerSources.computeIfAbsent(k, x -> new BitSet()).set(isl);
                }
            }
        }
        for (var entry : extraControlSources.entrySet()) {
            var src = entry.getValue();
            Integer isl =
                    src.rackUnitId() != null ? unitIslands.getOrDefault(src.rackUnitId(), -1) : src.fixedIsland();
            if (isl != null && active.contains(isl)) {
                unitIslands.put(entry.getKey(), isl);
                for (String k : src.elementKeys()) {
                    ownerSources.computeIfAbsent(k, x -> new BitSet()).set(isl);
                }
            }
        }
        for (var press : List.copyOf(activePresses.entrySet())) {
            String key = press.getKey();
            press.getValue().keySet().removeIf(src -> !canOperate(src, key));
            if (press.getValue().isEmpty()) activePresses.remove(key);
            syncPressedMirror(key);
        }
        for (var entry : plan.panelElements.entrySet()) {
            String k = entry.getKey();
            boolean maintained = entry.getValue().maintained();
            var srcIslands = ownerSources.get(k);
            if (srcIslands != null && !srcIslands.isEmpty()) {
                sim.setOwnerIslands(k, toIntArray(srcIslands));
                if (maintained && latchedControls.putIfAbsent(k, false) == null) markSaveDirty();
                if (entry.getValue().role() == Td5Layout.Role.BUTTON) {
                    boolean on =
                            maintained
                                    ? Boolean.TRUE.equals(latchedControls.get(k))
                                    : isTransientActive(k);
                    sim.input(k, "按下", Value.of(on));
                }
            } else if (maintained && latchedControls.containsKey(k)) {
                // Rack-hosted maintained latch survives loss of every operator desk/cabinet.
                var targets = buttonTargets.get(k);
                var retained = new BitSet();
                if (targets != null) for (int rack : targets.targetRacks()) {
                    if (rack >= 0 && rack < sim.islands.length && sim.islands[rack] >= 0)
                        retained.set(sim.islands[rack]);
                }
                if (retained.isEmpty()) sim.clearOwnerIslands(k);
                else sim.setOwnerIslands(k, toIntArray(retained));
                sim.input(k, "按下", Value.of(Boolean.TRUE.equals(latchedControls.get(k))));
            } else {
                sim.clearOwnerIslands(k);
                sim.input(k, "按下", Value.UNKNOWN);
            }
        }
        bindings.forEach(
                (key, id) -> {
                    Integer isl = unitIslands.get(id);
                    if (isl != null && active.contains(isl)) sim.setOwnerIslands(key, isl);
                    else sim.disconnect(key);
                });
        sim.wake();
        refresh = true;
        field.rescan = true;
    }

    RelayPlan.Socket insert(Unit u, RelayPlan.Type type) {
        if (u.kind == Kind.RACK)
            for (var s : plan.list)
                if (s.rack() == u.number && s.type() == type && !sim.installed.get(s.index())) {
                    sim.insert(s, true);
                    markSaveDirty();
                    refresh = true;
                    return s;
                }
        throw new IllegalArgumentException("本架没有匹配的空孔位");
    }

    RelayPlan.Socket take(Unit u, Vec3 hit) {
        int hole = (int) Math.floor(u.x(hit) * RelayPlan.PER_BLOCK) + 1,
                layer = (int) Math.floor((u.y(hit) - .08) / .26) + 1;
        if (u.kind == Kind.RACK)
            for (var s : plan.list)
                if (s.rack() == u.number
                        && s.hole() == hole
                        && s.layer() == layer
                        && sim.installed.get(s.index())) {
                    sim.insert(s, false);
                    markSaveDirty();
                    refresh = true;
                    return s;
                }
        throw new IllegalArgumentException("请对准要取出的继电器");
    }

    private void traceButton(RelayPlan.Expr expr, String terminal) {
        if (expr.ref() != null && "按下".equals(expr.ref().member())
                && plan.panelElements.containsKey(expr.ref().owner()))
            outgoingTerminals.computeIfAbsent(expr.ref().owner(), k -> new HashSet<>()).add(terminal);
        for (var part : expr.parts()) traceButton(part, terminal);
    }

    boolean reachable(int island, StandardPorts.PortBindingDescriptor target) {
        if (island < 0) return false;
        for (int rack : target.targetRacks())
            if (rack < 0 || rack >= sim.islands.length || sim.islands[rack] != island) return false;
        var direct = outgoingTerminals.getOrDefault(target.elementKey(), Set.of());
        for (String terminal : direct)
            if (unitIslands.getOrDefault(bindings.get(terminal), -1) != island) return false;
        // DSA only silences the local alarm. Direct block controls terminate at the frame.
        return !target.targetRacks().isEmpty() || !direct.isEmpty()
                || target.primaryPort().role() == StandardPorts.Role.DSA;
    }

    private boolean canOperate(UUID source, String key) {
        if (source == null) return false;
        if (LEGACY_SOURCE.equals(source)) return sim.hasOwnerIsland(key);
        var origin = cabinetClients.getOrDefault(source, source);
        int island = unitIslands.getOrDefault(origin, -1);
        if (island < 0) return false;
        boolean connected = false;
        for (int group : sim.islands) if (group == island) connected = true;
        if (!connected) return false;
        var desk = units.get(origin);
        var cabinet = extraControlSources.get(origin);
        if (desk != null) {
            if (desk.kind != Kind.DESK || !plan.panels.get(desk.number).elements().containsKey(key)
                    || sealed(desk, key)) return false;
        } else if (cabinet == null || !cabinet.elementKeys().contains(key)) return false;
        var target = buttonTargets.get(key);
        return target == null ? desk != null : reachable(island, target);
    }

    boolean sealed(Unit desk, String key) {
        return seals.getOrDefault(desk.id, Set.of()).contains(key);
    }

    boolean sealedAt(Unit desk, Vec3 hit) {
        var board = plan.panels.get(desk.number);
        var button = PanelSurface.of(desk, board).button(board, desk.x(hit), desk.y(hit));
        return button != null && sealed(desk, button.element());
    }

    boolean seal(Unit desk, Vec3 hit) {
        var board = plan.panels.get(desk.number);
        var button = PanelSurface.of(desk, board).button(board, desk.x(hit), desk.y(hit));
        if (button == null || !seals.computeIfAbsent(desk.id, k -> new HashSet<>()).add(button.element()))
            return false;
        markSaveDirty();
        refresh = true;
        return true;
    }

    String press(Unit u, Vec3 hit, long now) {
        return press(u, hit, now, false);
    }

    private boolean requiresSealConfirm(String elementKey) {
        for (var b : plan.portBindings) {
            if (b.elementKey().equals(elementKey)) return b.requiresSealConfirm();
        }
        return false;
    }

    String press(Unit u, Vec3 hit, long now, boolean confirmed) {
        if (field.control.conflict().isPresent()) return "现场设备控制权冲突，联锁机已停用";
        var board = plan.panels.get(u.number);
        var button = PanelSurface.of(u, board).button(board, u.x(hit), u.y(hit));
        if (button == null) return "";
        String key = button.element();
        if (sealed(u, key)) {
            if (!confirmed) return "按钮已加铅封，潜行右键拆封";
            seals.get(u.id).remove(key);
            markSaveDirty();
            refresh = true;
            return "已拆封，再次右键操作";
        }
        if (!canOperate(u.id, key)) return "按钮未接通对应组合架或端子";
        var el = board.elements().get(key);
        var source = el.source();
        if (!confirmed && source.startsWith("block/")
                && (key.equals(Td5Layout.elementId(board.area(), source, "JFA"))
                    || key.equals(Td5Layout.elementId(board.area(), source, "FFA"))))
            return "辅助改方须核实区间状态，潜行按下确认";
        if (!confirmed && source.startsWith("block/")
                && key.equals(Td5Layout.elementId(board.area(), source, "FLA")))
            return "请人工确认列车完整到达、区间无车，潜行按下计轴复零";
        if (!confirmed
                && source.startsWith("block/")
                && key.equals(Td5Layout.elementId(board.area(), source, "SGA")))
            return "事故复原须核实区间状态，潜行按下确认";
        if (el.maintained()) {
            return setLatch(u.id, key, !Boolean.TRUE.equals(latchedControls.get(key)));
        }
        return pressTransient(u.id, key, now, 6, true);
    }

    String pressTransient(
            UUID sourceUnit, String elementKey, long now, int durationTicks, boolean confirmed) {
        if (field.control.conflict().isPresent()) return "现场设备控制权冲突，联锁机已停用";
        if (!canOperate(sourceUnit, elementKey)) return "";
        var el = plan.panelElements.get(elementKey);
        if (el == null || el.role() != Td5Layout.Role.BUTTON) return "";
        if (el.maintained()) return setLatch(sourceUnit, elementKey, !Boolean.TRUE.equals(latchedControls.get(elementKey)));
        if (!confirmed && requiresSealConfirm(elementKey))
            return "事故复原须核实区间状态，潜行按下确认";
        int ticks = durationTicks > 0 ? durationTicks : 6;
        UUID owner = sourceUnit != null ? sourceUnit : LEGACY_SOURCE;
        activePresses.computeIfAbsent(elementKey, k -> new HashMap<>()).put(owner, now + ticks);
        syncPressedMirror(elementKey);
        if (sim.hasOwnerIsland(elementKey)) sim.input(elementKey, "按下", Value.ON);
        refresh = true;
        return el.name();
    }

    String setLatch(UUID sourceUnit, String elementKey, boolean locked) {
        if (field.control.conflict().isPresent()) return "现场设备控制权冲突，联锁机已停用";
        if (!canOperate(sourceUnit, elementKey)) return "";
        var el = plan.panelElements.get(elementKey);
        if (el == null || !el.maintained()) return "";
        if (!Objects.equals(latchedControls.put(elementKey, locked), locked)) markSaveDirty();
        syncPressedMirror(elementKey);
        // Rack hosts maintained state: always output confirmed value regardless of operator link state.
        sim.input(elementKey, "按下", Value.of(locked));
        refresh = true;
        return el.name();
    }

    boolean pressCombo(
            UUID sourceUnit,
            String prefixKey,
            String targetKey,
            long now,
            int overlapTicks,
            boolean confirmed) {
        if (field.control.conflict().isPresent()) return false;
        if (!canOperate(sourceUnit, prefixKey) || !canOperate(sourceUnit, targetKey)) return false;
        var prefix = plan.panelElements.get(prefixKey);
        var target = plan.panelElements.get(targetKey);
        if (prefix == null
                || target == null
                || prefix.role() != Td5Layout.Role.BUTTON
                || target.role() != Td5Layout.Role.BUTTON) return false;
        if (!confirmed && (requiresSealConfirm(prefixKey) || requiresSealConfirm(targetKey)))
            return false;
        int ticks = overlapTicks > 0 ? overlapTicks : 8;
        pressTransient(sourceUnit, prefixKey, now, ticks, true);
        pressTransient(sourceUnit, targetKey, now, ticks, true);
        return true;
    }

    StationTelemetry.StationTelemetrySnapshot sampleTelemetry(
            java.util.function.IntPredicate islandAllowed) {
        return sim.sampleTelemetry(islandAllowed);
    }

    void actuate(String key, Td5Layout.Element button, long now) {
        if (field.control.conflict().isPresent()) return;
        if (button.maintained()) {
            setLatch(LEGACY_SOURCE, key, !Boolean.TRUE.equals(latchedControls.get(key)));
        } else {
            pressTransient(LEGACY_SOURCE, key, now, 6, true);
        }
    }

    Map<String, Integer> lights(Unit desk) {
        return sim.panel(unitIslands.getOrDefault(desk.id, -1));
    }

    long flashStart(Unit desk, String key) {
        var display = displays.get(desk.id);
        return display == null ? 0 : display.buttons.start(key);
    }

    Set<String> bells(Unit desk) {
        return sim.ringing(unitIslands.getOrDefault(desk.id, -1));
    }

    boolean bellDue(Unit desk, long now) {
        var display = displays.get(desk.id);
        if (display == null) return false;
        if (field.control.conflict().isPresent()
                || Collections.disjoint(plan.panels.get(desk.number).elements().keySet(), bells(desk))) {
            display.nextBell = 0;
            return false;
        }
        if (now < display.nextBell) return false;
        display.nextBell = now + 12;
        return true;
    }

    boolean active() {
        return !units.isEmpty() && sim.fault.isEmpty() && field.control.conflict().isEmpty();
    }

    @Override
    public List<RelayExchange.LineTerminal> lineTerminals() {
        return lineTerminals.stream().filter(row -> !row.profile().equipment().automatic()
                || wired(row.terminal().toString())).toList();
    }

    @Override
    public List<RelayExchange.ReadSlot> externalReads() {
        if (plan.externalReads.isEmpty()) return List.of();
        var list = new ArrayList<RelayExchange.ReadSlot>(plan.externalReads.size());
        for (var r : plan.externalReads.values()) {
            if (BlockCabinet.isDrive(r)) continue;
            list.add(
                    new RelayExchange.ReadSlot(
                            r.page().id(), r.channel(), r.all(), r.initial(), r.requireLinked()));
        }
        return list;
    }

    @Override
    public List<RelayExchange.WriteContribution> collectExternalWrites() {
        if (!active() || plan.externalWrites.isEmpty()) return List.of();
        var list = new ArrayList<RelayExchange.WriteContribution>(plan.externalWrites.size());
        for (var w : plan.externalWrites) {
            var local = w.channel().local();
            if (local != null && LinePorts.occupancy(local.port())) {
                // Every component contributes, even when its wire is lost.
                boolean valid = writeOnline(w) && sim.inputs.get(
                        new InterlockingProject.Page(w.terminalDevice(), "接收有效")) == Value.ON;
                list.add(new RelayExchange.WriteContribution(w.channel(),
                        valid ? sim.evaluateExternal(w) : Value.UNKNOWN));
            } else if (writeOnline(w)) {
                list.add(new RelayExchange.WriteContribution(w.channel(), sim.evaluateExternal(w)));
            }
        }
        return list;
    }

    private boolean writeOnline(RelayPlan.ExternalWrite w) {
        String contact = RelayField.outputContact(w);
        if (contact != null && !field.control.hasContact(contact)) return false;
        if (!w.terminalDevice().isEmpty()) {
            if (!bindings.containsKey(w.terminalDevice())
                    || field.missing.contains(w.terminalDevice())
                    || !sim.endpoints.containsKey(w.terminalDevice())) return false;
        }
        if (w.channel().local() != null
                && (!wired(w.terminalDevice())
                        || sim.writeIsland(w) != sim.island(w.terminalDevice()))) return false;
        return sim.writeIsland(w) >= 0;
    }

    @Override
    public void deliverExternal(String readId, Value value) {
        var page = InterlockingProject.Page.parse(readId);
        var slot = plan.externalReads.get(page);
        if (!active()) value = Value.UNKNOWN;
        if (slot != null && slot.channel().local() != null) {
            var local = slot.channel().local();
            var id = local.terminalId().toString();
            if (!local.port().isLineSide() || plan.terminals.contains(id)) {
                if (!wired(id) || sim.island(id) != sim.island(page.owner())) value = Value.UNKNOWN;
            }
        }
        sim.deliverExternal(page, value);
    }

    boolean wired(String id) {
        return active()
                && bindings.containsKey(id)
                && sim.island(id) >= 0
                && !field.missing.contains(id)
                && field.bound.containsKey(id);
    }

    void measured(RelayPlan.AxleBinding a, RelayExchange.AxleState state) {
        sim.input(
                a.healthyPage().owner(),
                a.healthyPage().member(),
                state == null ? Value.UNKNOWN : Value.of(state.healthy()));
        sim.input(
                a.clearPage().owner(),
                a.clearPage().member(),
                state == null ? Value.UNKNOWN : Value.of(state.clear()));
        sim.input(
                a.occupiedPage().owner(),
                a.occupiedPage().member(),
                state == null ? Value.UNKNOWN : Value.of(state.healthy() && state.netAxles() > 0));
    }

    void prepare(long now) {
        var it = activePresses.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            String key = e.getKey();
            var sources = e.getValue();
            boolean removed = sources.entrySet().removeIf(se -> se.getValue() <= now);
            if (!removed) continue;
            if (sources.isEmpty()) {
                it.remove();
                syncPressedMirror(key);
                if (!Boolean.TRUE.equals(latchedControls.get(key)) && sim.hasOwnerIsland(key))
                    sim.input(key, "按下", Value.OFF);
                refresh = true;
            } else {
                syncPressedMirror(key);
            }
        }
        field.sample(reloading);
    }

    // Use the same settled indications for the physical rack, console and local tester.
    private long indicationTick = Long.MIN_VALUE;

    boolean indicationsChanged(long now) {
        return indicationTick == now;
    }

    boolean finishTick(long now) {
        boolean changed;
        if (field.control.conflict().isPresent()) {
            // Keep the failed machine de-energized until a field scan grants its whole proposal.
            changed = false;
        } else {
            if (reloading) sim.wake();
            changed = sim.tick(now);
            reloading = false;
            if (changed) field.publish();
            field.driveSignals(now);
        }
        if (changed) {
            if (sim.persistentChanged) {
                sim.persistentChanged = false;
                markSaveDirty();
            }
        }
        if (field.lightChanged) markSaveDirty();
        if (!changed && !refresh) return false;
        all = refresh;
        refresh = false;
        // Compare settled outputs, once per tick. Loading, inserting and removing are silent.
        rackChanges.clear();
        dirty.clear();
        dirty.or(present);
        dirty.xor(sim.installed);
        displayed.xor(sim.up);
        dirty.or(displayed);
        if (all || !dirty.isEmpty()) indicationTick = now;
        for (int n = dirty.nextSetBit(0); n >= 0; n = dirty.nextSetBit(n + 1)) {
            var socket = plan.list.get(n);
            boolean installed = sim.installed.get(n);
            var delta = rackChanges.computeIfAbsent(socket.rack(), k -> new RelayRackSync.Delta());
            delta.changed(socket.layer() - 1, present.get(n) && installed, sim.up.get(n));
        }
        // Every changed row is absolute. Keep all other slots when a single contact changes.
        rackChanges.forEach(
                (rack, delta) -> {
                    for (var socket : plan.rackSockets.get(rack)) {
                        if (sim.installed.get(socket.index()))
                            delta.put(
                                    socket.layer() - 1,
                                    socket.hole() - 1,
                                    sim.up.get(socket.index()));
                    }
                });
        present.clear();
        present.or(sim.installed);
        displayed.clear();
        displayed.or(sim.up);
        for (var desk : units.values()) {
            if (desk.kind != Kind.DESK) continue;
            var display = displays.computeIfAbsent(desk.id, ignored -> new DeskDisplay());
            var values = lights(desk);
            display.changed = !display.shown.equals(values);
            if (display.changed) {
                indicationTick = now;
                display.shown.clear();
                display.shown.putAll(values);
                display.buttons.update(plan.panels.get(desk.number).elements(), values, now);
            }
        }
        return true;
    }

    boolean tick(long now) {
        prepare(now);
        return finishTick(now);
    }

    CompoundTag save() {
        if (!saveDirty && savedCache != null) return savedCache.copy();
        var tag = new CompoundTag();
        tag.putUUID("Id", id);
        tag.putString("Name", name);
        tag.putString("Dimension", dimension);
        if (!contentHash.isEmpty()) tag.putString("ContentHash", contentHash);
        tag.put("Definition", RelayPlanCodec.encode(plan));
        var cabinets = new ListTag();
        for (var u : units.values()) {
            var t = new CompoundTag();
            t.putUUID("Id", u.id);
            t.putString("Kind", u.kind.name());
            t.putInt("Number", u.number);
            t.putLong("Origin", u.origin.asLong());
            t.putString("Front", u.front.getName());
            t.putInt("Width", u.width);
            t.putInt("Height", u.height);
            cabinets.add(t);
        }
        tag.put("Units", cabinets);
        var wires = new ListTag();
        for (var l : links) {
            var t = new CompoundTag();
            t.putUUID("A", l.a);
            t.putUUID("B", l.b);
            wires.add(t);
        }
        tag.put("Links", wires);
        var ports = new CompoundTag();
        bindings.forEach(ports::putUUID);
        tag.put("Ports", ports);
        var slots = new CompoundTag();
        for (var s : plan.list)
            if (sim.installed.get(s.index()))
                slots.putBoolean(s.page().id() + ":" + s.copy(), true);
        tag.put("Slots", slots);
        var values = new CompoundTag();
        sim.memory.forEach((key, v) -> values.putBoolean(key, v == Value.ON));
        // Sparse memory normally omits idle coils. Persist a positive record of an idle
        // 64F machine so an incomplete saved state cannot silently clear a departure.
        for (var block : plan.indications().blocks()) {
            var lock = block.lampPages().get("LOCKED");
            if (lock != null && plan.coils.containsKey(lock) && !values.contains(lock.id()))
                values.putBoolean(lock.id(), false);
        }
        tag.put("Values", values);
        var delay = new CompoundTag();
        sim.pending.forEach(
                (key, v) -> delay.putLong(key, v.target() == Value.ON ? v.due() : ~v.due()));
        tag.put("Delays", delay);
        var retained = new CompoundTag();
        latchedControls.forEach(retained::putBoolean);
        var packedSeals = new ListTag();
        seals.forEach((desk, keys) -> keys.forEach(key -> {
            var item = new CompoundTag();
            item.putUUID("Desk", desk);
            item.putString("Key", key);
            packedSeals.add(item);
        }));
        tag.put("Seals", packedSeals);
        tag.put("Retained", retained);
        tag.put("Light", field.save());
        savedCache = tag;
        saveDirty = false;
        return tag.copy();
    }

    static RelayPlant load(CompoundTag tag) {
        var plant =
                new RelayPlant(
                        tag.getUUID("Id"),
                        tag.getString("Name"),
                        tag.getString("Dimension"),
                        RelayPlanCodec.decode(tag.getCompound("Definition")),
                        tag.getString("ContentHash"));
        tag.getList("Units", Tag.TAG_COMPOUND)
                .forEach(
                        v -> {
                            var t = (CompoundTag) v;
                            plant.add(
                                    new Unit(
                                            t.getUUID("Id"),
                                            Kind.valueOf(t.getString("Kind")),
                                            t.getInt("Number"),
                                            BlockPos.of(t.getLong("Origin")),
                                            Direction.byName(t.getString("Front")),
                                            t.getInt("Width"),
                                            t.getInt("Height")));
                        });
        tag.getList("Links", Tag.TAG_COMPOUND)
                .forEach(
                        v -> {
                            var t = (CompoundTag) v;
                            var a = plant.units.get(t.getUUID("A"));
                            var b = plant.units.get(t.getUUID("B"));
                            if (a == null
                                    || b == null
                                    || a == b
                                    || a.kind() != Kind.RACK && b.kind() != Kind.RACK)
                                throw new IllegalArgumentException("机架信号线无效");
                            plant.links.add(Link.of(a.id(), b.id()));
                        });
        var ports = tag.getCompound("Ports");
        for (String k : ports.getAllKeys()) {
            var frame = plant.units.get(ports.getUUID(k));
            if (frame == null || frame.kind() != Kind.FRAME || !plant.plan.terminals.contains(k))
                throw new IllegalArgumentException("分线盘接线不在本机图纸内");
            plant.bindings.put(k, frame.id());
        }
        var slots = tag.getCompound("Slots");
        for (var s : plant.plan.list)
            if (slots.getBoolean(s.page().id() + ":" + s.copy())) plant.sim.insert(s, true);
        var values = tag.getCompound("Values");
        for (var k : values.getAllKeys()) {
            if (!plant.plan.coils.containsKey(InterlockingProject.Page.parse(k))
                    || !values.contains(k, Tag.TAG_BYTE))
                throw new IllegalArgumentException("继电器状态不在本机图纸内");
            plant.sim.memory.put(k, Value.of(values.getBoolean(k)));
        }
        for (var block : plant.plan.indications().blocks()) {
            var lock = block.lampPages().get("LOCKED");
            if (lock != null && plant.plan.coils.containsKey(lock))
                plant.sim.memory.putIfAbsent(lock.id(), Value.ON);
        }
        var delay = tag.getCompound("Delays");
        for (var k : delay.getAllKeys()) {
            long due = delay.getLong(k);
            var winding = plant.plan.coils.get(InterlockingProject.Page.parse(k));
            if (winding != null) {
                var out = winding.out();
                plant.sim.pending.put(
                        k,
                        new LogicExecution.Pending(
                                Value.of(due >= 0),
                                due >= 0 ? out.setDelayTicks() : out.resetDelayTicks(),
                                due >= 0 ? due : ~due));
            }
        }
        for (var key : tag.getCompound("Retained").getAllKeys()) {
            var button = plant.plan.panelElements.get(key);
            if (button != null && button.maintained()) {
                boolean on = tag.getCompound("Retained").getBoolean(key);
                plant.latchedControls.put(key, on);
                if (on) plant.pressed.put(key, Long.MAX_VALUE);
            }
        }
        for (var raw : tag.getList("Seals", Tag.TAG_COMPOUND)) {
            var item = (CompoundTag) raw;
            if (!item.hasUUID("Desk")) continue;
            var desk = plant.units.get(item.getUUID("Desk"));
            String key = item.getString("Key");
            if (desk != null && desk.kind == Kind.DESK && plant.plan.panels.get(desk.number).elements().containsKey(key))
                plant.seals.computeIfAbsent(desk.id, x -> new HashSet<>()).add(key);
        }
        plant.field.load(tag.getCompound("Light"));
        plant.rebuild();
        plant.reloading = true;
        plant.savedCache = tag.copy();
        plant.saveDirty = false;
        return plant;
    }
}
