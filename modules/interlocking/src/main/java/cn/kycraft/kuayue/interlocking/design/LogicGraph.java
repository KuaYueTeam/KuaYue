package cn.kycraft.kuayue.interlocking.design;

import java.util.*;
import java.util.function.BiFunction;

/** Authoring data only. Preview inputs are supplied by the editor, never by a live world. */
public final class LogicGraph {
    public enum Op {
        READ("读取状态", 0),
        AND("AND", 2),
        OR("OR", 2),
        XOR("XOR", 2),
        NOT("NOT", 1),
        FALSE("常量 0", 0),
        TRUE("常量 1", 0),
        RESULT("属性值", 1),
        STATE("状态", 2),
        POINTS("道岔输出", 4),
        LAMP("信号机输出", 0),
        CODE("轨道电路输出", 0),
        OUTPUT("gui.kuayue.design.output", 0),
        BIND("输入绑定", 0);
        public final String title;
        public final int inputs;

        Op(String title, int inputs) {
            this.title = title;
            this.inputs = inputs;
        }

        public boolean gate() {
            return this == AND || this == OR || this == XOR;
        }

        public boolean sink() {
            return this == RESULT || this == STATE || this == POINTS || this == BIND || rules();
        }

        public boolean rules() {
            return this == CODE || this == LAMP || this == OUTPUT;
        }
    }

    public enum Conflict {
        RESET("复位优先"),
        SET("置位优先"),
        HOLD("保持原值");
        public final String label;

        Conflict(String label) {
            this.label = label;
        }

        public Value next(Value current, Value set, Value reset) {
            if (this == RESET && reset == Value.ON) return Value.OFF;
            if (this == SET && set == Value.ON) return Value.ON;
            if (set == Value.ON && reset == Value.ON) return current;
            if (set == Value.UNKNOWN || reset == Value.UNKNOWN) return current;
            return set == Value.ON ? Value.ON : reset == Value.ON ? Value.OFF : current;
        }
    }

    public record Rule(String key, String band, String code) {}

    public static final List<String> POINT_COMMANDS = List.of("移动到定位", "移动到反位", "锁闭", "解锁");

    public enum Value {
        UNKNOWN("—"),
        OFF("0"),
        ON("1");
        public final String label;

        Value(String label) {
            this.label = label;
        }

        public Value inverse() {
            return this == UNKNOWN ? UNKNOWN : this == ON ? OFF : ON;
        }

        public static Value of(boolean b) {
            return b ? ON : OFF;
        }
    }

    /** Source zero means unplugged. */
    public static final class Node {
        public final int id;
        public final Op op;
        public String target, port;
        public String range = "", combine = "";
        public String outputType = "";
        public StateReader reader;
        public boolean merged;
        // A wire addresses an output, not its ordinal in the dropdown. The first output
        // shares the node id. Additional reads get ids from the very same sequence.
        public final Map<Integer, String> extra = new LinkedHashMap<>();

        /** Direct input drawings have one sink. Hand-authored role pages can serve several pins. */
        int inputSlot(String pin) {
            return op == Op.RESULT && port.equals(pin) ? 0 : bindings.indexOf(pin);
        }

        public String state(int output) {
            return output == id ? port : extra.get(output);
        }

        public List<String> states() {
            var states = new ArrayList<String>();
            states.add(port);
            states.addAll(extra.values());
            return states;
        }

        public Set<String> reads(Set<Integer> connected) {
            var fields = new LinkedHashSet<String>();
            if (connected.contains(id)) fields.add(port);
            extra.forEach(
                    (pin, key) -> {
                        if (connected.contains(pin)) fields.add(key);
                    });
            if (!fields.isEmpty()) fields.addAll(also);
            return fields;
        }

        public void changeState(int output, String state) {
            if (output == id) port = state;
            else if (extra.containsKey(output)) extra.put(output, state);
            else throw new IllegalArgumentException("无此状态端口");
        }

        public boolean owns(int output) {
            return id == output || extra.containsKey(output);
        }

        public final List<String> also = new ArrayList<>();
        public int x, y;
        // Presentation only. Flipping a symbol never reverses its evaluation or socket order.
        int facing;
        boolean canFlip(){return op.gate()||op==Op.NOT;}
        public final List<Integer> sources = new ArrayList<>();
        public final List<Rule> rows = new ArrayList<>();
        public final List<String> bindings = new ArrayList<>();
        private transient List<String> pinNames;
        private final Map<String, Integer> hiddenWires = new LinkedHashMap<>();

        Map<String, Integer> hiddenWires() {
            return Map.copyOf(hiddenWires);
        }

        void hiddenWires(Map<String, Integer> wires) {
            hiddenWires.clear();
            hiddenWires.putAll(wires);
        }

        boolean bindingChanges(Map<String, CombinationTemplate.Input> pins) {
            return !bindingKeys(pins).equals(bindings);
        }

        private List<String> bindingKeys(Map<String, CombinationTemplate.Input> pins) {
            var keys = new ArrayList<String>();
            pins.forEach(
                    (key, in) -> {
                        if (!in.hidden()) keys.add(key);
                    });
            for (int i = 0; i < bindings.size(); i++) {
                var key = bindings.get(i);
                if (!pins.containsKey(key) && sources.get(i) != 0 && !keys.contains(key))
                    keys.add(key);
            }
            return keys;
        }

        public void bind(Map<String, CombinationTemplate.Input> pins) {
            if (op != Op.BIND) throw new IllegalArgumentException("绑定图输出类型不符");
            var keys = bindingKeys(pins);
            pinNames =
                    keys.stream()
                            .map(
                                    k ->
                                            pins.containsKey(k)
                                                    ? pins.get(k).name()
                                                    : "缺少 " + k.replaceFirst("^missing:", ""))
                            .toList();
            if (keys.equals(bindings)) return;
            for (int i = 0; i < bindings.size(); i++)
                hiddenWires.put(bindings.get(i), sources.get(i));
            bindings.clear();
            bindings.addAll(keys);
            sources.clear();
            for (var k : keys) sources.add(Objects.requireNonNullElse(hiddenWires.remove(k), 0));
            hiddenWires.values().removeIf(v -> v == 0);
        }

        public boolean initial;

        /** Delays in simulation ticks, independent for the two State transitions. */
        public int setDelayTicks, resetDelayTicks;

        public Conflict conflict = Conflict.RESET;

        // Resource-pack JSON may omit empty editor fields.
        private Node() {
            this(0, Op.READ, "", "", 0, 0);
        }

        Node(int id, Op op, String target, String port, int x, int y) {
            this.id = id;
            this.op = op;
            this.target = target;
            this.port = port;
            this.x = x;
            this.y = y;
            for (int i = 0; i < op.inputs; i++) sources.add(0);
        }

        Node copy() {
            var n = new Node(id, op, target, port, x, y);
            n.facing = facing;
            n.range = range;
            n.combine = combine;
            n.outputType = outputType;
            n.reader = reader;
            n.merged = merged;
            n.extra.putAll(extra);
            n.also.addAll(also);
            n.sources.clear();
            n.sources.addAll(sources);
            n.rows.addAll(rows);
            n.bindings.addAll(bindings);
            if (pinNames != null) n.pinNames = List.copyOf(pinNames);
            n.hiddenWires.putAll(hiddenWires);
            n.initial = initial;
            n.setDelayTicks = setDelayTicks;
            n.resetDelayTicks = resetDelayTicks;
            n.conflict = conflict;
            return n;
        }

        public void addInput() {
            if (!op.gate()) throw new IllegalArgumentException("该节点输入数固定");
            sources.add(0);
        }

        public void removeInput(int i) {
            if (sources.size() <= op.inputs || !op.gate() && !op.rules()) return;
            sources.remove(i);
            if (op.rules()) rows.remove(i);
        }

        public void rule(String band, String code, int source) {
            if (!op.rules() || op == Op.CODE && !validChannel(band))
                throw new IllegalArgumentException("载频无效");
            // Keep the native port list in group order. Adding a code in an earlier
            // group must move the later ports together with their wires.
            int index = rows.size();
            if (op == Op.CODE) {
                for (int i = rows.size() - 1; i >= 0; i--) {
                    if (rows.get(i).band.equals(band)) {
                        index = i + 1;
                        break;
                    }
                }
            }
            rows.add(index, new Rule(UUID.randomUUID().toString(), band, code));
            sources.add(index, source);
        }

        /** Ordered input indices per carrier. A lamp has a single unnamed priority list. */
        public Map<String, List<Integer>> ruleGroups() {
            var groups = new LinkedHashMap<String, List<Integer>>();
            for (int i = 0; i < rows.size(); i++)
                groups.computeIfAbsent(rows.get(i).band, k -> new ArrayList<>()).add(i);
            return groups;
        }

        public void removeChannel(String band) {
            if (op != Op.CODE) return;
            for (int i = rows.size() - 1; i >= 0; i--)
                if (rows.get(i).band.equals(band)) removeInput(i);
        }

        public void code(int index, String value) {
            var r = rows.get(index);
            rows.set(index, new Rule(r.key, r.band, value));
        }

        public void channel(String old, String value) {
            if (!validChannel(value)
                    || !old.equals(value) && rows.stream().anyMatch(r -> r.band.equals(value)))
                throw new IllegalArgumentException("频段无效或重复");
            rows.replaceAll(r -> r.band.equals(old) ? new Rule(r.key, value, r.code) : r);
        }

        public void moveRow(int from, int to) {
            if (to < 0 || to >= rows.size() || !rows.get(from).band.equals(rows.get(to).band))
                return;
            sources.add(to, sources.remove(from));
            rows.add(to, rows.remove(from));
        }

        public String socket(int i) {
            return op == Op.BIND
                    ? "binding" + bindings.get(i)
                    : op.rules() ? "rule" + rows.get(i).key : "in" + i;
        }

        public int socket(String key) {
            for (int i = 0; i < sources.size(); i++) if (socket(i).equals(key)) return i;
            return -1;
        }

        public String label(int i) {
            return switch (op) {
                case BIND -> pinNames == null ? bindings.get(i) : pinNames.get(i);
                case STATE -> i == 0 ? "置位" : "复位";
                case RESULT -> "值";
                case POINTS -> POINT_COMMANDS.get(i);
                case CODE, LAMP, OUTPUT -> rows.get(i).band + " " + rows.get(i).code;
                default -> op.gate() ? "输入 " + (i + 1) : "条件";
            };
        }

        public static boolean validChannel(String s) {
            return "上行".equals(s)
                    || "下行".equals(s)
                    || s != null && s.matches("0|[1-9][0-9]{0,2}") && Integer.parseInt(s) <= 127;
        }
    }

    int sequence() {
        return last;
    }

    void sequence(int value) {
        last = value;
    }

    public final List<Node> nodes = new ArrayList<>();
    private int last;
    private transient Node cachedOutput;
    private transient int cachedOutputIndex = -1;

    public LogicGraph copy() {
        var g = new LogicGraph();
        g.last = last;
        for (var n : nodes) g.nodes.add(n.copy());
        return g;
    }

    // Gson maps unknown enum names to null, including retired operations from old drafts.
    void checkNodeTypes() {
        for (var node : nodes)
            if (node.op == null)
                throw new IllegalArgumentException("无法识别节点 #" + node.id + "，可能使用了已停用的节点类型");
    }

    public Node output() {
        if (cachedOutputIndex >= 0
                && cachedOutputIndex < nodes.size()
                && nodes.get(cachedOutputIndex) == cachedOutput
                && cachedOutput.op != null
                && cachedOutput.op.sink()) {
            return cachedOutput;
        }
        for (int i = 0, size = nodes.size(); i < size; i++) {
            var n = nodes.get(i);
            if (n.op.sink()) {
                cachedOutput = n;
                cachedOutputIndex = i;
                return n;
            }
        }
        throw new NoSuchElementException("No sink node");
    }

    public boolean validOutput(Op expected, String owner, String key) {
        var results = nodes.stream().filter(n -> n.op.sink()).toList();
        if (results.size() != 1) return false;
        var out = results.getFirst();
        return out.op == expected
                && owner.equals(out.target)
                && key.equals(out.port)
                && out.conflict != null
                && out.setDelayTicks >= 0
                && out.resetDelayTicks >= 0
                && (expected == Op.BIND
                        ? out.bindings.size() == out.sources.size()
                        : expected.rules()
                                ? out.rows.size() == out.sources.size()
                                        && out.rows.stream().map(Rule::key).distinct().count()
                                                == out.rows.size()
                                : out.sources.size() == expected.inputs);
    }

    public Node add(Op op, String target, String port, int x, int y) {
        if (op.sink()) {
            for (int i = 0, size = nodes.size(); i < size; i++)
                if (nodes.get(i).op.sink()) throw new IllegalArgumentException("已有输出");
        }
        Node n = new Node(++last, op, target, port, x, y);
        nodes.add(n);
        if (op.sink()) {
            cachedOutput = n;
            cachedOutputIndex = nodes.size() - 1;
        }
        return n;
    }

    public Node get(int id) {
        for (int i = 0, size = nodes.size(); i < size; i++) {
            var n = nodes.get(i);
            if (n.owns(id)) return n;
        }
        return null;
    }

    public int addState(Node reader, String state) {
        if (reader.op != Op.READ) throw new IllegalArgumentException("请选择状态读取节点");
        reader.extra.put(++last, state);
        return last;
    }

    public Set<Integer> connections() {
        var used = new HashSet<Integer>(nodes.size() * 2 + 1);
        for (int i = 0, ns = nodes.size(); i < ns; i++) {
            var sources = nodes.get(i).sources;
            for (int j = 0, ss = sources.size(); j < ss; j++) {
                int s = sources.get(j);
                if (s != 0) used.add(s);
            }
        }
        return used;
    }

    public void removeState(Node reader, int output) {
        if (reader.extra.isEmpty() || !reader.owns(output)) return;
        int promoted = 0;
        if (output == reader.id) {
            promoted = reader.extra.keySet().iterator().next();
            reader.port = reader.extra.remove(promoted);
        } else reader.extra.remove(output);
        for (var n : nodes) {
            for (int i = 0; i < n.sources.size(); i++) {
                int from = n.sources.get(i);
                if (from == output) n.sources.set(i, 0);
                else if (promoted != 0 && from == promoted) n.sources.set(i, reader.id);
            }
        }
    }

    public void remove(Node node) {
        if (node.op.sink()) return;
        nodes.remove(node);
        cachedOutputIndex = -1;
        cachedOutput = null;
        for (var n : nodes) n.sources.replaceAll(i -> node.owns(i) ? 0 : i);
    }

    public void wire(int source, Node target, int socket) {
        if (source == 0) {
            target.sources.set(socket, 0);
            return;
        }
        var start = get(source);
        if (start == null || start.op.sink()) throw new IllegalArgumentException("无此输出");
        if (depends(start, target, new HashSet<>()))
            throw new IllegalArgumentException("组合逻辑不能成环，请使用对象状态");
        target.sources.set(socket, source);
    }

    private boolean depends(Node n, Node goal, Set<Integer> visited) {
        if (n == null || !visited.add(n.id)) return false;
        if (goal == n) return true;
        for (int i : n.sources) if (i != 0 && depends(get(i), goal, visited)) return true;
        return false;
    }

    public List<String> errors() {
        var out = new ArrayList<String>();
        var ids = new HashSet<Integer>();
        for (var n : nodes) {
            if (n.id <= 0 || !ids.add(n.id)) out.add("重复或无效节点号 #" + n.id);
            for (int pin : n.extra.keySet())
                if (pin <= 0 || n.op != Op.READ || !ids.add(pin)) out.add("重复或无效状态端口 #" + pin);
            if (n.sources.size() < n.op.inputs
                    || !n.op.gate()
                            && !n.op.rules()
                            && n.op != Op.BIND
                            && n.sources.size() != n.op.inputs) out.add("#" + n.id + " 输入数量错误");
            if (n.op.rules()
                    && (n.rows.isEmpty()
                            || n.rows.stream()
                                    .anyMatch(
                                            r ->
                                                    r.code.isBlank()
                                                            || n.op == Op.CODE
                                                                    && !Node.validChannel(r.band))))
                out.add("#" + n.id + " 输出规则无效");
            if (n.op == Op.OUTPUT) {
                try {
                    var ports = OutputTypes.of(n).ports().apply(n, List.of());
                    for (var row : n.rows)
                        if (!ports.accepts(row.band(), row.code()))
                            out.add(
                                    "#"
                                            + n.id
                                            + " "
                                            + OutputTypes.message(
                                                    "choice", row.band(), row.code()));
                } catch (IllegalArgumentException ex) {
                    out.add("#" + n.id + " " + ex.getMessage());
                }
            }
            for (int j = 0; j < n.sources.size(); j++) {
                int source = n.sources.get(j);
                if (source == 0) {
                    if (n.op == Op.STATE || n.op == Op.POINTS || n.op == Op.BIND
                            || n.op == Op.RESULT && n.port.startsWith("#")) continue;
                    out.add("#" + n.id + " 输入 " + (j + 1) + " 未连接");
                    continue;
                }
                try {
                    wire(source, n, j);
                } catch (IllegalArgumentException ex) {
                    out.add("#" + n.id + " " + ex.getMessage());
                }
            }
        }
        return out;
    }

    public record Preview(
            Map<Integer, Value> values,
            Map<Integer, String> results,
            Map<String, String> carrierCodes,
            Map<String, String> lampModes,
            Map<String, String> outputFields) {
        public Preview(
                Map<Integer, Value> values,
                Map<Integer, String> results,
                Map<String, String> carrierCodes,
                Map<String, String> lampModes) {
            this(values, results, carrierCodes, lampModes, Map.of());
        }

        public Preview(
                Map<Integer, Value> values,
                Map<Integer, String> results,
                Map<String, String> carrierCodes) {
            this(values, results, carrierCodes, Map.of());
        }

        public Preview(Map<Integer, Value> values, Map<Integer, String> results) {
            this(values, results, Map.of());
        }
    }

    /** No writes are executed. Unknown or disconnected evidence never inverts to permission. */
    public Preview preview(BiFunction<Node, String, Value> reads) {
        int size = nodes.size();
        Map<Integer, Value> values = new HashMap<>(size * 2 + 1);
        Map<Integer, String> results = new LinkedHashMap<>();
        var carrierCodes = new LinkedHashMap<String, String>();
        var outputFields = new LinkedHashMap<String, String>();
        var connected = connections();
        for (int idx = 0; idx < size; idx++) {
            var node = nodes.get(idx);
            if (node.op == Op.READ) {
                if (connected.contains(node.id)) value(node.id, reads, values);
                if (!node.extra.isEmpty())
                    for (int pin : node.extra.keySet())
                        if (connected.contains(pin)) value(pin, reads, values);
                continue;
            }
            Value v = value(node.id, reads, values);
            if (node.op.rules()) {
                var selected =
                        OutputTypes.select(
                                node, i -> values.getOrDefault(node.sources.get(i), Value.UNKNOWN));
                if (node.op == Op.OUTPUT) outputFields.putAll(selected);
                var lines = new ArrayList<String>(selected.size());
                selected.forEach(
                        (band, code) -> {
                            if (node.op == Op.CODE) carrierCodes.put(band, code);
                            lines.add(node.op == Op.LAMP ? code : band + " " + code);
                        });
                results.put(node.id, String.join(" · ", lines));
            } else if (node.op == Op.POINTS || node.op == Op.STATE) {
                var active = new ArrayList<String>(node.sources.size());
                for (int i = 0, sc = node.sources.size(); i < sc; i++)
                    if (values.get(node.sources.get(i)) == Value.ON) active.add(node.label(i));
                results.put(node.id, active.isEmpty() ? "无请求" : String.join(" · ", active));
            } else if (node.op == Op.RESULT) results.put(node.id, v.label);
        }
        return new Preview(
                Collections.unmodifiableMap(values),
                results,
                Collections.unmodifiableMap(carrierCodes),
                Map.of(),
                Collections.unmodifiableMap(outputFields));
    }

    // A binding has independent outputs. Reading one input must not pull its siblings.
    Value contribution(int source, BiFunction<Node, String, Value> reads) {
        return value(source, reads, new HashMap<>());
    }

    /** Fast sink-only evaluation for trial runtime (skips building UI preview maps). */
    Value evalNode(int id, BiFunction<Node, String, Value> reads, Map<Integer, Value> memo) {
        return value(id, reads, memo);
    }

    private Value value(int id, BiFunction<Node, String, Value> reads, Map<Integer, Value> memo) {
        if (id == 0) return Value.UNKNOWN;
        Value cached = memo.get(id);
        if (cached != null) return cached;
        Node n = get(id);
        if (n == null) return Value.UNKNOWN;
        memo.put(id, Value.UNKNOWN);
        Value result;
        if (n.op == Op.READ) {
            result = reads.apply(n, n.state(id));
        } else {
            int count = n.sources.size();
            Op eff =
                    switch (n.op) {
                        case CODE, LAMP, OUTPUT, POINTS, STATE, BIND -> Op.OR;
                        default -> n.op;
                    };
            result =
                    switch (eff) {
                        case TRUE -> Value.ON;
                        case FALSE -> Value.OFF;
                        case NOT ->
                                count == 0
                                        ? Value.UNKNOWN
                                        : value(n.sources.get(0), reads, memo).inverse();
                        case AND, OR, XOR -> {
                            if (count == 0) yield Value.UNKNOWN;
                            boolean unknown = false, parity = false;
                            Value decisive = null;
                            for (int i = 0; i < count; i++) {
                                var v = value(n.sources.get(i), reads, memo);
                                if (decisive == null
                                        && (eff == Op.AND && v == Value.OFF
                                                || eff == Op.OR && v == Value.ON)) {
                                    decisive = v;
                                }
                                unknown |= v == Value.UNKNOWN;
                                if (v == Value.ON) parity = !parity;
                            }
                            yield decisive != null
                                    ? decisive
                                    : unknown
                                            ? Value.UNKNOWN
                                            : eff == Op.XOR ? Value.of(parity) : Value.of(eff == Op.AND);
                        }
                        default ->
                                count == 0
                                        ? Value.UNKNOWN
                                        : value(n.sources.get(0), reads, memo);
                    };
        }
        memo.put(id, result);
        return result;
    }

    public static Value and(Collection<Value> set) {
        var values = List.copyOf(set);
        return LogicExecution.evaluate(Op.AND, values.size(), values::get);
    }

    public static Value or(Collection<Value> set) {
        var values = List.copyOf(set);
        return LogicExecution.evaluate(Op.OR, values.size(), values::get);
    }
}
