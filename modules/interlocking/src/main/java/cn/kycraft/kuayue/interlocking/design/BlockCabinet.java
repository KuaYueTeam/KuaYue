package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.cbi.CbiPlant;
import cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;

import net.minecraft.core.BlockPos;

import java.util.*;

/** Local plug between a CBI host and its independent B1/B2 rack. No public bus aggregation. */
final class BlockCabinet {
    private record Input(CbiPlant host, String gate) {}
    private final Set<Input> ambiguous = new HashSet<>();
    private final List<Link> links = new ArrayList<>();
    private final Set<UUID> disconnected = new HashSet<>();

    boolean disconnected(UUID terminal) {
        return disconnected.contains(terminal);
    }

    static boolean isDrive(RelayPlan.ExternalRead input) {
        var ch = input.channel();
        return ch.local() == null && ch.boundary().startsWith("cbi_64d:");
    }

    static Map<String, List<RelayPlan.ExternalRead>> drives(RelayPlan plan) {
        var byGate = new LinkedHashMap<String, List<RelayPlan.ExternalRead>>();
        for (var input : plan.externalReads.values()) {
            if (!isDrive(input)) continue;
            for (var site : plan.outsidePorts) {
                var id = site.gate().terminal().id();
                if (input.channel().boundary().equals(CbiPlant.blockBusKey(site.device().id(), id)))
                    byGate.computeIfAbsent(site.device().id(), k -> new ArrayList<>()).add(input);
            }
        }
        return byGate;
    }

    private record Link(RelayPlant rack, String gate, UUID terminal, int island, List<CbiPlant> hosts) {}

    private static boolean reaches(RelayPlant rack, int island, Set<BlockPos> frames) {
        for (var pos : frames) {
            var unit = rack.tiles.get(pos);
            if (unit != null && unit.kind() == RelayPlant.Kind.FRAME
                    && rack.unitIslands.getOrDefault(unit.id(), -1) == island) return true;
        }
        return false;
    }

    // Resolve actual contacts before evaluating resets. Losing a local control cable
    // invalidates a pending reset even when both outdoor heads remain connected.
    BlockCabinet(List<RelayPlant> plants, Map<CbiPlant, Set<BlockPos>> frames) {
        var sources = new HashSet<UUID>();
        var inputs = new HashSet<Input>();
        for (var rack : plants) for (var group : rack.blockDrives.entrySet()) {
            String gate = group.getKey();
            var site = rack.plan.sites.get(gate);
            var row = site.gate().terminal();
            int island = rack.sim.island(row.id().toString());
            var hosts = new ArrayList<CbiPlant>();
            if (island >= 0 && rack.wired(row.id().toString())
                    && group.getValue().stream().allMatch(r -> rack.sim.island(r.page().owner()) == island)) {
                for (var e : frames.entrySet()) {
                    var cbi = e.getKey();
                    var local = cbi.plan.fieldSites().get(gate);
                    if (local == null || local.gate() == null
                            || !row.sameWiring(local.gate().terminal())
                            || !site.profile().equals(local.profile())
                            || !rack.dimension.equals(cbi.dimension) || !cbi.controlsBlock(gate)
                            || !reaches(rack, island, e.getValue())) continue;
                    hosts.add(cbi);
                    var input = new Input(cbi, gate);
                    if (!inputs.add(input)) ambiguous.add(input);
                    sources.add(row.id());
                }
            }
            links.add(new Link(rack, gate, row.id(), island, hosts));
        }
        for (var link : links) {
            if (!sources.contains(link.terminal()))
                disconnected.add(link.terminal());
        }
    }

    void transfer(Set<UUID> connected) {
        for (var link : links) {
            var rack = link.rack();
            var gate = link.gate();
            var id = link.terminal();
            for (var r : rack.blockDrives.get(gate)) {
                var contributions = new ArrayList<Value>();
                for (var host : link.hosts())
                    contributions.add(host.engine.cabinetDrive(gate, r.page().member()));
                rack.sim.deliverExternal(r.page(), contributions.isEmpty() ? Value.UNKNOWN : LogicGraph.or(contributions));
            }
            if (link.hosts().isEmpty()) continue;
            var sample = rack.sampleTelemetry(i -> i == link.island()).blocks().stream()
                    .filter(b -> b.gateId().equals(gate)).findFirst().orElse(null);
            for (var host : link.hosts()) {
                var state = host.engine.blockGate(gate).orElseThrow();
                // Parallel control buttons are wired OR. Two independent cabinet returns
                // cannot establish which cabinet provided a coherent departure proof.
                state.receive(ambiguous.contains(new Input(host, gate)) ? null : sample);
                if (!connected.contains(id)) {
                    state.ktxz = Value.UNKNOWN;
                    state.flaPulseTicks = 0;
                }
            }
        }
    }
}
