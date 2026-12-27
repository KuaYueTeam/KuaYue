package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;
import static cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.key;

import cn.kycraft.kuayue.interlocking.signal.RouteIndicator;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * A scratch pad for testing author drafts. Only explicit steps commit memory. Simulated field
 * equipment and test inputs stay local to this document, independent of world devices.
 */
public final class DesignTrial implements AutomaticBlock.Interval {
    private final Map<String, Value> inputs = new ConcurrentHashMap<>(),
            memory = new ConcurrentHashMap<>();
    private final Map<ChannelKey, Value> externalMocks = new ConcurrentHashMap<>();
    private final Map<String, Value> externalInputs = new ConcurrentHashMap<>();
    private final Map<ChannelKey, RelayExchange.AxleReading> localAxleReadings = new ConcurrentHashMap<>();
    private volatile boolean jointMode;
    private volatile boolean inJointStep;
    private final Map<ChannelKey, TrialCounters> mockCounters = new ConcurrentHashMap<>();

    // Project edits normalize the same instance in place. Keep the previous scope independently
    // so a returned field starts like a newly opened one without resetting other stations' faults.
    private final Set<String> installed = new HashSet<>();
    private RelayExchange virtual = new RelayExchange();
    private final Map<UUID, UUID> lastTrialPeers = new HashMap<>();
    private final Set<UUID> unplugged = new HashSet<>();
    private final Map<UUID, UUID> virtualPeers = new LinkedHashMap<>();
    private volatile List<String> lineEvents = List.of();
    private int suppressPublish;
    private volatile Snapshot publishedSnapshot = Snapshot.EMPTY;

    private interface StateView {
        InterlockingProject station();

        Map<String, Value> inputs();

        Map<String, Value> memory();

        Map<ChannelKey, Value> externalMocks();

        Map<String, Value> externalInputs();

        Map<UUID, UUID> virtualPeers();

        boolean jointMode();

        default Value get(String owner, String port) {
            var s = station();
            if (s != null
                    && s.panelElements.containsKey(owner)
                    && ("按下".equals(port) || "按下已知".equals(port)))
                return port.equals("按下已知")
                        ? Value.ON
                        : inputs().getOrDefault(owner + "/按下", Value.OFF);
            var observed = InterlockingProject.observedPort(port);
            if (observed != null)
                return Value.of(InterlockingProject.inputKnown(observed, inputs().get(owner + "/" + observed)));
            return inputs().getOrDefault(
                    owner + "/" + port, memory().getOrDefault(owner + "/" + port, Value.UNKNOWN));
        }
    }

    /**
     * Immutable, thread-safe view of a completed trial state. UI/inspector threads read from {@link
     * #snapshot()} without racing on mutable trial maps while {@link #advance} runs on a worker
     * thread.
     */
    public static final class Snapshot implements StateView {
        static final Snapshot EMPTY =
                new Snapshot(
                        0,
                        null,
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        false,
                        List.of(),
                        "", Map.of());

        private final long step;
        private final InterlockingProject station;
        private final Map<String, Value> inputs;
        private final Map<String, Value> memory;
        private final Map<ChannelKey, Value> externalMocks;
        private final Map<String, Value> externalInputs;
        private final Map<String, LogicExecution.Pending> pending;
        private final Map<InterlockingProject.Page, String> requests;
        private final Map<UUID, UUID> virtualPeers;
        private final boolean jointMode;
        private final List<String> lineEvents;
        private final String keyLog;
        private final Map<ChannelKey, TrialCounters.View> counters;

        TrialCounters.View counters(ChannelKey channel) { return counters.get(channel); }

        Snapshot(
                long step,
                InterlockingProject station,
                Map<String, Value> inputs,
                Map<String, Value> memory,
                Map<ChannelKey, Value> externalMocks,
                Map<String, Value> externalInputs,
                Map<String, LogicExecution.Pending> pending,
                Map<InterlockingProject.Page, String> requests,
                Map<UUID, UUID> virtualPeers,
                boolean jointMode,
                List<String> lineEvents,
                String keyLog, Map<ChannelKey, TrialCounters.View> counters) {
            this.counters = Map.copyOf(counters);
            this.step = step;
            this.station = station;
            this.inputs = Map.copyOf(inputs);
            this.memory = Map.copyOf(memory);
            this.externalMocks = Map.copyOf(externalMocks);
            this.externalInputs = Map.copyOf(externalInputs);
            this.pending = Map.copyOf(pending);
            this.requests = Map.copyOf(requests);
            this.virtualPeers = Map.copyOf(virtualPeers);
            this.jointMode = jointMode;
            this.lineEvents = List.copyOf(lineEvents);
            this.keyLog = keyLog == null ? "" : keyLog;
        }

        public long step() {
            return step;
        }

        @Override
        public InterlockingProject station() {
            return station;
        }

        @Override
        public Map<String, Value> inputs() {
            return inputs;
        }

        @Override
        public Map<String, Value> memory() {
            return memory;
        }

        @Override
        public Map<ChannelKey, Value> externalMocks() {
            return externalMocks;
        }

        @Override
        public Map<String, Value> externalInputs() {
            return externalInputs;
        }

        @Override
        public Map<UUID, UUID> virtualPeers() {
            return virtualPeers;
        }

        @Override
        public boolean jointMode() {
            return jointMode;
        }

        public List<String> lineEvents() {
            return lineEvents;
        }

        public String keyLog() {
            return keyLog;
        }

        public UUID virtualPeer(UUID id) {
            return virtualPeers.get(id);
        }

        public String request(InterlockingProject.Page page) {
            return requests.get(page);
        }

        public long remainingTicks(InterlockingProject.Page page) {
            var wait = pending.get(page.id());
            return wait == null ? 0 : Math.max(0, wait.due() + 1 - step);
        }

        public Value current(InterlockingProject p, InterlockingProject.Page page) {
            return new Frame(p, this).lookup(page.owner(), page.owner(), page.member());
        }

        public Preview preview(InterlockingProject p, String page, LogicGraph graph) {
            var frame = new Frame(p, this);
            frame.visible = page;
            frame.draft = graph;
            return frame.evaluate(InterlockingProject.Page.parse(page));
        }

        public DepartureDisplay.Selection departure(InterlockingProject p, String signal) {
            return new Frame(p, this).departure(signal);
        }

        public Map<String, Value> attributes(InterlockingProject p, String owner) {
            var values = new LinkedHashMap<String, Value>();
            var frame = new Frame(p, this);
            for (var m : p.fields(owner))
                if (m.type() == Op.RESULT && !m.hidden())
                    values.put(m.name() + "  " + m.id(), frame.lookup(owner, owner, m.key()));
            return values;
        }

        public Value read(InterlockingProject p, Node n) {
            return new Frame(p, this).read(n.target, n, n.port);
        }

        Map<String, Integer> lights(
                InterlockingProject p, cn.kycraft.kuayue.interlocking.plan.Td5Layout panel) {
            var result = new HashMap<String, Integer>();
            var frame = new Frame(p, this);
            for (var id : panel.elements().keySet()) {
                if (!p.edits.graphs.containsKey(id + "/点亮")
                        && !p.edits.graphs.containsKey(id + "/红光")
                        && !p.edits.graphs.containsKey(id + "/白光")) continue;
                Value redVal = frame.lookup(id, id, RailwayPorts.RED_BAND);
                boolean red =
                        redVal == Value.ON
                                || (redVal == Value.UNKNOWN
                                        && p.edits.graphs.containsKey(id + "/红光"));
                if (red
                        || frame.lookup(id, id, RailwayPorts.WHITE_BAND) == Value.ON
                        || frame.lookup(id, id, RailwayPorts.LIT_LAMP) == Value.ON)
                    result.put(
                            id,
                            (red ? 3 : 1)
                                    + (frame.lookup(id, id, RailwayPorts.FLASH_LAMP) == Value.ON
                                            ? 1
                                            : 0));
            }
            return result;
        }
    }

    private final StateView liveView =
            new StateView() {
                @Override
                public InterlockingProject station() {
                    return station;
                }

                @Override
                public Map<String, Value> inputs() {
                    return inputs;
                }

                @Override
                public Map<String, Value> memory() {
                    return memory;
                }

                @Override
                public Map<ChannelKey, Value> externalMocks() {
                    return externalMocks;
                }

                @Override
                public Map<String, Value> externalInputs() {
                    return externalInputs;
                }

                @Override
                public Map<UUID, UUID> virtualPeers() {
                    return virtualPeers;
                }

                @Override
                public boolean jointMode() {
                    return jointMode;
                }
            };

    public Snapshot snapshot() {
        return publishedSnapshot;
    }

    private volatile boolean failed;
    private boolean simulateAxles;

    boolean failed() { return failed; }

    // Keep the simulated relay, field and timer state across edits. Only the line wiring is
    // derived from the old project. A bare graph trial has no simulated field.
    void useProgram(InterlockingProject compiled) {
        if (station == null || station == compiled) return;
        station = compiled;
        wiring = null;
        circuits = List.of();
    }

    void failStep() {
        failed = true;
    }

    void rebind(InterlockingProject restored) {
        // A rejected edit restored equivalent source. Keep motor travel, timers and pending keys.
        station = restored;
        publishIfReady();
    }

    void prepareAxles() {
        simulateAxles = true;
        for (var channel : axleChannels()) counters(channel);
        publishIfReady();
    }

    void editCounter(ChannelKey ch, java.util.function.Consumer<TrialCounters> action) {
        var pair = mockCounters.get(ch);
        if (pair == null) return;
        action.accept(pair);
        publishIfReady();
    }

    private void publishSnapshot() {
        var views = new HashMap<ChannelKey, TrialCounters.View>();
        mockCounters.forEach((channel,pair) -> views.put(channel, pair.view(channel, step)));
        publishedSnapshot =
                new Snapshot(
                        step,
                        station,
                        inputs,
                        memory,
                        externalMocks,
                        externalInputs,
                        pending,
                        requests,
                        virtualPeers,
                        jointMode,
                        lineEvents,
                        keyLog, views);
    }

    private void publishIfReady() {
        if (!failed && suppressPublish == 0) publishSnapshot();
    }

    List<String> lineEvents() {
        return publishedSnapshot.lineEvents();
    }

    UUID virtualPeer(UUID id) {
        return publishedSnapshot.virtualPeer(id);
    }

    private ChannelKey axlePort(UUID terminal) {
        return axleChannels().stream()
                .filter(c -> c.local() != null && c.local().terminalId().equals(terminal))
                .findFirst()
                .orElse(null);
    }

    // Trial leads exist only inside this workspace. Never touch the survey or the installed slots.
    void connectTrial(UUID local, UUID other) {
        suppressPublish++;
        try {
            if (other == null) {
                other = virtual.peer(local);
                if (other == null) return;
                virtual.unpair(local);
                unplugged.add(local);
                unplugged.add(other);
                virtualPeers.remove(local);
                virtualPeers.remove(other);
            } else {
                var ports = new HashMap<UUID, StationDesign.Profile>();
                collectPorts(ports);
                if (!ports.containsKey(local)
                        || !ports.containsKey(other)
                        || !OutsideLines.compatible(ports.get(local), ports.get(other)))
                    throw new IllegalArgumentException("试算端子不相容");
                virtual.pair(local, other);
                virtualPeers.put(local, other);
                virtualPeers.put(other, local);
            }
            for (var id : List.of(local, other)) {
                var channel = axlePort(id);
                if (channel != null) mockCounters.remove(channel);
                externalMocks
                        .keySet()
                        .removeIf(ch -> ch.local() != null && ch.local().terminalId().equals(id));
            }
            clearExternalInputs();
            if (simulateAxles) prepareAxles();
        } finally {
            suppressPublish--;
            publishIfReady();
        }
    }

    TrialCounters counters(ChannelKey channel) {
        var peer = virtualPeers.get(channel.local().terminalId());
        var existing = mockCounters.get(channel);
        if (existing != null) return existing;
        var ports = new HashMap<UUID, StationDesign.Profile>();
        collectPorts(ports);
        boolean dual = ports.getOrDefault(channel.local().terminalId(), StationDesign.Profile.EMPTY)
                .automaticRequest();
        if (peer == null) return mockCounters.computeIfAbsent(channel,
                c -> new TrialCounters(c, UUID.randomUUID(), dual));
        var opposite = axlePort(peer);
        if (opposite == null) return null;
        var counter = mockCounters.computeIfAbsent(channel, c -> new TrialCounters(c, peer, dual));
        mockCounters.put(opposite, counter);
        return counter;
    }

    void leaveTrial() {
        simulateAxles = false;
        suppressPublish++;
        try {
            clearExternalInputs();
            clearExternalMocks();
            clearAxleReadings();
            mockCounters.clear();
            virtualPeers.clear();
            virtual = new RelayExchange();
            lineEvents = List.of();
        } finally {
            suppressPublish--;
            publishIfReady();
        }
    }

    // Only identify a peer drawn on this test bench. Never infer or persist a remote station.
    static String terminalLabel(InterlockingProject p, UUID terminal) {
        for (var end : p.station.ends.values()) {
            var t = p.station.terminal(end.gate());
            if (t != null && t.id().equals(terminal))
                return p.name(end.area()) + " " + p.name(end.gate());
        }
        return terminal.toString().substring(0, 8);
    }

    private void sampleTrial(InterlockingProject p) {
        if (!inJointStep && !virtual.paired()) loopbackLinePorts(p);
        var nextLineEvents = new ArrayList<String>();
        if (virtual.paired()) {
            var before = virtual.snapshot().values();
            var snapshot = virtual.transferTrials(List.of(this));
            for (var e : snapshot.values().entrySet()) {
                var port = e.getKey().local();
                if (port == null
                        || virtual.peer(port.terminalId()) == null
                        || before.get(e.getKey()) == e.getValue()) continue;
                int writers = snapshot.contributions().getOrDefault(e.getKey(), List.of()).size();
                nextLineEvents.add(
                        terminalLabel(p, port.terminalId())
                                + " "
                                + port.port()
                                + " · "
                                + writers
                                + " 路写入 · 接收 "
                                + e.getValue().label);
            }
        }
        lineEvents = nextLineEvents.isEmpty() ? List.of() : List.copyOf(nextLineEvents);
        if (mockCounters.isEmpty()) return;
        var commands = new HashMap<TrialCounters, Integer>();
        for (var e : p.edits.externalBindings.entrySet()) {
            var ch = e.getValue().channel();
            var counters = mockCounters.get(ch);
            if (counters == null || !e.getKey().endsWith("#axleHealthy")) continue;
            String owner = InterlockingProject.Page.parse(e.getKey()).owner();
            if (memory.get(owner + "/@RST_CMD") == Value.ON)
                commands.merge(counters, 1 << counters.end(ch), (a, b) -> a | b);
        }
        var sampled = new HashMap<TrialCounters, RelayExchange.AxleState>();
        mockCounters.forEach(
                (ch, pair) ->
                        deliverAxle(
                                ch,
                                sampled.computeIfAbsent(
                                        pair, c -> c.sample(step, commands.getOrDefault(c, 0)))));
    }

    public static final int TICKS_PER_SECOND = 20;

    // Keyed by the instance's page, even when instances use the same template.
    // A virtual clock supplies sample time to the same transition kernel used in the world.

    private final Map<String, LogicExecution.Pending> pending = new ConcurrentHashMap<>();

    public long remainingTicks(InterlockingProject.Page page) {
        return publishedSnapshot.remainingTicks(page);
    }

    public static String seconds(long ticks) {
        return java.math.BigDecimal.valueOf(ticks)
                .divide(java.math.BigDecimal.valueOf(TICKS_PER_SECOND))
                .stripTrailingZeros()
                .toPlainString();
    }

    static int delayTicks(String seconds) {
        try {
            int ticks =
                    new java.math.BigDecimal(seconds)
                            .multiply(java.math.BigDecimal.valueOf(TICKS_PER_SECOND))
                            .intValueExact();
            if (ticks >= 0) return ticks;
        } catch (ArithmeticException | NumberFormatException ignored) {
            // Report both malformed input and fractional ticks in the editor.
        }
        throw new IllegalArgumentException("延时请输入非负秒数，最小步长 0.05 秒");
    }

    private volatile InterlockingProject station;
    private final TrialField field = new TrialField();

    private record KeyEvent(String id, boolean down) {}

    private final Deque<KeyEvent> keys = new ConcurrentLinkedDeque<>();
    private final Set<String> held = new HashSet<>();
    private volatile String keyLog = "";

    // A click wholly between two ticks is still one press followed by a release.
    // Do not merge a paused sequence of start and end buttons into simultaneous inputs.
    void button(String id, boolean down) {
        keys.addLast(new KeyEvent(id, down));
    }

    String keyLog() {
        return publishedSnapshot.keyLog();
    }

    String queued() {
        var s = station;
        var e = keys.peekFirst();
        if (s == null || e == null) return "";
        return (e.down() ? "待按下 " : "待松开 ") + s.name(e.id());
    }

    TrialField.Wait waiting() {
        return station == null ? null : field.waiting(station, this);
    }

    boolean manual(String id) {
        return field.manual(id);
    }

    void follow(String id) {
        field.override(id, false);
    }

    private void clearKeys() {
        for (String id : held) observe(id, "按下", Value.OFF);
        held.clear();
        keys.clear();
        keyLog = "";
    }

    private volatile long step;
    private final Map<InterlockingProject.Page, String> requests = new ConcurrentHashMap<>();

    public DesignTrial() {}

    public DesignTrial(InterlockingProject p) {
        reset(p);
    }

    public long step() {
        return publishedSnapshot.step();
    }

    /** Raw graph tests may have no station. Editor sessions always supply the open document. */
    public void reset(InterlockingProject p) {
        station = p;
        reset();
    }

    boolean hasProject() {
        return station != null;
    }

    // A hot swap must still give the 64D line relays a sample without current.
    void checkContinuity(Map<UUID, UUID> verified, Set<UUID> changed) {
        for (var end : station.station.ends.values()) {
            var terminal = station.station.terminal(end.gate());
            if (terminal == null || station.station.profile(end.gate()).equipment()
                    != StationDesign.BlockEquipment.D64) continue;
            var id = terminal.id();
            var peer = verified.get(id);
            var last = peer == null ? lastTrialPeers.remove(id) : lastTrialPeers.put(id, peer);
            if (last != null && (unplugged.contains(id) || !last.equals(peer))) changed.add(id);
        }
        unplugged.clear();
    }

    void collectPorts(Map<UUID, StationDesign.Profile> ports) {
        if (station == null) return;
        for (var end : station.station.ends.values()) {
            var t = station.station.terminal(end.gate());
            var profile = station.station.profile(end.gate());
            if (t != null && profile.outside())
                ports.merge(t.id(), profile, (first, duplicate) -> StationDesign.Profile.EMPTY);
        }
    }

    public void mockExternal(ChannelKey channel, Value value) {
        Objects.requireNonNull(channel, "channel");
        if (value == null || value == Value.UNKNOWN) externalMocks.remove(channel);
        else externalMocks.put(channel, value);
        publishIfReady();
    }

    public void clearExternalMocks() {
        externalMocks.clear();
        publishIfReady();
    }

    public Map<ChannelKey, Value> externalMocks() {
        return publishedSnapshot.externalMocks();
    }

    public void clearExternalInputs() {
        externalInputs.clear();
        jointMode = false;
        publishIfReady();
    }

    public void setAxleReading(ChannelKey channel, RelayExchange.AxleReading reading) {
        Objects.requireNonNull(channel, "channel");
        if (reading == null) {
            localAxleReadings.remove(channel);
            return;
        }
        if (!channel.equals(reading.channel()) || !axleChannels().contains(channel))
            throw new IllegalArgumentException("试算读数须来自本端计轴柜");
        var old = localAxleReadings.get(channel);
        if (old != null
                && old.resetGen() == reading.resetGen()
                && (!old.healthy()
                        || old.inAxles() > reading.inAxles()
                        || old.outAxles() > reading.outAxles()))
            reading =
                    new RelayExchange.AxleReading(
                            channel,
                            reading.inAxles(),
                            reading.outAxles(),
                            reading.resetGen(),
                            false);
        localAxleReadings.put(channel, reading);
    }

    public void clearAxleReadings() {
        localAxleReadings.clear();
    }

    @Override
    public List<ChannelKey> axleChannels() {
        if (station == null || station.edits.externalBindings.isEmpty()) return List.of();
        var channels = new LinkedHashSet<ChannelKey>();
        for (var entry : station.edits.externalBindings.entrySet()) {
            var b = entry.getValue();
            if (!b.subscribe() && !b.publish() && entry.getKey().endsWith("#axleHealthy"))
                channels.add(b.channel());
        }
        return List.copyOf(channels);
    }

    @Override
    public List<RelayExchange.AxleReading> axleReadings() {
        return List.copyOf(localAxleReadings.values());
    }

    @Override
    public void deliverAxle(ChannelKey channel, RelayExchange.AxleState state) {
        jointMode = true;
        if (station == null) {
            publishIfReady();
            return;
        }
        for (var entry : station.edits.externalBindings.entrySet()) {
            var b = entry.getValue();
            if (b.subscribe() || b.publish() || !b.channel().equals(channel)) continue;
            if (entry.getKey().endsWith("#axleHealthy"))
                externalInputs.put(entry.getKey(), Value.of(state.healthy()));
            else if (entry.getKey().endsWith("#axleClear"))
                externalInputs.put(entry.getKey(), Value.of(state.clear()));
            else if (entry.getKey().endsWith("#axleOccupied"))
                externalInputs.put(
                        entry.getKey(), Value.of(state.healthy() && state.netAxles() > 0));
        }
        publishIfReady();
    }

    private LinePorts.Wiring wiring;
    private List<AutomaticBlock> circuits = List.of();

    private LinePorts.Wiring lineWiring() {
        if (wiring == null) {
            wiring = LinePorts.wiring(station, LinePorts.ownedTerminals(station));
            circuits = wiring.links().stream().map(AutomaticBlock::new).toList();
        }
        return wiring;
    }

    @Override
    public List<AutomaticBlock> circuits() {
        return circuits;
    }

    private void loopbackLinePorts(InterlockingProject p) {
        if (station == p && !lineWiring().links().isEmpty() && !lineTerminals().isEmpty())
            RelayExchange.loopback(this);
    }

    @Override
    public List<RelayExchange.LineTerminal> lineTerminals() {
        if (station == null) return List.of();
        var terminals = new ArrayList<RelayExchange.LineTerminal>();
        station.plan.signals.forEach((id, gate) -> {
            if (!gate.entry() || gate.terminal() == null || station.edits.blockCabinet) return;
            var dim = LinePorts.dimension(station, station.plan.devices.get(id).area());
            terminals.add(new RelayExchange.LineTerminal(
                    new RelayExchange.Cut(dim, gate.cutId()), gate.terminal().id(), station.station.profile(id)));
        });
        return terminals;
    }

    @Override
    public List<RelayExchange.ReadSlot> externalReads() {
        if (station == null) return List.of();
        var list = new ArrayList<RelayExchange.ReadSlot>();
        for (var entry : station.edits.externalBindings.entrySet()) {
            var binding = entry.getValue();
            if (!binding.subscribe()) continue;
            var pin = station.combinations.inputs.get(entry.getKey());
            if (pin == null) continue;
            list.add(
                    new RelayExchange.ReadSlot(
                            entry.getKey(),
                            binding.channel(),
                            pin.all(),
                            pin.initial(),
                            binding.requireLinked()));
        }
        for (var entry :
                LinePorts.repeaterReads(station, LinePorts.ownedTerminals(station)).entrySet()) {
            var ch = entry.getValue();
            list.add(
                    new RelayExchange.ReadSlot(
                            entry.getKey().id(), ch, false, false, true));
        }
        return list;
    }

    @Override
    public List<RelayExchange.WriteContribution> collectExternalWrites() {
        if (station == null) return List.of();
        var frame = new Frame(station, liveView);
        var list = new ArrayList<RelayExchange.WriteContribution>();
        for (var entry : station.edits.externalBindings.entrySet()) {
            var binding = entry.getValue();
            if (!binding.publish()) continue;
            var k = InterlockingProject.Page.parse(entry.getKey());
            if (!station.combinations.inputs.containsKey(entry.getKey())) continue;
            for (var source : station.combinations.drivers.getOrDefault(k, List.of())) {
                var out = frame.graph(source).output();
                int idx = out.bindings.indexOf(k.member());
                if (idx < 0 || out.sources.get(idx) == 0) continue;
                var val =
                        frame.graph(source)
                                .contribution(
                                        out.sources.get(idx),
                                        (n, state) -> frame.read(source.owner(), n, state));
                list.add(new RelayExchange.WriteContribution(binding.channel(), val));
            }
        }
        for (var lw : lineWiring().writes()) {
            var owner = lw.page().owner();
            var val = LinePorts.occupancy(lw.channel().local().port())
                            && frame.lookup(owner, owner, "接收有效") != Value.ON
                    ? Value.UNKNOWN : frame.lookup(owner, owner, lw.page().member());
            list.add(new RelayExchange.WriteContribution(lw.channel(), val));
        }
        return list;
    }

    @Override
    public void deliverExternal(String readId, Value value) {
        jointMode = true;
        externalInputs.put(readId, value == null ? Value.UNKNOWN : value);
        publishIfReady();
    }

    public void stepJoint() {
        if (station == null) return;
        inJointStep = true;
        try {
            advance(station, "", null);
        } finally {
            inJointStep = false;
        }
    }

    public void reset() {
        failed = false;
        suppressPublish++;
        try {
            field.reset();
            resetMemory();
            inputs.clear();
            leaveTrial();
            installed.clear();
            if (station != null) installField();
        } finally {
            suppressPublish--;
            publishIfReady();
        }
    }

    private void installField() {
        installed.retainAll(station.objects.keySet());
        for (var device : station.objects.values()) {
            String id = device.id();
            if (station.partWays.containsKey(id)) continue;
            switch (device.kind()) {
                case POINTS, TRACK, SIGNAL -> {
                    if (installed.add(id)) restoreDevice(station, id);
                }
                default -> {}
            }
        }
    }

    void retain(InterlockingProject replacement) {
        suppressPublish++;
        try {
            clearKeys();
            leaveTrial();
            field.retain(replacement);
            station = replacement;
            wiring = null;
            circuits = List.of();
            pending.clear();
            inputs.keySet()
                    .removeIf(
                            key ->
                                    !replacement.objects.containsKey(
                                            InterlockingProject.Page.parse(key).owner()));
            installField();
            memory.keySet()
                    .removeIf(
                            key -> {
                                var member =
                                        replacement.definition(InterlockingProject.Page.parse(key));
                                return member == null || !member.state();
                            });
        } finally {
            suppressPublish--;
            publishIfReady();
        }
    }

    public void resetMemory() {
        suppressPublish++;
        try {
            clearKeys();
            field.begin();
            wiring = null;
            circuits = List.of();
            memory.clear();
            lastTrialPeers.clear();
            unplugged.clear();
            pending.clear();
            requests.clear();
            clearExternalInputs();
            mockCounters.clear();
            step = 0;
        } finally {
            suppressPublish--;
            publishIfReady();
        }
    }

    private void feedback(String owner, Map<String, Boolean> values) {
        suppressPublish++;
        try {
            values.forEach((key, value) -> set(owner, key, Value.of(value)));
        } finally {
            suppressPublish--;
            publishIfReady();
        }
    }

    public void restoreDevice(InterlockingProject p, String owner) {
        suppressPublish++;
        try {
            for (String port : p.inputs(owner)) inputs.remove(owner + "/" + port);
            p.schema(owner)
                    .initialFeedback()
                    .forEach((key, value) -> observe(owner, key, Value.of(value)));
            field.restore(owner);
        } finally {
            suppressPublish--;
            publishIfReady();
        }
    }

    public void signal(InterlockingProject p, String owner, Collection<String> lamps) {
        feedback(owner, p.schema(owner).signalFeedback(lamps));
    }

    /** 试验台与现场使用同一规则，未知输入按异常落下处理。 */
    public void occupation(String owner, Value occupied) {
        suppressPublish++;
        try {
            boolean valid = occupied == Value.ON || occupied == Value.OFF;
            set(owner, "占用", Value.of(occupied != Value.OFF));
            set(owner, "空闲", Value.of(occupied == Value.OFF));
            set(owner, "接收有效", Value.of(valid));
            set(owner, "有效", Value.of(valid));
        } finally {
            suppressPublish--;
            publishIfReady();
        }
    }

    public enum Position {
        NORMAL,
        REVERSE,
        MOVING,
        LOST
    }

    public void position(String owner, Position value) {
        suppressPublish++;
        try {
            set(owner, "定位表示", Value.of(value == Position.NORMAL));
            set(owner, "反位表示", Value.of(value == Position.REVERSE));
            set(owner, "失表示", Value.of(value == Position.LOST));
            set(owner, "转换中", Value.of(value == Position.MOVING));
            set(owner, "静止", Value.of(value != Position.MOVING));
            set(owner, "反馈有效", Value.ON);
        } finally {
            suppressPublish--;
            publishIfReady();
        }
    }

    public void lock(String owner, Value locked) {
        suppressPublish++;
        try {
            set(owner, "锁闭表示", locked == Value.UNKNOWN ? Value.OFF : locked);
            set(owner, "解锁表示", Value.of(locked == Value.OFF));
            set(owner, "锁闭未知", Value.of(locked == Value.UNKNOWN));
        } finally {
            suppressPublish--;
            publishIfReady();
        }
    }

    /** One frame for the entire hover card, without committing any State. */
    public Map<String, Value> attributes(InterlockingProject p, String owner) {
        return publishedSnapshot.attributes(p, owner);
    }

    public Value get(String owner, String port) {
        return publishedSnapshot.get(owner, port);
    }

    public void set(String owner, String port, Value value) {
        if (InterlockingProject.observedPort(port) != null) return;
        if (station != null
                && (station.plan.signals.containsKey(owner)
                        || station.plan.arms.containsKey(owner))) field.override(owner, true);
        observe(owner, port, value);
    }

    void observe(String owner, String port, Value value) {
        String key = owner + "/" + port;
        if (value == Value.UNKNOWN) inputs.remove(key);
        else inputs.put(key, value);
        publishIfReady();
    }

    public Value read(InterlockingProject p, Node n) {
        return publishedSnapshot.read(p, n);
    }

    Map<String, Integer> lights(
            InterlockingProject p, cn.kycraft.kuayue.interlocking.plan.Td5Layout panel) {
        return publishedSnapshot.lights(p, panel);
    }

    public Value current(InterlockingProject p, InterlockingProject.Page page) {
        return publishedSnapshot.current(p, page);
    }

    public Preview preview(InterlockingProject p, String page, LogicGraph graph) {
        return publishedSnapshot.preview(p, page, graph);
    }

    public List<String> cycles(InterlockingProject p) {
        var frame = new Frame(p, publishedSnapshot);
        p.pages().forEach(frame::evaluate);
        frame.allCircuits();
        return List.copyOf(frame.issues);
    }

    public record CircuitSample(Map<String, Value> levels, Map<Integer, Value> digital) {}

    public CircuitSample sample(InterlockingProject p, String owner, String circuit) {
        return sample(p, owner, circuit, publishedSnapshot);
    }

    CircuitSample sample(InterlockingProject p, String owner, String circuit, Snapshot snapshot) {
        var frame = new Frame(p, snapshot);
        var levels = new LinkedHashMap<String, Value>();
        for (String point : p.bus.taps(owner).keySet())
            if (point.startsWith("%" + circuit + ":"))
                levels.put(point, frame.lookup(owner, owner, point));
        var nodes = new HashMap<Integer, Value>();
        for (var n : p.bus.board(owner).circuits.get(circuit).logic.nodes)
            nodes.put(n.id, frame.digital(new CircuitNetwork.Source(owner, circuit, n.id)));
        return new CircuitSample(levels, nodes);
    }

    public Map<String, Value> levels(InterlockingProject p, String owner) {
        var frame = new Frame(p, publishedSnapshot);
        var levels = new LinkedHashMap<String, Value>();
        for (String point : p.bus.taps(owner).keySet())
            levels.put(point, frame.lookup(owner, owner, point));
        return levels;
    }

    public record Step(
            List<String> actions,
            List<String> conflicts,
            Map<String, Map<String, String>> trackCodes,
            List<String> changedRequests,
            Map<String, OutputTypes.Command> outputs) {}

    // Count the first qualifying sample as one tick. An interrupted request
    // cannot borrow elapsed time from a previous one, including a HOLD conflict.
    private Value transition(
            InterlockingProject p,
            InterlockingProject.Page page,
            String pageId,
            Node out,
            Value old,
            Value set,
            Value reset,
            Map<String, LogicExecution.Pending> next) {
        var m = p.definition(page);
        var kind =
                m == null
                        ? (out.setDelayTicks > 0 || out.resetDelayTicks > 0
                                ? RelayKind.DELAY_COIL
                                : RelayKind.NEUTRAL_COIL)
                        : m.relayKind(p.combinations.templateCode(page.owner()), out);
        var result =
                LogicExecution.transition(
                        step,
                        old,
                        set,
                        reset,
                        out.conflict,
                        kind,
                        out.setDelayTicks,
                        out.resetDelayTicks,
                        pending.get(pageId));
        if (result.pending() != null) next.put(pageId, result.pending());
        return result.value();
    }

    public Step advance(InterlockingProject p, String page, LogicGraph graph) {
        if (failed) throw new IllegalStateException("请重置试算");
        suppressPublish++;
        try {
            sampleTrial(p);
            var frame = new Frame(p, liveView);
            frame.visible = page;
            frame.draft = graph;
            var event = keys.pollFirst();
            keyLog = "";
            if (event != null && p.panelElements.containsKey(event.id())) {
                if (event.down()) held.add(event.id());
                else held.remove(event.id());
                observe(event.id(), "按下", Value.of(event.down()));
                frame.button = event.id();
            }
            boolean simulate = station == p && p.edits.draft == null;
            field.begin();
            var changes = new HashMap<String, Value>();
            var nextPending = new HashMap<String, LogicExecution.Pending>();
            var actions = new ArrayList<String>();
            var changed = new ArrayList<String>();
            var previous = new HashMap<>(requests);
            requests.clear();
            var trackCodes = new LinkedHashMap<String, Map<String, String>>();
            var outputs = new LinkedHashMap<String, OutputTypes.Command>();
            var pages = p.pages();
            for (int pi = 0, ps = pages.size(); pi < ps; pi++) {
                var k = pages.get(pi);
                String kid = frame.pageId(k);
                var m = frame.definition(k);
                if (m != null
                        && (m.type() == Op.BIND || m.type() == Op.RESULT)
                        && !kid.equals(page)) {
                    continue;
                }
                var g = frame.graph(k);
                var out = g.output();
                if (out.op == Op.STATE) {
                    Value old = frame.state(k);
                    String sc = frame.scope(k);
                    var memo = new HashMap<Integer, Value>(g.nodes.size() * 2 + 1);
                    java.util.function.BiFunction<Node, String, Value> reader =
                            (n, port) -> frame.read(sc, n, port);
                    // Matches original preview.values().getOrDefault(0, Value.OFF): LogicGraph.value(0)
                    // returns UNKNOWN without inserting key 0 into memo, so unplugged STATE pins are OFF.
                    int setSrc = out.sources.get(0);
                    int rstSrc = out.sources.get(1);
                    Value set = setSrc == 0 ? Value.OFF : g.evalNode(setSrc, reader, memo);
                    Value reset = rstSrc == 0 ? Value.OFF : g.evalNode(rstSrc, reader, memo);
                    changes.put(kid, transition(p, k, kid, out, old, set, reset, nextPending));
                    continue;
                }
                var preview = frame.evaluate(k);
                if (simulate && k.member().equals("output")) {
                    if (out.op == Op.POINTS && p.plan.arms.containsKey(k.owner()))
                        field.points(k.owner(), out, preview);
                    if (out.op == Op.LAMP && p.plan.signals.containsKey(k.owner()))
                        field.light(k.owner(), preview, frame.departure(k.owner()).selected());
                }
                if (out.op == Op.OUTPUT)
                    outputs.put(k.owner(), OutputTypes.of(out).command(p.schema(k.owner()), preview.outputFields()));
                if (out.op == Op.CODE) {
                    var codes = OutputTypes.of(out).command(p.schema(k.owner()), preview.carrierCodes()).fields();
                    for (var track : p.codeRecipients(k.owner())) trackCodes.put(track, codes);
                }
                if (out.op != Op.RESULT && out.op != Op.BIND) {
                    String result = preview.results().get(out.id);
                    if (result == null || result.isBlank() || result.equals("无请求")) continue;
                    requests.put(k, result);
                    var action = p.name(k.owner()) + " " + result;
                    actions.add(action);
                    if (!result.equals(previous.remove(k))) changed.add(action);
                }
            }
            for (var k : previous.keySet())
                if (p.objects.containsKey(k.owner())) changed.add(p.name(k.owner()) + " 无请求");
            frame.allCircuits();
            pending.keySet().retainAll(nextPending.keySet());
            pending.putAll(nextPending);
            memory.putAll(changes);
            if (simulate) field.advance(p, this);
            field.publish();
            if (event != null && event.down() && !frame.button.isEmpty())
                keyLog = p.name(event.id()) + (frame.readButton ? " 已采到" : " 未被逻辑读取");
            step++;
            return new Step(
                    List.copyOf(actions),
                    List.copyOf(frame.issues),
                    Map.copyOf(trackCodes),
                    List.copyOf(changed), Map.copyOf(outputs));
        } catch (RuntimeException | Error failure) {
            // Do not expose partly sampled inputs or continue from partially advanced devices.
            failed = true;
            throw failure;
        } finally {
            suppressPublish--;
            publishIfReady();
        }
    }

    /** One evaluation snapshot. A state read never enters the graph that writes that state. */
    DepartureDisplay.Selection departure(InterlockingProject p, String signal) {
        return publishedSnapshot.departure(p, signal);
    }

    private static final class Frame {
        private DepartureDisplay.Selection departure(String signal) {
            return project.departure(signal)
                    .select(page -> lookup(signal, signal, page.member()) == Value.ON);
        }

        final InterlockingProject project;
        final StateView state;
        final Map<InterlockingProject.Page, Value> pins = new HashMap<>(512);
        final Map<InterlockingProject.Page, Preview> cache = new HashMap<>(256);
        final Map<InterlockingProject.Page, Value> resultCache = new HashMap<>(512);
        final Map<InterlockingProject.Page, LogicGraph> graphCache = new HashMap<>(512);
        final Map<InterlockingProject.Page, String> scopeCache = new HashMap<>(512);
        final Map<InterlockingProject.Page, InterlockingProject.Member> defCache = new HashMap<>(512);
        final Map<InterlockingProject.Page, String> idCache = new HashMap<>(512);
        final Set<InterlockingProject.Page> stack = new LinkedHashSet<>(), cyclic = new HashSet<>();
        final Set<String> issues = new LinkedHashSet<>();
        String visible = "", button = "";
        boolean readButton;
        LogicGraph draft;

        Frame(InterlockingProject p, StateView state) {
            this.project = p;
            this.state = state;
        }

        String pageId(InterlockingProject.Page k) {
            String id = idCache.get(k);
            if (id == null) {
                id = k.id();
                idCache.put(k, id);
            }
            return id;
        }

        InterlockingProject.Member definition(InterlockingProject.Page k) {
            if (defCache.containsKey(k)) return defCache.get(k);
            var m = project.definition(k);
            defCache.put(k, m);
            return m;
        }

        String scope(InterlockingProject.Page k) {
            String s = scopeCache.get(k);
            if (s == null) {
                s = project.combinations.scope(k);
                scopeCache.put(k, s);
            }
            return s;
        }

        LogicGraph graph(InterlockingProject.Page k) {
            if (visible != null && !visible.isEmpty() && pageId(k).equals(visible)) return draft;
            var g = graphCache.get(k);
            if (g == null) {
                g = project.graph(k);
                graphCache.put(k, g);
            }
            return g;
        }

        Value state(InterlockingProject.Page k) {
            return state.memory().getOrDefault(pageId(k), Value.of(graph(k).output().initial));
        }

        String describe(InterlockingProject.Page k) {
            return project.name(k.owner()) + " · " + project.portName(k.owner(), k.member());
        }

        boolean enter(InterlockingProject.Page k) {
            if (stack.add(k)) return true;
            var path = stack.stream().dropWhile(a -> !a.equals(k)).toList();
            cyclic.addAll(path);
            issues.add(
                    "循环引用 "
                            + String.join(" → ", path.stream().map(this::describe).toList())
                            + " → "
                            + describe(k));
            return false;
        }

        Preview evaluate(InterlockingProject.Page k) {
            var cached = cache.get(k);
            if (cached != null) return cached;
            if (!enter(k)) return new Preview(Map.of(), Map.of());
            var g = graph(k);
            var result = g.preview((n, port) -> read(scope(k), n, port));
            var out = g.output();
            if (out.op == Op.LAMP) {
                // Keep the requested aspect for inspection even if the fitted lenses cannot display
                // it.
                var code = result.results().get(out.id);
                if (code != null) {
                    var modes = OutputTypes.of(out).command(project.schema(k.owner()), Map.of("", code)).fields();
                    result =
                            new Preview(
                                    result.values(),
                                    result.results(),
                                    Map.of(),
                                    modes);
                }
            }
            stack.remove(k);
            if (cyclic.contains(k)) result = new Preview(Map.of(), Map.of(g.output().id, "循环引用"));
            cache.put(k, result);
            return result;
        }

        final Map<CircuitNetwork.Source, Value> digital = new HashMap<>();

        void allCircuits() {
            for (String owner : project.bus.boards.keySet())
                for (String port : project.bus.taps(owner).keySet()) lookup(owner, owner, port);
        }

        Value digital(CircuitNetwork.Source s) {
            if (digital.containsKey(s)) return digital.get(s);
            var node = new InterlockingProject.Page(s.owner(), s.circuit() + " #" + s.node());
            if (!enter(node)) return Value.UNKNOWN;
            var g = project.bus.board(s.owner()).circuits.get(s.circuit()).logic;
            var v =
                    g.contribution(
                            s.node(),
                            (n, port) ->
                                    readTarget(
                                            s.owner(),
                                            n,
                                            project.combinations.mapped(s.owner(), n.target, port),
                                            project.bus.target(s.owner(), n.target)));
            stack.remove(node);
            if (cyclic.contains(node)) v = Value.UNKNOWN;
            digital.put(s, v);
            return v;
        }

        Value lookup(String owner, String target, String port) {
            if (!project.readable(owner, target, port)) return Value.UNKNOWN;
            var k = new InterlockingProject.Page(target, port);
            if (port.equals("按下") && target.equals(button)) readButton = true;
            int lens = RouteIndicator.feedbackIndex(port);
            if (lens >= 0) {
                if (state.inputs().containsKey(k.id())) return state.get(target, port);
                if (pins.containsKey(k)) return pins.get(k);
                if (!enter(k)) return Value.UNKNOWN;
                var display = project.departure(target);
                int mask = RouteIndicator.lit(display.directions(), departure(target).selected());
                stack.remove(k);
                var value =
                        cyclic.contains(k) ? Value.UNKNOWN : Value.of((mask & (1 << lens)) != 0);
                pins.put(k, value);
                return value;
            }
            if (CircuitBoard.isTap(port)) {
                if (pins.containsKey(k)) return pins.get(k);
                if (!enter(k)) return Value.UNKNOWN;
                var v = project.bus.network.solve(k, this::digital, pins);
                stack.remove(k);
                if (cyclic.contains(k)) pins.put(k, v = Value.UNKNOWN);
                return v;
            }
            var m = definition(k);
            String kid = pageId(k);
            var pin = project.combinations.inputs.get(kid);
            var ext = project.edits.externalBindings.get(kid);
            if (pin != null && ext != null && !ext.subscribe() && !ext.publish()) {
                if (state.jointMode() && state.externalInputs().containsKey(kid))
                    return state.externalInputs().get(kid);
                return ext.requireLinked() ? Value.UNKNOWN : Value.of(pin.initial());
            }
            if (pin != null && ext != null && ext.subscribe()) {
                var ch = ext.channel();
                boolean lineOrUnpaired =
                        (ch.local() != null && ch.local().port().isLineSide())
                                || (!state.virtualPeers().isEmpty()
                                        && ch.local() != null
                                        && !state.virtualPeers().containsKey(ch.local().terminalId()));
                if (lineOrUnpaired
                        && state.externalMocks().containsKey(ch)
                        && state.externalInputs().getOrDefault(kid, Value.UNKNOWN) == Value.UNKNOWN)
                    return state.externalMocks().get(ch);
                if (state.jointMode() && state.externalInputs().containsKey(kid))
                    return state.externalInputs().getOrDefault(
                            kid, ext.requireLinked() ? Value.UNKNOWN : Value.of(pin.initial()));
                if (state.externalMocks().containsKey(ch)) return state.externalMocks().get(ch);
                return ext.requireLinked() ? Value.UNKNOWN : Value.of(pin.initial());
            }
            if (pin != null) {
                if (pins.containsKey(k)) return pins.get(k);
                if (!enter(k)) return Value.UNKNOWN;
                var drivers = project.combinations.drivers.getOrDefault(k, List.of());
                var values = new ArrayList<Value>(drivers.size());
                for (int di = 0, ds = drivers.size(); di < ds; di++) {
                    var source = drivers.get(di);
                    var g = graph(source);
                    var out = g.output();
                    var i = out.bindings.indexOf(port);
                    if (i < 0 || out.sources.get(i) == 0) continue;
                    values.add(
                            g.contribution(
                                    out.sources.get(i),
                                    (n, s2) -> read(source.owner(), n, s2)));
                }
                var result =
                        values.isEmpty()
                                ? state.inputs().getOrDefault(kid, Value.of(pin.initial()))
                                : pin.all() ? and(values) : or(values);
                stack.remove(k);
                if (cyclic.contains(k)) result = Value.UNKNOWN;
                pins.put(k, result);
                return result;
            }
            if (m == null
                    && project.objects.get(target).kind()
                            == cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind
                                    .SIGNAL_SECTION) {
                var values =
                        project.members(target).stream()
                                .map(
                                        track ->
                                                project.objects.containsKey(track)
                                                        ? state.get(track, port)
                                                        : Value.UNKNOWN)
                                .toList();
                return switch (port) {
                    case "空闲", "有效", "接收有效", "解锁" -> and(values);
                    default -> or(values);
                };
            }
            if (m == null
                    && project.plan.external.contains(target)
                    && LinePorts.DIR_FEEDBACK.equals(port)) {
                if (state.externalInputs().containsKey(k.id())) return state.externalInputs().get(k.id());
                var ch = LinePorts.repeaterChannel(project, k);
                if (ch != null && state.externalMocks().containsKey(ch))
                    return state.externalMocks().get(ch);
                return state.inputs().getOrDefault(k.id(), Value.UNKNOWN);
            }
            if (m == null
                    && project.plan.external.contains(target)
                    && LinePorts.ASP_FEEDBACK.contains(port)) {
                var live = state.externalInputs().getOrDefault(k.id(), Value.UNKNOWN);
                if (live != Value.UNKNOWN) return live;
                var ch = LinePorts.repeaterChannel(project, k);
                if (ch != null && state.externalMocks().containsKey(ch))
                    return state.externalMocks().get(ch);
                if (state.jointMode()) return Value.UNKNOWN;
            }
            if (m == null || project.combinations.placeholder(k)) return state.get(target, port);
            if (m.state()) return state(k);
            Value cachedResult = resultCache.get(k);
            if (cachedResult != null) return cachedResult;
            if (!enter(k)) return Value.UNKNOWN;
            var g = graph(k);
            String sc = scope(k);
            int outId = g.output().id;
            Value outVal =
                    g.evalNode(outId, (n, p2) -> read(sc, n, p2), new HashMap<>(g.nodes.size() * 2 + 1));
            stack.remove(k);
            if (cyclic.contains(k)) outVal = Value.UNKNOWN;
            resultCache.put(k, outVal);
            return outVal;
        }

        private Value read(String owner, Node n, String state) {
            return readTarget(owner, n, state, n.target);
        }

        private Value readTarget(String owner, Node n, String state, String target) {
            if (!project.objects.containsKey(target)) return Value.UNKNOWN;
            if (!project.grouped(n, state)) return lookup(owner, target, state);
            boolean all = n.combine.equals("全部") || n.combine.isEmpty() && state.equals("空闲");
            var values = new ArrayList<Value>();
            String way = project.partWays.getOrDefault(target, target);
            for (var member : project.scope(target, n.range)) {
                if (n.range.equals("仍持有的区段")) {
                    Value held = this.state.get(key("part/" + way + "/" + member), "持有");
                    if (held == Value.UNKNOWN) return Value.UNKNOWN;
                    if (held == Value.OFF) continue;
                }
                var conditions = new ArrayList<Value>();
                conditions.add(lookup(owner, member, state));
                for (String other : n.also) conditions.add(lookup(owner, member, other));
                values.add(and(conditions));
            }
            return all ? and(values) : or(values);
        }
    }
}
