package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.design.LogicGraph.Op;
import cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;

import java.util.*;

/**
 * Pure three-phase cross-project channel exchange shared by {@link RelayWorld} and {@link
 * DesignTrial}. Contains no Minecraft level dependencies.
 *
 * <p>Each transfer collects all active writers into a single snapshot before aggregating and
 * delivering to readers, eliminating participant iteration-order bias. When a channel has zero
 * active writers, {@code requireLinked} reads receive {@link Value#UNKNOWN}; otherwise they fall
 * back to {@code initial}.
 */
public final class RelayExchange {
    public record ReadSlot(
            String id, ChannelKey channel, boolean all, boolean initial, boolean requireLinked) {
        public ReadSlot {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(channel, "channel");
        }
    }

    public record WriteContribution(ChannelKey channel, Value value) {
        public WriteContribution {
            Objects.requireNonNull(channel, "channel");
            Objects.requireNonNull(value, "value");
        }
    }

    public record AxleReading(
            ChannelKey channel, long inAxles, long outAxles, int resetGen, boolean healthy) {
        public AxleReading {
            Objects.requireNonNull(channel, "channel");
        }
    }

    public record AxleState(long netAxles, int resetGen, boolean clear, boolean healthy) {}

    public record Cut(String dimension, UUID position) {}

    /** Live station-side contacts. A CBI cabinet drives its own momentary FAJ. */
    public record LineTerminal(Cut cut, UUID terminal, StationDesign.Profile profile, boolean requiresFaj) {
        LineTerminal(Cut cut, UUID terminal, StationDesign.Profile profile) {
            this(cut, terminal, profile, false);
        }

        public LineTerminal {
            profile = Objects.requireNonNullElse(profile, StationDesign.Profile.EMPTY);
        }

        public static List<LineTerminal> collect(String dimension, Collection<? extends FieldIndex.Site> sites,
                                                 boolean requiresFaj) {
            var terminals = new ArrayList<LineTerminal>();
            for (var site : sites) {
                var gate = site.gate();
                if (gate != null && gate.entry() && gate.terminal() != null)
                    terminals.add(new LineTerminal(new Cut(dimension, gate.cutId()), gate.terminal().id(), site.profile(), requiresFaj));
            }
            return List.copyOf(terminals);
        }
    }

    public interface Endpoint {
        List<ReadSlot> externalReads();

        List<WriteContribution> collectExternalWrites();

        void deliverExternal(String readId, Value value);

        /** Report local station terminals at their measured cuts, only for this exchange. */
        default List<LineTerminal> lineTerminals() {
            return List.of();
        }

        default List<ChannelKey> axleChannels() {
            return List.of();
        }

        default List<AxleReading> axleReadings() {
            return List.of();
        }

        default void deliverAxle(ChannelKey channel, AxleState state) {}
    }

    public record Snapshot(
            Map<ChannelKey, List<Value>> contributions,
            Map<ChannelKey, Value> values,
            List<String> log) {}

    // Valid only for this trial session or this physical transfer. Never encoded.
    private final Map<UUID, UUID> links = new HashMap<>();

    public void pair(UUID a, UUID b) {
        if (a == null || b == null || a.equals(b) || links.containsKey(a) || links.containsKey(b))
            throw new IllegalArgumentException("站间端子必须一一对应");
        links.put(a, b);
        links.put(b, a);
    }

    UUID peer(UUID id) {
        return links.get(id);
    }

    void unpair(UUID id) {
        var other = links.remove(id);
        if (other != null) links.remove(other);
    }

    boolean paired() {
        return !links.isEmpty();
    }

    private static ChannelKey resolveCut(ChannelKey key, Map<Cut, UUID> cuts) {
        var port = key.local();
        if (port == null || !port.port().isLineSide()) return key;
        var terminal = cuts.get(new Cut(key.dimension(), port.terminalId()));
        return terminal == null ? key
                : ChannelKey.terminal(key.dimension(), terminal, port.port(), port.direction());
    }

    private static ChannelKey incoming(ChannelKey key, Map<UUID, UUID> links) {
        if (key.local() == null) return key;
        if (key.local().port().isLineSide()) return key.opposite(key.local().terminalId());
        var peer = links.get(key.local().terminalId());
        return peer == null ? null : key.opposite(peer);
    }

    private final LinkedHashSet<Endpoint> endpoints = new LinkedHashSet<>();
    private Map<ChannelKey, List<Value>> lastContributions = Map.of();
    private Map<ChannelKey, Value> lastValues = Map.of();
    private final Map<String, Value> previousDelivered = new HashMap<>();
    private final List<String> log = new ArrayList<>();

    public void register(Endpoint endpoint) {
        endpoints.add(Objects.requireNonNull(endpoint, "endpoint"));
    }

    public void unregister(Endpoint endpoint) {
        endpoints.remove(endpoint);
    }

    public Collection<Endpoint> endpoints() {
        return Collections.unmodifiableSet(endpoints);
    }

    void beginFieldCycle() {
        endpoints.clear();
        links.clear();
    }

    /** Deliver the same sampled values, without constructing trial diagnostics. */
    void deliverField() {
        try {
            transfer(endpoints, false, links, false, false);
        } finally {
            beginFieldCycle();
        }
    }

    public Snapshot snapshot() {
        return new Snapshot(lastContributions, lastValues, List.copyOf(log));
    }

    /** Executes Phase 1 (Collect) and Phase 2 (Aggregate & Publish) over registered endpoints. */
    public Snapshot transfer() {
        return transfer(endpoints, true, links);
    }

    /** Stateless two-phase transfer for callers managing their own active endpoint list. */
    public static Snapshot transfer(Collection<? extends Endpoint> active) {
        var exchange = new RelayExchange();
        return exchange.transfer(active, false, Map.of());
    }

    /**
     * Convenience driver for multi-station joint editor trials: collects writes, delivers
     * aggregated channel inputs, then steps every trial with the same pre-step snapshot.
     */
    public Snapshot stepTrials(List<DesignTrial> trials) {
        var active = trials.stream().filter(DesignTrial::hasProject).distinct().toList();
        var snap = transferTrials(active);
        for (var trial : active) trial.stepJoint();
        return snap;
    }

    Snapshot transferTrials(List<DesignTrial> active) {
        var ports = new HashMap<UUID, StationDesign.Profile>();
        for (var trial : active) trial.collectPorts(ports);
        var verified = new HashMap<UUID, UUID>();
        links.forEach(
                (id, other) -> {
                    var a = ports.get(id);
                    var b = ports.get(other);
                    if (a != null && b != null && OutsideLines.compatible(a, b))
                        verified.put(id, other);
                });
        var changed = new HashSet<UUID>();
        for (var trial : active) trial.checkContinuity(verified, changed);
        verified.entrySet().removeIf(e -> changed.contains(e.getKey()) || changed.contains(e.getValue()));
        return transfer(active, true, verified);
    }

    static void loopback(DesignTrial trial) {
        new RelayExchange().transfer(List.of(trial), false, Map.of(), true, false);
    }

    private Snapshot transfer(
            Collection<? extends Endpoint> active, boolean trackState, Map<UUID, UUID> links) {
        return transfer(active, trackState, links, false, true);
    }

    private Snapshot transfer(Collection<? extends Endpoint> active, boolean trackState,
                              Map<UUID, UUID> links, boolean localOnly, boolean capture) {
        // Resolve anonymous interval endpoints from current local station drawings. An
        // ambiguous cut does not join either station. POS/NEG and axle ports never use this map.
        var stations = new HashMap<Cut, LineTerminal>();
        var cuts = new HashMap<Cut, UUID>();
        var ambiguous = new HashSet<Cut>();
        for (var endpoint : active) {
            for (var assignment : endpoint.lineTerminals()) {
                var previous = stations.putIfAbsent(assignment.cut(), assignment);
                if (previous != null && (previous.profile().equipment().automatic()
                        || assignment.profile().equipment().automatic()))
                    ambiguous.add(assignment.cut());
                var old = cuts.putIfAbsent(assignment.cut(), assignment.terminal());
                if (old != null && !old.equals(assignment.terminal())) ambiguous.add(assignment.cut());
            }
        }
        ambiguous.forEach(cuts::remove);
        ambiguous.forEach(stations::remove);
        // Phase 1: Collect contributions from all active writers before mutating any reader.
        var writes = new LinkedHashMap<ChannelKey, List<Value>>();
        var axles = new LinkedHashMap<ChannelKey, List<AxleReading>>();
        for (var ep : active) {
            for (var w : ep.collectExternalWrites()) {
                var key = incoming(resolveCut(w.channel(), cuts), links);
                if (key != null) writes.computeIfAbsent(key, k -> new ArrayList<>()).add(w.value());
            }
            for (var reading : ep.axleReadings()) {
                axles.computeIfAbsent(reading.channel(), k -> new ArrayList<>()).add(reading);
            }
        }
        if (!ambiguous.isEmpty()) {
            // Co-managed interval wires may already carry a local terminal ID.
            // Removing the anonymous mapping alone would leave those wires live.
            for (var ep : active)
                for (var end : ep.lineTerminals())
                    if (ambiguous.contains(end.cut())) AutomaticBlock.invalidate(end, writes);
        }
        AutomaticBlock.transfer(active, stations, writes);
        // Phase 2: Aggregate per read slot (respecting all/initial/requireLinked) and deliver.
        var resolved = capture ? new LinkedHashMap<ChannelKey, Value>() : null;
        int epIndex = 0;
        for (var ep : active) {
            for (var r : ep.externalReads()) {
                if (localOnly && (r.channel().local() == null || !r.channel().local().port().isLineSide()))
                    continue;
                var vals = writes.getOrDefault(resolveCut(r.channel(), cuts), List.of());
                if (localOnly && vals.isEmpty()) continue;
                Value merged = aggregate(vals, r.all(), r.initial(), r.requireLinked());
                if (capture) resolved.putIfAbsent(r.channel(), merged);
                ep.deliverExternal(r.id(), merged);
                if (trackState) {
                    String key = epIndex + ":" + r.id() + "@" + r.channel();
                    Value prev = previousDelivered.put(key, merged);
                    if (prev != merged) {
                        log.add(r.channel() + " -> " + merged + " (writers=" + vals.size() + ")");
                        if (log.size() > 256) log.removeFirst();
                    }
                }
            }
            if (localOnly) continue;
            for (var ch : ep.axleChannels()) {
                var sample = new ArrayList<>(axles.getOrDefault(ch, List.of()));
                if (ch.local() != null) {
                    var peer = links.get(ch.local().terminalId());
                    if (peer != null)
                        sample.addAll(
                                axles.getOrDefault(
                                        ChannelKey.terminal(
                                                ch.dimension(),
                                                peer,
                                                ChannelKey.Port.AXLE,
                                                ChannelKey.Direction.RX),
                                        List.of()));
                }
                ep.deliverAxle(ch, aggregateAxles(sample));
            }
            epIndex++;
        }
        if (!capture) return null;
        var frozenWrites = new LinkedHashMap<ChannelKey, List<Value>>();
        writes.forEach((k, v) -> frozenWrites.put(k, List.copyOf(v)));
        var snap =
                new Snapshot(
                        Collections.unmodifiableMap(frozenWrites),
                        Collections.unmodifiableMap(resolved),
                        List.copyOf(log));
        if (trackState) {
            lastContributions = snap.contributions();
            lastValues = snap.values();
        }
        return snap;
    }

    static Value aggregate(
            List<Value> contributions, boolean all, boolean initial, boolean requireLinked) {
        if (contributions.isEmpty()) return requireLinked ? Value.UNKNOWN : Value.of(initial);
        return LogicExecution.evaluate(
                all ? Op.AND : Op.OR, contributions.size(), contributions::get);
    }

    /**
     * Fail-safe net-axle aggregation across both ends of an interstation axle-counter section.
     * Fewer than two online healthy counters, a reset-generation mismatch, or a negative net count
     * forces {@code healthy=false, clear=false} ({@code QZJ↓}).
     */
    public static AxleState aggregateAxles(List<AxleReading> readings) {
        return AxleEvaluator.evaluate(readings);
    }
}
