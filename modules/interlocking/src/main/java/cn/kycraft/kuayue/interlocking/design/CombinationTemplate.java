package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;

import com.google.gson.Gson;

import java.util.*;

/** Local addresses only. A role key is stable even when the player renames its visible ID. */
public final class CombinationTemplate {
    public static final String SELF = "self";
    static final Gson JSON = new Gson();
    public String uuid = UUID.randomUUID().toString();
    public String id = "", name = "", category = "自定义", description = "";
    public final CircuitBoard board = new CircuitBoard();
    public String master = "", parentRole = "";
    public final Map<String, CombinationInterface> interfaces = new LinkedHashMap<>();

    public String addInterface(Role role, CombinationInterface spec) {
        var k = addRole(role);
        interfaces.put(k, spec);
        searches.add(k);
        return k;
    }

    public final Set<String> searches = new LinkedHashSet<>(), opposite = new LinkedHashSet<>();
    public final Map<String, List<String>> samples = new LinkedHashMap<>();

    public void sample(String role, SignalConfiguration layout) {
        if (roles.get(role).kind() != Kind.SIGNAL) throw new IllegalArgumentException("请选择信号机角色");
        samples.put(role, ObjectSchema.lamps(layout));
    }

    public final Map<String, Role> roles = new LinkedHashMap<>();
    public final Map<String, Member> definitions = new LinkedHashMap<>();
    public final Map<String, LogicGraph> graphs = new LinkedHashMap<>();
    public final Map<String, DigitalPort> inputs = new LinkedHashMap<>();

    public record Role(String id, String name, Kind kind, String template, int x, int y) {
        public Role position(int x, int y) {
            return new Role(id, name, kind, template, x, y);
        }
    }

    /** An attribute exposes the expression of a digital socket on the component. */
    public record DigitalPort(String id, String name, boolean all, boolean initial, boolean hidden,
                              boolean attribute, boolean exported) {
        public DigitalPort(String id, String name, boolean all, boolean initial, boolean hidden) {
            this(id, name, all, initial, hidden, false, false);
        }

        public DigitalPort {
            if (id.isBlank() || name.isBlank() || id.equals("output"))
                throw new IllegalArgumentException("请填写输入名称和 ID");
        }
    }

    public record Link(String target, boolean reference, boolean search) {
        public Link(String target, boolean reference) {
            this(target, reference, false);
        }

        public static Link search(String target) {
            return new Link(target, true, true);
        }

        public static Link pending() {
            return new Link("", false);
        }

        public boolean bound() {
            return !target.isEmpty();
        }
    }

    public record Instance(String template, Map<String, Link> children) {}

    public record Pack(String root, Map<String, CombinationTemplate> templates) {
        public CombinationTemplate main() {
            return templates.get(root);
        }

        public Pack checked() {
            return collect(root, templates);
        }

        public Pack duplicate(String name) {
            var entries = new LinkedHashMap<>(templates);
            var copy = main().copy();
            copy.uuid = UUID.randomUUID().toString();
            copy.name = name;
            entries.put(copy.uuid, copy);
            return collect(copy.uuid, entries);
        }
    }

    public CombinationTemplate copy() {
        var c = new CombinationTemplate();
        c.uuid = uuid;
        c.id = id;
        c.name = name;
        c.category = category;
        c.description = description;
        var copiedBoard = board.copy();
        c.board.terminals.putAll(copiedBoard.terminals);
        c.board.circuits.putAll(copiedBoard.circuits);
        c.master = master;
        c.parentRole = parentRole;
        interfaces.forEach((k, v) -> c.interfaces.put(k, v.copy()));
        c.searches.addAll(searches);
        c.opposite.addAll(opposite);
        samples.forEach((k, v) -> c.samples.put(k, List.copyOf(v)));
        c.roles.putAll(roles);
        c.definitions.putAll(definitions);
        graphs.forEach((k, v) -> c.graphs.put(k, v.copy()));
        c.inputs.putAll(inputs);
        return c;
    }

    public String addRole(Role role) {
        String key = UUID.randomUUID().toString();
        roles.put(key, role);
        return key;
    }

    /** Bring a self-contained set of instances into a project without changing the
     * definitions of either side. Only conflicting IDs and their parents need new IDs. */
    static void mergeLibrary(Edits edits, Map<String, CombinationTemplate> originals) {
        if (originals.isEmpty()) return;
        var incoming = edits.templates;
        var aliases = new HashMap<String, String>();
        // A parent that references a relocated dependency must also be isolated.
        boolean changed;
        do {
            changed = false;
            for (var t : incoming.values()) {
                var other = originals.get(t.uuid);
                if (other == null || aliases.containsKey(t.uuid)) continue;
                if (t.roles.values().stream().noneMatch(r -> aliases.containsKey(r.template()))
                        && CombinationTemplate.sameDefinition(t, other)) continue;
                aliases.put(t.uuid, UUID.randomUUID().toString());
                changed = true;
            }
        } while (changed);
        var result = new LinkedHashMap<String, CombinationTemplate>();
        originals.forEach((id, t) -> result.put(id, t.copy()));
        for (var t : incoming.values()) {
            t.uuid = aliases.getOrDefault(t.uuid, t.uuid);
            t.roles.replaceAll((slot, r) -> aliases.containsKey(r.template())
                    ? new Role(r.id(), r.name(), r.kind(), aliases.get(r.template()), r.x(), r.y())
                    : r);
            result.put(t.uuid, t);
        }
        incoming.clear();
        incoming.putAll(result);
        edits.instances.replaceAll((id,i) -> new Instance(
                aliases.getOrDefault(i.template(), i.template()), i.children()));
    }

    // Reanalysis may run after every single insertion. Resolve children first and reuse
    // an isolated standard definition on the next pass, even across a save and reopen.
    static void mergeGenerated(Edits edits, Map<String, CombinationTemplate> originals) {
        if (originals.isEmpty()) return;
        var ordered = new LinkedHashMap<String, CombinationTemplate>();
        for (var id : edits.templates.keySet())
            if (!ordered.containsKey(id)) ordered.putAll(collect(id, edits.templates).templates());
        var aliases = new HashMap<String, String>();
        var library = new LinkedHashMap<String, CombinationTemplate>();
        originals.forEach((key, value) -> library.put(key, value.copy()));
        ordered.forEach((id, template) -> {
            template.roles.replaceAll((slot, r) -> aliases.containsKey(r.template())
                    ? new Role(r.id(), r.name(), r.kind(), aliases.get(r.template()), r.x(), r.y()) : r);
            int index=0;
            while(library.containsKey(template.uuid) && !sameDefinition(template,library.get(template.uuid)))
                template.uuid=cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.key("6502/standard/"+id+"/"+index++);
            if (!id.equals(template.uuid)) aliases.put(id,template.uuid);
            library.putIfAbsent(template.uuid,template);
        });
        edits.templates.clear();
        edits.templates.putAll(library);
        edits.instances.replaceAll((id,i) -> new Instance(aliases.getOrDefault(i.template(),i.template()),i.children()));
    }

    static boolean sameDefinition(CombinationTemplate a, CombinationTemplate b) {
        return a == b || JSON.toJsonTree(AuthoringCodec.TemplateData.from(a))
                .equals(JSON.toJsonTree(AuthoringCodec.TemplateData.from(b)));
    }

    public static Pack collect(String root, Map<String, CombinationTemplate> library) {
        var found = new LinkedHashMap<String, CombinationTemplate>();
        record Frame(String key, boolean finished) {}
        var pending = new ArrayDeque<Frame>();
        var path = new HashSet<String>();
        pending.push(new Frame(root, false));
        while (!pending.isEmpty()) {
            var frame = pending.pop();
            var key = frame.key();
            if (found.containsKey(key)) continue;
            var t = library.get(key);
            if (t == null || !key.equals(t.uuid)) throw new IllegalArgumentException("缺少子模板 " + key);
            if (frame.finished()) {
                path.remove(key);
                found.put(key, t);
                continue;
            }
            if (!path.add(key)) throw new IllegalArgumentException("组合模板循环嵌套 " + t.name);
            var children = new ArrayList<String>();
            validate(key, t, children);
            pending.push(new Frame(key, true));
            for (String child : children.reversed()) pending.push(new Frame(child, false));
        }
        return new Pack(root, found);
    }

    private static void validate(String key, CombinationTemplate t, List<String> children) {
        UUID.fromString(key);
        t.board.validate(t);
        if (!t.parentRole.isEmpty()
                && (!t.interfaces.containsKey(t.parentRole) || t.board.needsBus()))
            throw new IllegalArgumentException("Parent 只能是组合或总线之一");
        if (!t.master.isEmpty() && !t.roles.containsKey(t.master)
                || !t.roles.keySet().containsAll(t.searches)
                || t.searches.contains(t.master)) throw new IllegalArgumentException("宿主或引用角色无效");
        if (t.id.isBlank() || t.name.isBlank()) throw new IllegalArgumentException("模板名称和 ID 不能为空");
        var ids = new HashSet<String>();
        for (var e : t.roles.entrySet()) {
            var r = e.getValue();
            if (e.getKey().equals(SELF)
                    || e.getKey().contains("/")
                    || e.getKey().isBlank()
                    || r.id.isBlank()
                    || r.name.isBlank()
                    || !ids.add(r.id)) throw new IllegalArgumentException("角色 ID 无效或重复");
            if (t.interfaces.containsKey(e.getKey())) {
                if (r.kind != Kind.COMBINATION
                        || !r.template.isEmpty()
                        || !t.searches.contains(e.getKey()))
                    throw new IllegalArgumentException("引用接口不能嵌套子模板");
            } else if (r.kind == Kind.COMBINATION) children.add(r.template);
            else if (!r.template.isEmpty()) throw new IllegalArgumentException("子模板类型不匹配");
        }
        for (var e : t.graphs.entrySet()) {
            e.getValue().checkNodeTypes();
            var page = Page.parse(e.getKey());
            if (!t.local(page.owner())) throw new IllegalArgumentException("图的角色已移除");
            if (!SELF.equals(page.owner()) && !page.member().equals("output") && !page.member().startsWith("#"))
                throw new IllegalArgumentException("只能覆盖角色的 output");
            for (var n : e.getValue().nodes)
                if (n.op == Op.READ && !t.local(n.target))
                    throw new IllegalArgumentException("模板只能读取自身或本组合的角色");
            var out =
                    e.getValue().nodes.stream()
                            .filter(n -> n.op.sink())
                            .findFirst()
                            .orElseThrow(() -> new IllegalArgumentException("缺少成员输出"));
            var expected = out.op;
            if (page.member().equals("output")) {
                if (SELF.equals(page.owner())) throw new IllegalArgumentException("组合没有设备输出");
                expected =
                        switch (t.roles.get(page.owner()).kind()) {
                            case POINTS -> Op.POINTS;
                            case SIGNAL -> Op.LAMP;
                            case TRACK, SIGNAL_SECTION -> Op.CODE;
                            default -> throw new IllegalArgumentException("无此设备输出");
                        };
            } else if (page.member().startsWith("#")) {
                InputCircuit.check(page, e.getValue());
                expected = Op.RESULT;
            } else if (t.definitions.containsKey(e.getKey()))
                expected = t.definitions.get(e.getKey()).type();
            else if (out.op != Op.STATE && out.op != Op.RESULT)
                throw new IllegalArgumentException("无此成员输出");
            if (!e.getValue().validOutput(expected, page.owner(), page.member()))
                throw new IllegalArgumentException("模板输出不匹配");
        }
        for (var set : List.of(t.definitions.keySet(), t.inputs.keySet()))
            for (var address : set)
                if (!SELF.equals(Page.parse(address).owner()))
                    throw new IllegalArgumentException("角色仅允许覆盖 output 图");
    }

    private boolean local(String key) {
        return SELF.equals(key) || roles.containsKey(key);
    }

    public static InterlockingProject edit(Pack pack) {
        var part = pack.checked();
        var e = new Edits();
        part.templates.forEach((id, t) -> e.templates.put(id, t.copy()));
        var t = e.templates.remove(part.root);
        e.draft = t;
        e.graphs.putAll(t.graphs);
        t.graphs.clear();
        e.definitions.putAll(t.definitions);
        t.definitions.clear();
        e.inputs.putAll(t.inputs);
        t.inputs.clear();
        return new InterlockingProject(List.of(), e);
    }

    public static Pack export(InterlockingProject draft) {
        var e = draft.edits;
        var t = e.draft.copy();
        t.graphs.putAll(e.graphs);
        t.definitions.putAll(e.definitions);
        t.inputs.putAll(e.inputs);
        var lib = new LinkedHashMap<>(e.templates);
        lib.put(t.uuid, t.copy());
        return collect(t.uuid, lib);
    }


}
