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

    public interface Endpoint {
        List<ReadSlot> externalReads();

        List<WriteContribution> collectExternalWrites();

        void deliverExternal(String readId, Value value);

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

    public Snapshot snapshot() {
        return new Snapshot(lastContributions, lastValues, List.copyOf(log));
    }

    /** Executes Phase 1 (Collect) and Phase 2 (Aggregate & Publish) over registered endpoints. */
    public Snapshot transfer() {
        return transfer(endpoints, true);
    }

    /** Stateless two-phase transfer for callers managing their own active endpoint list. */
    public static Snapshot transfer(Collection<? extends Endpoint> active) {
        var exchange = new RelayExchange();
        return exchange.transfer(active, false);
    }

    /**
     * Convenience driver for multi-station joint editor trials: collects writes, delivers
     * aggregated channel inputs, then steps every trial with the same pre-step snapshot.
     */
    public Snapshot stepTrials(List<DesignTrial> trials) {
        var active = trials.stream().filter(DesignTrial::hasProject).toList();
        var snap = transfer(active, true);
        for (var trial : active) trial.stepJoint();
        return snap;
    }

    private Snapshot transfer(Collection<? extends Endpoint> active, boolean trackState) {
        // Phase 1: Collect contributions from all active writers before mutating any reader.
        var writes = new LinkedHashMap<ChannelKey, List<Value>>();
        var axles = new LinkedHashMap<ChannelKey, List<AxleReading>>();
        for (var ep : active) {
            for (var w : ep.collectExternalWrites()) {
                writes.computeIfAbsent(w.channel(), k -> new ArrayList<>()).add(w.value());
            }
            for (var reading : ep.axleReadings()) {
                axles.computeIfAbsent(reading.channel(), k -> new ArrayList<>()).add(reading);
            }
        }
        // Phase 2: Aggregate per read slot (respecting all/initial/requireLinked) and deliver.
        var resolved = new LinkedHashMap<ChannelKey, Value>();
        int epIndex = 0;
        for (var ep : active) {
            for (var r : ep.externalReads()) {
                var vals = writes.getOrDefault(r.channel(), List.of());
                Value merged = aggregate(vals, r.all(), r.initial(), r.requireLinked());
                resolved.putIfAbsent(r.channel(), merged);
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
            for (var ch : ep.axleChannels()) {
                ep.deliverAxle(ch, aggregateAxles(axles.getOrDefault(ch, List.of())));
            }
            epIndex++;
        }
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
        if (readings.size() < 2) return new AxleState(0, 0, false, false);
        long net = 0;
        int gen = readings.getFirst().resetGen();
        boolean healthy = true;
        for (var r : readings) {
            if (!r.healthy() || r.resetGen() != gen) healthy = false;
            net += r.inAxles() - r.outAxles();
            gen = Math.max(gen, r.resetGen());
        }
        if (!healthy || net < 0) return new AxleState(net, gen, false, false);
        return new AxleState(net, gen, net == 0, true);
    }
}
