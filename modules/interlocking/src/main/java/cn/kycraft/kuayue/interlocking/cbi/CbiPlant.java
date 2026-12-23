package cn.kycraft.kuayue.interlocking.cbi;

import cn.kycraft.kuayue.interlocking.design.ChannelKey;
import cn.kycraft.kuayue.interlocking.design.InterlockingHostEndpoint;
import cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;
import cn.kycraft.kuayue.interlocking.design.RelayExchange;
import cn.kycraft.kuayue.interlocking.design.RelayExchange.AxleReading;
import cn.kycraft.kuayue.interlocking.design.RelayExchange.AxleState;
import cn.kycraft.kuayue.interlocking.design.RelayExchange.ReadSlot;
import cn.kycraft.kuayue.interlocking.design.RelayExchange.WriteContribution;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.PortBindingDescriptor;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.StandardPortId;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.StationTelemetrySnapshot;

import net.minecraft.core.BlockPos;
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
 *   <li>{@link RelayExchange#transfer()} — exchange 64D block control drives ({@code #bsa}, {@code
 *       #fua}, {@code #sga}, {@code #JSBJ}, {@code #FSBJ}) and sampled proofs ({@code @KTXZ}, {@code
 *       @FSBJ_FB}, lamps, bell, axle state).
 *   <li>{@link #finishTick(long)} — step the deterministic safety kernel and publish point/code
 *       commands back to field devices.
 * </ol>
 */
public final class CbiPlant implements RelayExchange.Endpoint, InterlockingHostEndpoint {
    public static final String PIN_BSA = "bsa";
    public static final String PIN_FUA = "fua";
    public static final String PIN_SGA = "sga";
    public static final String PIN_JSBJ = "jsbj";
    public static final String PIN_FSBJ = "fsbj";
    public static final String PIN_KTXZ = "ktxz";
    public static final String PIN_FSBJ_FB = "fsbj_fb";
    public static final String PIN_KTJ = "ktj";
    public static final String PIN_XZJ = "xzj";
    public static final String PIN_JBD_R = "jbd_r";
    public static final String PIN_JBD_Y = "jbd_y";
    public static final String PIN_JBD_G = "jbd_g";
    public static final String PIN_FBD_R = "fbd_r";
    public static final String PIN_FBD_Y = "fbd_y";
    public static final String PIN_FBD_G = "fbd_g";
    public static final String PIN_BELL = "bell";
    public static final String PIN_AXLE_HEALTHY = "axle_healthy";
    public static final String PIN_AXLE_CLEAR = "axle_clear";
    public static final String PIN_AXLE_OCCUPIED = "axle_occupied";

    public final UUID id;
    public final String dimension;
    public final CbiPlan plan;
    public final CbiRuntimeEngine engine;
    public final CbiField field = new CbiField();
    private final Set<BlockPos> linkedFrames = new LinkedHashSet<>();
    private final Map<String, ChannelKey> readChannels = new LinkedHashMap<>();
    private boolean fieldConnected;
    private boolean saveDirty = true;

    public CbiPlant(UUID id, String dimension, CbiPlan plan) {
        this.id = Objects.requireNonNull(id, "id");
        this.dimension = Objects.requireNonNull(dimension, "dimension");
        this.plan = Objects.requireNonNull(plan, "plan");
        this.engine = new CbiRuntimeEngine(id, plan);
        rebuildExchangeSlots();
    }

    private void rebuildExchangeSlots() {
        readChannels.clear();
        for (var bg : plan.table().blockGates().values()) {
            String key = blockBusKey(bg.gateId(), bg.terminalId());
            readChannels.put(bg.gateId() + "/" + PIN_KTXZ, channel(dimension, key, PIN_KTXZ));
            readChannels.put(bg.gateId() + "/" + PIN_FSBJ_FB, channel(dimension, key, PIN_FSBJ_FB));
            readChannels.put(bg.gateId() + "/" + PIN_KTJ, channel(dimension, key, PIN_KTJ));
            readChannels.put(bg.gateId() + "/" + PIN_XZJ, channel(dimension, key, PIN_XZJ));
            readChannels.put(bg.gateId() + "/" + PIN_JBD_R, channel(dimension, key, PIN_JBD_R));
            readChannels.put(bg.gateId() + "/" + PIN_JBD_Y, channel(dimension, key, PIN_JBD_Y));
            readChannels.put(bg.gateId() + "/" + PIN_JBD_G, channel(dimension, key, PIN_JBD_G));
            readChannels.put(bg.gateId() + "/" + PIN_FBD_R, channel(dimension, key, PIN_FBD_R));
            readChannels.put(bg.gateId() + "/" + PIN_FBD_Y, channel(dimension, key, PIN_FBD_Y));
            readChannels.put(bg.gateId() + "/" + PIN_FBD_G, channel(dimension, key, PIN_FBD_G));
            readChannels.put(bg.gateId() + "/" + PIN_BELL, channel(dimension, key, PIN_BELL));
            if (bg.profile().axle()) {
                readChannels.put(
                        bg.gateId() + "/" + PIN_AXLE_HEALTHY,
                        channel(dimension, key, PIN_AXLE_HEALTHY));
                readChannels.put(
                        bg.gateId() + "/" + PIN_AXLE_CLEAR,
                        channel(dimension, key, PIN_AXLE_CLEAR));
                readChannels.put(
                        bg.gateId() + "/" + PIN_AXLE_OCCUPIED,
                        channel(dimension, key, PIN_AXLE_OCCUPIED));
            }
        }
    }

    public static String blockBusKey(String gateId, UUID terminalId) {
        return terminalId != null ? "cbi_64d:" + terminalId : "cbi_64d:" + gateId;
    }

    public static ChannelKey channel(String dimension, String busKey, String pin) {
        return ChannelKey.device(dimension, busKey, pin);
    }

    public void setLinkedFrames(Collection<BlockPos> frames) {
        linkedFrames.clear();
        if (frames != null) {
            for (var p : frames) if (p != null) linkedFrames.add(p.immutable());
        }
        fieldConnected = !linkedFrames.isEmpty();
        saveDirty = true;
    }

    public void addLinkedFrame(BlockPos pos) {
        if (pos != null && linkedFrames.add(pos.immutable())) {
            fieldConnected = true;
            saveDirty = true;
        }
    }

    public void removeLinkedFrame(BlockPos pos) {
        if (pos != null && linkedFrames.remove(pos)) {
            fieldConnected = !linkedFrames.isEmpty();
            saveDirty = true;
        }
    }

    public Set<BlockPos> linkedFrames() {
        return Collections.unmodifiableSet(linkedFrames);
    }

    public boolean fieldConnected() {
        return fieldConnected;
    }

    public void setFieldConnected(boolean connected) {
        this.fieldConnected = connected;
    }

    public boolean isSaveDirty() {
        return saveDirty || engine.isSaveDirty();
    }

    // ---- Three-phase tick lifecycle ----

    public void prepare(long now) {
        field.sampleInto(engine, fieldConnected);
    }

    public void finishTick(long now) {
        engine.tick();
        field.publishFrom(engine, fieldConnected);
    }

    // ---- RelayExchange.Endpoint (coupling to standalone 64D B1 cabinet) ----

    @Override
    public List<ReadSlot> externalReads() {
        var reads = new ArrayList<ReadSlot>(readChannels.size());
        readChannels.forEach(
                (id, ch) -> reads.add(new ReadSlot(id, ch, false, false, true)));
        return reads;
    }

    @Override
    public List<WriteContribution> collectExternalWrites() {
        var writes = new ArrayList<WriteContribution>();
        for (var bg : plan.table().blockGates().values()) {
            var st = engine.blockGate(bg.gateId()).orElse(null);
            if (st == null) continue;
            String key = blockBusKey(bg.gateId(), bg.terminalId());
            writes.add(new WriteContribution(channel(dimension, key, PIN_BSA), st.bsaDrive()));
            writes.add(new WriteContribution(channel(dimension, key, PIN_FUA), st.fuaDrive()));
            writes.add(new WriteContribution(channel(dimension, key, PIN_SGA), st.sgaDrive()));
            writes.add(new WriteContribution(channel(dimension, key, PIN_JSBJ), st.jsbjDrive()));
            writes.add(new WriteContribution(channel(dimension, key, PIN_FSBJ), st.fsbjDrive()));
        }
        return writes;
    }

    @Override
    public void deliverExternal(String readId, Value value) {
        int split = readId.indexOf('/');
        if (split <= 0) return;
        String gateId = readId.substring(0, split);
        String pin = readId.substring(split + 1);
        var st = engine.blockGate(gateId).orElse(null);
        if (st == null) return;
        Value v = value == null ? Value.UNKNOWN : value;
        switch (pin) {
            case PIN_KTXZ -> st.ktxz = v;
            case PIN_FSBJ_FB -> st.fsbjFb = v;
            case PIN_KTJ -> st.ktj = v;
            case PIN_XZJ -> st.xzj = v;
            case PIN_JBD_R -> st.jbdR = v;
            case PIN_JBD_Y -> st.jbdY = v;
            case PIN_JBD_G -> st.jbdG = v;
            case PIN_FBD_R -> st.fbdR = v;
            case PIN_FBD_Y -> st.fbdY = v;
            case PIN_FBD_G -> st.fbdG = v;
            case PIN_BELL -> st.bell = v;
            case PIN_AXLE_HEALTHY -> st.axleHealthy = v;
            case PIN_AXLE_CLEAR -> st.axleClear = v;
            case PIN_AXLE_OCCUPIED -> st.axleOccupied = v;
            default -> {}
        }
    }

    @Override
    public List<ChannelKey> axleChannels() {
        var out = new ArrayList<ChannelKey>();
        for (var bg : plan.table().blockGates().values()) {
            if (bg.terminalId() != null && bg.profile().axle()) {
                out.add(
                        ChannelKey.terminal(
                                dimension,
                                bg.terminalId(),
                                ChannelKey.Port.AXLE,
                                ChannelKey.Direction.RX));
            }
        }
        return out;
    }

    @Override
    public List<AxleReading> axleReadings() {
        return List.of();
    }

    @Override
    public void deliverAxle(ChannelKey channel, AxleState state) {
        if (channel.local() == null) return;
        UUID tid = channel.local().terminalId();
        for (var bg : plan.table().blockGates().values()) {
            if (tid.equals(bg.terminalId())) {
                var st = engine.blockGate(bg.gateId()).orElse(null);
                if (st != null) {
                    st.axleHealthy = Value.of(state.healthy());
                    st.axleClear = Value.of(state.healthy() && state.clear());
                    st.axleOccupied = Value.of(state.healthy() && !state.clear());
                }
            }
        }
    }

    // ---- InterlockingHostEndpoint delegation ----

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
        return engine.hostOnline() && fieldConnected;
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
        var frames = new LongArrayTag(linkedFrames.stream().mapToLong(BlockPos::asLong).toArray());
        root.put("Frames", frames);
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
        var frames = new ArrayList<BlockPos>();
        for (long raw : root.getLongArray("Frames")) {
            frames.add(BlockPos.of(raw));
        }
        plant.setLinkedFrames(frames);
        plant.saveDirty = false;
        return plant;
    }
}
