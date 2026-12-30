package cn.kycraft.kuayue.interlocking.cbi;

import cn.kycraft.kuayue.interlocking.design.ChannelKey;
import cn.kycraft.kuayue.interlocking.design.InterlockingHostEndpoint;
import cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;
import cn.kycraft.kuayue.interlocking.design.RelayExchange;
import cn.kycraft.kuayue.interlocking.design.RelayExchange.ReadSlot;
import cn.kycraft.kuayue.interlocking.design.RelayExchange.WriteContribution;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.BlockPort;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.PortBindingDescriptor;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.StandardPortId;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.StationTelemetrySnapshot;

import net.minecraft.nbt.*;

import java.util.*;

/**
 * Runtime host wrapping a {@link CbiRuntimeEngine} with Plan B direct field I/O ({@link CbiField})
 * and {@link RelayExchange.Endpoint} integration for coupling with standalone 64D block cabinets.
 *
 * <p>Three-phase tick contract aligned with {@code RelayWorld}:
 * <ol>
 *   <li>{@link #prepare(long)} — sample bound {@code distribution_frame} devices into the engine
 *       (fail-safe UNKNOWN when disconnected).
 *   <li>The shared exchange delivers line indications. The local B1/B2 cabinet exchanges
 *       control contacts and proofs through the connected distribution frame.
 *   <li>{@link #finishTick(long)} — step the deterministic safety kernel and publish point/code
 *       commands back to field devices.
 * </ol>
 */
public final class CbiPlant implements RelayExchange.Endpoint, InterlockingHostEndpoint {
    public final UUID id;
    public final String dimension;
    private final List<RelayExchange.LineTerminal> lineTerminals;
    public final CbiPlan plan;
    public final CbiRuntimeEngine engine;
    public final CbiField field;
    boolean commissioned;
    private final Map<String, ChannelKey> readChannels = new LinkedHashMap<>();
    private final Map<String, List<ChannelKey>> writeChannels = new LinkedHashMap<>();
    private boolean fieldConnected;
    private boolean saveDirty = true;

    public CbiPlant(UUID id, String dimension, CbiPlan plan) {
        this.id = Objects.requireNonNull(id, "id");
        this.dimension = Objects.requireNonNull(dimension, "dimension");
        this.plan = Objects.requireNonNull(plan, "plan");
        lineTerminals = RelayExchange.LineTerminal.collect(dimension, plan.fieldSites().values(), true);
        this.engine = new CbiRuntimeEngine(id, plan);
        this.field = new CbiField(id, engine);
        rebuildExchangeSlots();
    }

    private void rebuildExchangeSlots() {
        readChannels.clear();
        for (var bg : plan.table().blockGates().values()) {
            if (bg.terminalId() == null) continue;
            for (var port : CbiPlan.lineInputs(bg))
                readChannels.put(bg.gateId() + "/" + port, ChannelKey.terminal(
                        dimension, bg.terminalId(), port, ChannelKey.Direction.RX));
            var writes = CbiPlan.lineOutputs(bg).stream().map(port -> ChannelKey.terminal(
                    dimension, bg.terminalId(), port, ChannelKey.Direction.TX)).toList();
            if (!writes.isEmpty()) writeChannels.put(bg.gateId(), writes);
        }
    }

    public static String blockBusKey(String gateId, UUID terminalId) {
        return terminalId != null ? "cbi_64d:" + terminalId : "cbi_64d:" + gateId;
    }

    /** Only the commissioned operator of this gate may drive the physical block machine. */
    public boolean controlsBlock(String gate) {
        return hostOnline() && field.control.hasContact(CbiField.busContact(gate));
    }

    public boolean fieldConnected() {
        return fieldConnected && field.control.granted() && field.conflict().isEmpty();
    }

    /** Contact continuity is live state. A restored cable alone never grants output authority. */
    public void setFieldConnected(boolean connected) {
        if (fieldConnected && !connected) engine.clearFieldInputs();
        this.fieldConnected = connected;
    }

    public boolean isSaveDirty() {
        return saveDirty || engine.isSaveDirty();
    }

    // ---- Three-phase tick lifecycle ----

    public void prepare(long now) {
        field.sampleInto(engine, hostOnline());
        for (var bg : engine.blockGates().values()) {
            bg.receive(null);
            bg.line.clear();
            bg.approach = Value.UNKNOWN;
        }
    }

    public void finishTick(long now) {
        for (var gate : engine.blockGates().values())
            if (!gate.cabinetOnline()) gate.dropButtons();
        engine.tick();
        field.publishFrom(engine, hostOnline());
    }

    // Only line-side repeaters use the shared exchange. Cabinet contacts are local.
    @Override
    public List<RelayExchange.LineTerminal> lineTerminals() {
        return hostOnline() ? lineTerminals.stream().filter(row -> !row.profile().equipment().automatic()
                || field.control.hasContact(row.terminal().toString())).toList() : List.of();
    }

    @Override
    public List<ReadSlot> externalReads() {
        var reads = new ArrayList<ReadSlot>(readChannels.size());
        readChannels.forEach(
                (id, ch) -> reads.add(new ReadSlot(id, ch, false, false, true)));
        return reads;
    }

    @Override
    public List<WriteContribution> collectExternalWrites() {
        if (!hostOnline()) return List.of();
        var writes = new ArrayList<WriteContribution>();
        writeChannels.forEach((gate, channels) -> {
            for (var channel : channels) {
                var local = channel.local();
                if (!field.control.hasContact(local.terminalId().toString())) continue;
                writes.add(new WriteContribution(channel, engine.lineOutput(gate, local.port())));
            }
        });
        return writes;
    }

    @Override
    public void deliverExternal(String readId, Value value) {
        var channel = readChannels.get(readId);
        if (channel == null) return;
        var state = engine.blockGate(readId.substring(0, readId.lastIndexOf('/'))).orElse(null);
        if (state == null) return;
        var local = channel.local();
        if (!hostOnline() || value == null || writeChannels.containsKey(state.gateId)
                && !field.control.hasContact(local.terminalId().toString())) value = Value.UNKNOWN;
        if (local.port() == ChannelKey.Port.JG1) state.approach = value;
        else state.line.put(local.port(), value);
    }

    @Override
    public UUID hostId() {
        return engine.hostId();
    }

    @Override
    public String hostName() {
        return engine.hostName();
    }

    @Override
    public String hostKind() {
        return engine.hostKind();
    }

    @Override
    public boolean hostOnline() {
        return engine.hostOnline() && fieldConnected();
    }

    @Override
    public Set<String> managedAreas() {
        return engine.managedAreas();
    }

    @Override
    public List<PortBindingDescriptor> availablePorts() {
        return engine.availablePorts();
    }

    @Override
    public boolean latched(PortBindingDescriptor binding) {
        return engine.latched(binding);
    }

    @Override
    public StationTelemetrySnapshot telemetrySnapshot() {
        return engine.telemetrySnapshot(hostOnline());
    }

    @Override
    public ActionResult pressPort(
            UUID clientSourceId, StandardPortId port, long now, boolean confirmed) {
        if (!hostOnline()) return ActionResult.reject("CBI 联锁机离线或未连接分线盘");
        if (port instanceof BlockPort block && !writeChannels.containsKey(block.gateId())
                && !engine.blockGate(block.gateId())
                .map(CbiRuntimeEngine.BlockGateState::cabinetOnline).orElse(false))
            return ActionResult.reject("本站口闭塞柜未接通");
        var res = engine.pressPort(clientSourceId, port, now, confirmed);
        if (res.accepted()) saveDirty = true;
        return res;
    }

    @Override
    public ActionResult setLatchPort(UUID clientSourceId, StandardPortId port, boolean locked) {
        if (!hostOnline()) return ActionResult.reject("CBI 联锁机离线或未连接分线盘");
        var res = engine.setLatchPort(clientSourceId, port, locked);
        if (res.accepted()) saveDirty = true;
        return res;
    }

    @Override
    public ActionResult pressComboPorts(
            UUID clientSourceId,
            StandardPortId prefix,
            StandardPortId target,
            long now,
            boolean confirmed) {
        if (!hostOnline()) return ActionResult.reject("CBI 联锁机离线或未连接分线盘");
        var res = engine.pressComboPorts(clientSourceId, prefix, target, now, confirmed);
        if (res.accepted()) saveDirty = true;
        return res;
    }

    @Override
    public ActionResult pollRouteResult(UUID clientSourceId) { return engine.pollRouteResult(clientSourceId); }

    @Override
    public void discardRouteResult(UUID clientSourceId) { engine.discardRouteResult(clientSourceId); }

    @Override
    public void clientDisconnected(UUID clientSourceId) {
        engine.clientDisconnected(clientSourceId);
    }

    // ---- NBT persistence ----

    public CompoundTag save() {
        var root = new CompoundTag();
        root.putUUID("Id", id);
        root.putString("Dimension", dimension);
        root.put("Plan", CbiPlanCodec.encodeTag(plan));
        root.put("Engine", engine.save());
        root.putBoolean("Commissioned", commissioned);
        if (!commissioned) field.conflict().ifPresent(key -> root.putString("Rejected", key));
        saveDirty = false;
        return root;
    }

    public static CbiPlant load(CompoundTag root) {
        UUID id = root.getUUID("Id");
        String dim = root.getString("Dimension");
        var plan = CbiPlanCodec.decodeTag(root.getCompound("Plan"));
        var plant = new CbiPlant(id, dim, plan);
        if (root.contains("Engine", Tag.TAG_COMPOUND)) {
            plant.engine.load(root.getCompound("Engine"));
        }
        plant.commissioned = root.getBoolean("Commissioned");
        if (!plant.commissioned && root.contains("Rejected", Tag.TAG_STRING))
            plant.field.reject(root.getString("Rejected"));
        plant.saveDirty = false;
        return plant;
    }
}
