package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import java.util.*;

/** Collect the upstream nodes of one receiving terminal, never a whole role or panel. */
final class InputCircuit {
    static void check(Page destination, LogicGraph graph) {
        if (!graph.validOutput(Op.RESULT, destination.owner(), destination.member())
                || graph.nodes.stream().anyMatch(n -> switch (n.op) {
                    case TRUE, FALSE, READ, NOT, XOR, AND, OR, RESULT -> false;
                    default -> true;
                }))
            throw new IllegalArgumentException("条件图只允许读取、常量和逻辑运算");
    }

    static List<String> outputs(InterlockingProject p, String owner) {
        return p.schema(owner).members().entrySet().stream()
                .filter(e -> e.getValue().readable(false)
                        && e.getValue().type() == GraphType.Scalar.BOOL
                        && (e.getValue().access() != ObjectSchema.Access.INPUT
                            || p.combinations.inputs.get(new Page(owner, e.getKey()).id()).exported())
                        && !CircuitBoard.isTap(e.getKey()))
                .map(Map.Entry::getKey).toList();
    }

    static List<String> inputs(InterlockingProject p, String owner) {
        if (p.panelElements.containsKey(owner))
            return p.fields(owner).stream().filter(m -> !m.hidden() && m.type() == Op.RESULT
                            && p.combinations.canEdit(new Page(owner,m.key())))
                    .map(InterlockingProject.Member::key).toList();
        return p.combinations.publicPins(owner).stream().filter(key -> {
            var pin = new Page(owner, key);
            var line = p.edits.externalBindings.get(pin.id());
            return !CircuitAttributes.attribute(p, pin) && p.combinations.canEdit(pin) && (line == null || line.publish() && !line.subscribe());
        }).toList();
    }

    /** Add a lead to an input without replacing the existing condition or moving its nodes. */
    static void connect(InterlockingProject p, Page from, Page to) {
        if (!outputs(p, from.owner()).contains(from.member()) || !inputs(p, to.owner()).contains(to.member()))
            throw new IllegalArgumentException("接点不可用");
        var previous = p.combinations.graph(to);
        var g = previous == null ? new LogicGraph() : previous.copy();
        var sink = previous == null ? g.add(Op.RESULT, to.owner(), to.member(), 220, 40) : g.output();
        int old = sink.sources.getFirst();
        var root = g.get(old);
        if (root != null && (reads(g,old,from)
                || (root.op == Op.AND || root.op == Op.OR) && root.sources.stream().anyMatch(i->reads(g,i,from))))
            throw new IllegalArgumentException("已接通该接点");
        var input = p.combinations.inputs.get(to.id());
        int y = old == 0 ? sink.y : g.nodes.stream().mapToInt(n -> n.y).max().orElse(0) + 100;
        var join = input != null && input.all() ? Op.AND : Op.OR;
        boolean extend = root != null && root.op == join && !root.sources.contains(0);
        int x = (extend ? root.x : sink.x) - 210;
        int source = g.add(Op.READ, from.owner(), from.member(), x, y).id;
        g.leads.put(source, Lead.WIRE);
        if (extend) {
            root.addInput();
            g.wire(source, root, root.sources.size()-1);
            source = root.id;
        } else if (old != 0) {
            var gate = g.add(join, "", "", sink.x, sink.y);
            g.wire(old, gate, 0);
            g.wire(source, gate, 1);
            sink.x += 210;
            source = gate.id;
        }
        g.wire(source, sink, 0);
        SharedReads.combine(g);
        p.edits.graphs.put(to.id(), g);
    }

    private static boolean reads(LogicGraph g,int output,Page from){
        var n=g.get(output);
        return n!=null && n.op==Op.READ && n.target.equals(from.owner()) && from.member().equals(n.state(output))
                && n.also.isEmpty() && n.range.isEmpty() && n.combine.isEmpty() && !n.merged;
    }

    // An unannotated input is wired at the socket itself or at its final series/parallel split.
    // Reads further inside a condition are dependencies of the gates, not additional jacks.
    static boolean atTerminal(LogicGraph graph,int output){
        int root=graph.output().sources.getFirst();
        if(root==output)return true;
        var gate=graph.get(root);
        return gate!=null&&(gate.op==Op.AND||gate.op==Op.OR)&&gate.sources.contains(output);
    }

    // A single lead, or one branch of the receiving contact's final AND/OR.
    // A shared reader or an inner gate must be edited on the actual sheet.
    private static int branch(LogicGraph graph,CircuitSignals.Link link){
        if(graph==null||graph.output()==null||graph.output().op!=Op.RESULT)return 0;
        int root=graph.output().sources.getFirst();
        var node=graph.get(root);
        if(node==null)return 0;
        boolean gate=node.op==Op.AND||node.op==Op.OR;
        if(gate&&graph.nodes.stream().mapToInt(n->Collections.frequency(n.sources,root)).sum()!=1)return 0;
        for(int output:gate?node.sources:List.of(root)){
            if(output==link.node()&&reads(graph,output,link.from())
                    &&graph.nodes.stream().mapToInt(n->Collections.frequency(n.sources,output)).sum()==1)
                return output;
        }
        return 0;
    }

    static boolean direct(InterlockingProject p, CircuitSignals.Link link) {
        var page=link.drawing();
        return page.equals(link.to()) && CircuitAttributes.receiver(p,page)
                && branch(p.edits.graphs.get(page.id()),link)!=0;
    }

    static void disconnect(InterlockingProject p, CircuitSignals.Link link) {
        if (!direct(p,link)) throw new IllegalArgumentException("请在条件图中编辑该接点");
        var page = link.drawing();
        var graph = p.edits.graphs.get(page.id()).copy();
        int output=branch(graph,link);
        var sink=graph.output();
        var root=graph.get(sink.sources.getFirst());
        if(root.op==Op.AND||root.op==Op.OR){
            root.sources.remove(Integer.valueOf(output));
            if(root.sources.size()==1){
                sink.sources.set(0,root.sources.getFirst());
                graph.remove(root);
            }
        }
        graph.removeRead(output);
        if (graph.nodes.size() == 1 && !p.combinations.inherited(page)) p.edits.graphs.remove(page.id());
        else p.edits.graphs.put(page.id(),graph);
    }

    private final LogicGraph drawing = new LogicGraph();
    private final List<Integer> roots = new ArrayList<>();

    boolean empty() { return roots.isEmpty(); }

    void add(LogicGraph source, int root) {
        if (root != 0) roots.add(copy(source, root, new HashMap<>()));
    }

    private int copy(LogicGraph source, int id, Map<Integer, Integer> copied) {
        if (id == 0) return 0;
        var known = copied.get(id);
        if (known != null) return known;
        var n = source.get(id);
        if (n == null || n.op.sink()) throw new IllegalArgumentException("无效接点 " + id);
        // Each output of a multi-state reader is an independent wire. The editor
        // coalesces these readers again when several of them feed the same pin.
        var next = drawing.add(n.op, n.target, n.op == Op.READ ? n.state(id) : n.port, 0, 0);
        copied.put(id, next.id);
        drawing.copyLead(source, id, next.id);
        next.outputType = n.outputType;
        next.merged = n.merged;
        next.range = n.range;
        next.combine = n.combine;
        next.also.addAll(n.also);
        next.reader = n.reader;
        next.facing = n.facing;
        next.sources.clear();
        for (int input : n.sources) next.sources.add(copy(source, input, copied));
        return next.id;
    }

    LogicGraph finish(Page destination, boolean all) {
        int root = roots.getFirst();
        if (roots.size() > 1) {
            var gate = drawing.add(all ? Op.AND : Op.OR, "", "", 0, 0);
            gate.sources.clear();
            gate.sources.addAll(roots);
            root = gate.id;
        }
        drawing.add(Op.RESULT, destination.owner(), destination.member(), 0, 0).sources.set(0, root);
        SharedReads.combine(drawing);
        var positions = LogicPlacement.arrange(drawing);
        for (var n : drawing.nodes) positions.get(n.id).move(n);
        return drawing;
    }

    static LogicGraph join(Page destination, boolean all, LogicGraph a, LogicGraph b) {
        var circuit = new InputCircuit();
        for (var graph : List.of(a, b)) circuit.add(graph, graph.output().sources.getFirst());
        return circuit.finish(destination, all);
    }
}
