package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import java.util.*;

/** Portable definition shared by a combination template and the project's local circuit editor. */
public final class CircuitBoard {
    public record Terminal(String name, boolean right) {}

    public record Point(int x, int y) {}

    public record Wire(String a, String b, int control, boolean inverted) {
        // 0 = permanent conductor, -1 = unfinished control socket (unknown in a trial).
        public boolean contact() {
            return control != 0;
        }
    }

    public record Feed(String point, int source) {}

    public final Map<String, Terminal> terminals = new LinkedHashMap<>();
    public final Map<String, Circuit> circuits = new LinkedHashMap<>();

    public boolean needsBus() {
        return circuits.values().stream().anyMatch(c -> c.bundle);
    }

    public CircuitBoard copy() {
        var b = new CircuitBoard();
        b.terminals.putAll(terminals);
        circuits.forEach((k, c) -> b.circuits.put(k, c.copy()));
        return b;
    }

    public static String key() {
        return UUID.randomUUID().toString();
    }

    public static String name(String s) {
        if (s == null || !s.matches("[\\p{L}\\p{N}_ .·-]{1,48}") || s.isBlank())
            throw new IllegalArgumentException("请填写名称（文字、数字、空格或连接符）");
        return s.strip();
    }

    public static List<String> fields(String csv) {
        var fields = Arrays.stream(csv.strip().split("[,，、\\s]+")).map(CircuitBoard::name).toList();
        if (new HashSet<>(fields).size() != fields.size())
            throw new IllegalArgumentException("线号重复");
        return fields;
    }

    public static final String FIFTEEN = "01 02 03 04 05 06 07 08 09 10 11 12 13 14 15";

    public String terminal(String title, boolean right) {
        String id = key();
        terminal(id, title, right);
        return id;
    }

    public void terminal(String id, String title, boolean right) {
        String label = name(title);
        if (terminals.entrySet().stream()
                .anyMatch(e -> !e.getKey().equals(id) && e.getValue().name.equals(label)))
            throw new IllegalArgumentException("端子名重复");
        terminals.put(id, new Terminal(label, right));
    }

    public void removeTerminal(String id) {
        terminals.remove(id);
        for (var c : circuits.values()) for (String field : c.fields) c.removePoint(pin(id, field));
    }

    public static String pin(String terminal, String field) {
        return terminal + ":" + field;
    }

    public static String tap(String circuit, String point) {
        return "%" + circuit + ":" + point;
    }

    public static boolean isTap(String port) {
        return port.startsWith("%");
    }

    public Circuit add(String title, List<String> fields) {
        String id = name(title);
        if (circuits.containsKey(id)) throw new IllegalArgumentException("电路名称已使用");
        if (!fields.isEmpty() && terminals.isEmpty()) {
            terminal("A", false);
            terminal("B", true);
        }
        Circuit c = new Circuit();
        c.bundle = !fields.isEmpty();
        c.fields.addAll(fields);
        // A new bundle passes each field through independently. Never rerun on load/edit.
        for (String f : fields) {
            String first = null;
            for (String t : terminals.keySet()) {
                String next = pin(t, f);
                if (first == null) first = next;
                else c.connect(first, next);
            }
        }
        circuits.put(id, c);
        return c;
    }

    public void validate(CombinationTemplate template) {
        for (var entry : circuits.entrySet()) {
            name(entry.getKey());
            var c = entry.getValue();
            c.logic.checkNodeTypes();
            if (c.bundle != !c.fields.isEmpty()
                    || new HashSet<>(c.fields).size() != c.fields.size())
                throw new IllegalArgumentException("线束字段错误");
            c.fields.forEach(CircuitBoard::name);
            for (var n : c.logic.nodes) {
                if (n.op.sink()) throw new IllegalArgumentException("电路不使用成员结果节点");
                if (template != null
                        && n.op == Op.READ
                        && !CombinationTemplate.SELF.equals(n.target)
                        && !template.roles.containsKey(n.target))
                    throw new IllegalArgumentException("电路中存在模板以外的对象");
            }
        }
    }

    public static final class Circuit {
        public boolean bundle;
        public final List<String> fields = new ArrayList<>();
        public final Map<String, Point> points = new LinkedHashMap<>();
        public final List<Wire> wires = new ArrayList<>();
        public final List<Feed> feeds = new ArrayList<>();
        // Numeric ports share the member graph's gates and reader semantics, without a sink.
        public final LogicGraph logic = new LogicGraph();

        public Circuit copy() {
            var c = new Circuit();
            c.bundle = bundle;
            c.fields.addAll(fields);
            c.points.putAll(points);
            c.wires.addAll(wires);
            c.feeds.addAll(feeds);
            c.logic.nodes.addAll(logic.copy().nodes);
            c.logic.sequence(logic.sequence());
            return c;
        }

        public Set<Integer> connections() {
            var used = logic.connections();
            for (var w : wires) if (w.contact()) used.add(w.control());
            for (var f : feeds) used.add(f.source());
            return used;
        }

        public String point(int x, int y) {
            String id = key();
            points.put(id, new Point(x, y));
            return id;
        }

        public void connect(String a, String b) {
            if (!a.equals(b)) wires.add(new Wire(a, b, 0, false));
        }

        public void contact(String a, String b, int control, boolean inverted) {
            if (control == 0) throw new IllegalArgumentException("请选择控制条件");
            wires.add(new Wire(a, b, control, inverted));
        }

        public String split(Wire w, int x, int y) {
            if (w.contact() || !wires.remove(w)) throw new IllegalArgumentException("请选择接点一侧的导线");
            String junction = point(x, y);
            connect(w.a, junction);
            connect(junction, w.b);
            return junction;
        }

        public void removePoint(String id) {
            points.remove(id);
            wires.removeIf(w -> w.a.equals(id) || w.b.equals(id));
            feeds.removeIf(f -> f.point.equals(id));
        }

        void removeRead(int pin) {
            logic.removeRead(pin);
            feeds.removeIf(f -> f.source == pin);
            wires.replaceAll(w -> w.control == pin ? new Wire(w.a, w.b, -1, w.inverted) : w);
        }

        public void removeNode(Node node) {
            logic.remove(node);
            feeds.removeIf(f -> node.owns(f.source));
            wires.replaceAll(w -> node.owns(w.control) ? new Wire(w.a, w.b, -1, w.inverted) : w);
        }
    }
}
