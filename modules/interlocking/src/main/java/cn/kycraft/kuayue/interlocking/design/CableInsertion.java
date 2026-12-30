package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.DiagramData.*;
import java.util.*;

/** One player-selected cut in an existing, unbranched run of like-numbered wires. */
record CableInsertion(Cable cut, Cable first, Cable second) {
    void apply(InterlockingProject p) {
        if (!connections(p).contains(cut) || !valid(p.bus, first) || !valid(p.bus, second))
            throw new IllegalArgumentException("接线已变化，请重新核对");
        disconnect(p, cut);
        connect(p, first);
        connect(p, second);
    }

    private static Socket end(Cable cable, String owner) {
        return cable.a().owner().equals(owner) ? cable.a() : cable.b();
    }

    private static Socket other(Cable cable, Socket at) {
        return cable.a().equals(at) ? cable.b() : cable.a();
    }

    /** Index actual terminals once. Never infer connectivity through a branch or a partial bundle. */
    static final class Runs {
        private final InterlockingProject source;
        private final Map<Socket,List<Cable>> links = new HashMap<>();
        private final Map<String,List<Cable>> required = new LinkedHashMap<>();
        private final Set<Cable> satisfied = new HashSet<>();

        Runs(InterlockingProject source, Set<Cable> seen, Set<Cable> wanted) {
            this.source = source;
            for (var c : seen) {
                links.computeIfAbsent(c.a(), k -> new ArrayList<>()).add(c);
                links.computeIfAbsent(c.b(), k -> new ArrayList<>()).add(c);
            }
            for (var c : wanted) {
                required.computeIfAbsent(c.a().owner(), k -> new ArrayList<>()).add(c);
                required.computeIfAbsent(c.b().owner(), k -> new ArrayList<>()).add(c);
            }
            for (var c : wanted)
                if (seen.contains(c) || !path(c.a(), c.b(), c).isEmpty()) satisfied.add(c);
        }

        boolean satisfied(Cable cable) { return satisfied.contains(cable); }

        private List<Cable> at(Socket socket, Cable pattern) {
            return links.getOrDefault(socket, List.of()).stream()
                    .filter(c -> c.circuit().equals(pattern.circuit())
                            && !Collections.disjoint(c.fields(), pattern.fields())).toList();
        }

        private List<Cable> path(Socket from, Socket to, Cable pattern) {
            var route = new ArrayList<Cable>();
            var visited = new HashSet<String>();
            visited.add(from.owner());
            while (true) {
                var exits = at(from, pattern);
                if (exits.size() != 1) return List.of();
                var wire = exits.getFirst();
                if (!wire.fields().equals(pattern.fields()) || !valid(source.bus, wire)) return List.of();
                var next = other(wire, from);
                if (at(next, pattern).size() != 1 || !visited.add(next.owner())) return List.of();
                route.add(wire);
                if (next.equals(to)) return route;
                // Only an extra, manually placed two-ended combination can lie between standard hosts.
                if (required.containsKey(next.owner()) || source.edits.diagram.basic().contains(next.owner()))
                    return List.of();
                var board = source.bus.board(next.owner());
                if (board.terminals.size() != 2) return List.of();
                var terminal = board.terminals.keySet().stream().filter(k -> !k.equals(next.terminal()))
                        .findFirst().orElseThrow();
                from = new Socket(next.owner(), terminal);
            }
        }

        Map<String,List<CableInsertion>> choices(InterlockingProject desired, Set<String> ready) {
            var result = new LinkedHashMap<String,List<CableInsertion>>();
            required.forEach((id, pair) -> {
                if (pair.size() != 2 || !ready.contains(id) || pair.stream().anyMatch(this::satisfied)) return;
                var left = pair.getFirst();
                var right = pair.getLast();
                if (!left.circuit().equals(right.circuit()) || !left.fields().equals(right.fields())) return;
                var in = end(left, id);
                var out = end(right, id);
                if (in.equals(out) || !at(in, left).isEmpty() || !at(out, right).isEmpty()) return;
                var board = desired.bus.board(id);
                if (board == null || board.terminals.size() != 2) return;
                var start = other(left, in);
                var finish = other(right, out);
                if (!ready.contains(start.owner()) || !ready.contains(finish.owner())) return;
                var run = path(start, finish, left);
                if (run.isEmpty()) return;
                var options = new ArrayList<CableInsertion>();
                String owner = start.owner();
                for (var cut : run) {
                    var here = end(cut, owner);
                    var there = other(cut, here);
                    options.add(new CableInsertion(cut, new Cable(here, in, cut.circuit(), cut.fields()),
                            new Cable(out, there, cut.circuit(), cut.fields())));
                    owner = there.owner();
                }
                result.put(id, List.copyOf(options));
                satisfied.addAll(pair);
            });
            return result;
        }
    }
}
