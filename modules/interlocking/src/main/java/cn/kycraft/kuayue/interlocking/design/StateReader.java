package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import cn.kycraft.kuayue.interlocking.survey.InterlockingPlan.Kind;

import java.util.*;

/** The catalog contains object families. Neither device ids nor predicates are node types. */
public enum StateReader {
    AREA("车站", Kind.AREA),
    ROUTE("进路", Kind.ROUTE),
    ROUTES("进路组", Kind.ROUTES),
    TRACK("绝缘区段", Kind.TRACK),
    SIGNAL_SECTION("信号区段", Kind.SIGNAL_SECTION),
    TRACKS("轨道组", Kind.TRACKS),
    PART("进路区段", Kind.TRACK),
    POINTS("道岔", Kind.POINTS),
    SIGNAL("信号机", Kind.SIGNAL),
    BUTTON("按钮", Kind.BUTTON),
    BLOCK("闭塞分区", Kind.BLOCK),
    STOCK("股道", Kind.STOCK),
    JOINT("绝缘节", Kind.JOINT),
    CIRCUIT("取电点", null),
    INPUT("输入", null),
    ATTRIBUTE("属性", null),
    STATE("状态", null);

    private final String label;
    private final Kind kind;

    StateReader(String label, Kind kind) {
        this.label = label;
        this.kind = kind;
    }

    public String label() {
        return label;
    }

    public String title() {
        return "读取" + label + (kind == null ? "" : "状态");
    }

    public static StateReader of(InterlockingProject project, Node n) {
        if (n.reader == ATTRIBUTE || n.reader == STATE) {
            var actual = project.definition(new InterlockingProject.Page(n.target, n.port));
            if (actual != null) return actual.state() ? STATE : ATTRIBUTE;
        }
        if (n.reader != null) return n.reader;
        if (CircuitBoard.isTap(n.port)) return CIRCUIT;
        if (n.port.startsWith("#")) return INPUT;
        var m = project.definition(new InterlockingProject.Page(n.target, n.port));
        if (m != null && n.range.isEmpty()) return m.state() ? STATE : ATTRIBUTE;
        if (!n.range.isEmpty()) return TRACKS;
        if (project.partWays.containsKey(n.target)) return PART;
        var device = project.objects.get(n.target);
        if (device != null) for (var type : values()) if (type.kind == device.kind()) return type;
        return TRACK;
    }

    /** A calculated group points at a path (or path part), never a frozen list of tracks. */
    public record Source(String target, String range) {
        public String label(InterlockingProject p, String owner) {
            if (target.equals(owner) && !range.isEmpty()) return range;
            if (p.edits.draft != null) {
                if (target.equals(owner)) return "自身 · " + p.name(target);
                if (target.equals(CombinationTemplate.SELF)) return "父组合 · " + p.name(target);
                return p.identifier(target) + " · " + p.name(target);
            }
            String name = p.sheets.size() > 1 ? p.describe(target) : p.name(target);
            return range.isEmpty() ? name : range + " · " + name;
        }
    }

    public List<Source> sources(InterlockingProject p, String owner) {
        var result = new ArrayList<Source>();
        if (this == TRACKS) {
            for (String range : p.ranges(owner)) result.add(new Source(owner, range));
        }
        for (var d : p.objects.values()) {
            if (!p.combinations.visible(d.id())) continue;
            if (kind == null) {
                if (ports(p, owner, new Source(d.id(), "")).isEmpty()) continue;
            } else if (kind != d.kind()) continue;
            if (kind == Kind.TRACK && (this == PART) != p.partWays.containsKey(d.id())) continue;
            var source = new Source(d.id(), "");
            if (d.id().equals(owner)) result.addFirst(source);
            else result.add(source);
        }
        if (this == TRACKS) {
            // Keep the local choices first. A signal or button page has no implicit path.
            for (String id : p.plan.ways.keySet()) {
                if (id.equals(owner)) continue;
                for (String range : p.ranges(id)) result.add(new Source(id, range));
            }
        }
        return result;
    }

    public Node add(InterlockingProject p, String owner, LogicGraph graph, int x, int y) {
        var choices = sources(p, owner);
        if (choices.isEmpty()) throw new IllegalArgumentException("本图中没有" + label);
        var source = choices.getFirst();
        var n = graph.add(Op.READ, source.target(), ports(p, owner, source).getFirst(), x, y);
        n.reader = this;
        n.range = source.range();
        if (p.grouped(n)) n.combine = n.port.equals("空闲") ? "全部" : "任一";
        expand(p, graph, n);
        return n;
    }

    public void select(InterlockingProject p, Node n, Source source) {
        var device = p.objects.get(source.target());
        boolean compatible =
                source.range().isEmpty()
                        ? device != null
                                && device.kind() == kind
                                && (kind != Kind.TRACK
                                        || (this == PART)
                                                == p.partWays.containsKey(source.target()))
                        : this == TRACKS && p.ranges(source.target()).contains(source.range());
        if (of(p, n) != this || kind != null && !compatible)
            throw new IllegalArgumentException("读取对象类型不匹配");
        if (kind == null && this != CIRCUIT) {
            var old = p.schema(n.target);
            var next = p.schema(source.target());
            n.port = next.matching(n.port, old.members().get(n.port));
            n.extra.replaceAll((pin, field) -> next.matching(field, old.members().get(field)));
        }
        n.target = source.target();
        n.range = source.range();
    }

    public boolean device() {
        return this == SIGNAL || this == TRACK || this == SIGNAL_SECTION || this == POINTS;
    }

    public List<String> ports(InterlockingProject p, String owner, Source source) {
        if (kind != null)
            return source.range.isEmpty()
                    ? p.inputs(source.target)
                    : p.readPorts(source.target, source.range);
        if (this == CIRCUIT) {
            String scope =
                    p.edits.draft != null && p.edits.draft.roles.containsKey(owner)
                            ? CombinationTemplate.SELF
                            : owner;
            return source.target.equals(scope)
                    ? List.copyOf(p.bus.taps(scope).keySet())
                    : List.of();
        }
        var access =
                switch (this) {
                    case INPUT -> ObjectSchema.Access.INPUT;
                    case STATE -> ObjectSchema.Access.STATE;
                    case ATTRIBUTE -> ObjectSchema.Access.ATTRIBUTE;
                    default -> throw new IllegalStateException(label);
                };
        return p.schema(source.target).keys(access, source.target.equals(owner));
    }

    static void expand(InterlockingProject p, LogicGraph graph, Node n) {
        if (of(p, n).device()) {
            n.merged = true;
            sync(p, graph, n, graph.connections());
        }
    }

    static boolean sync(InterlockingProject p, LogicGraph graph, Node n, Set<Integer> used) {
        var old = n.states();
        var ports =
                p.inputs(n.target).stream()
                        .filter(
                                field ->
                                        !ObjectSchema.ASPECTS.contains(field)
                                                || old.contains(field))
                        .toList();
        if (ports.isEmpty()) return false;
        n.extra
                .entrySet()
                .removeIf(pin -> !used.contains(pin.getKey()) && !ports.contains(pin.getValue()));
        if (!ports.contains(n.port) && !used.contains(n.id)) {
            var free = ports.stream().filter(k -> !n.extra.containsValue(k)).findFirst();
            if (free.isPresent()) n.port = free.get();
            else graph.removeState(n, n.id);
        }
        var present = new HashSet<>(n.states());
        for (String port : ports) if (present.add(port)) graph.addState(n, port);
        return !old.equals(n.states());
    }
}
