package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.CombinationTemplate.*;
import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.*;

import java.util.*;

/** Resolves a station or a template test bench into the same set of objects and graph pages. */
public final class CombinationModel {
    private final InterlockingProject p;
    private final Edits edits;
    public final Map<String, Instance> instances = new LinkedHashMap<>();
    public final Map<String, Page> controllers = new LinkedHashMap<>();
    public final Map<String, Input> inputs = new LinkedHashMap<>();
    public final Map<Page, List<Page>> drivers = new LinkedHashMap<>();
    private final Map<Page, LogicGraph> inherited = new LinkedHashMap<>();
    private final Map<Page, Member> inheritedMembers = new LinkedHashMap<>();
    private final Set<Page> controlled = new HashSet<>();
    private final Map<Page, Map<String, Input>> bindingPins = new HashMap<>();
    public final Set<String> missing = new LinkedHashSet<>();

    CombinationModel(InterlockingProject p) {
        this.p = p;
        this.edits = p.edits;
    }

    public CombinationTemplate template(String id) {
        if (edits.draft != null && edits.draft.uuid.equals(id)) return edits.draft;
        return edits.templates.get(id);
    }

    String templateCode(String owner) {
        if (edits.draft != null && SELF.equals(owner)) return edits.draft.id;
        var instance = instances.get(owner);
        if (instance == null) return "";
        var t = template(instance.template());
        return t == null ? "" : t.id;
    }

    private final Map<String, List<String>> samples = new HashMap<>();
    private final Map<String, CombinationInterface> stubs = new HashMap<>();

    List<String> sampleLamps(String signal) {
        return samples.getOrDefault(signal, List.of());
    }

    boolean placeholder(Page page) {
        if (edits.draft == null || page.owner().equals(SELF)) return false;
        if (stubs.containsKey(page.owner())) return true;
        var instance = instances.get(page.owner());
        if (instance != null) return false;
        return !edits.graphs.containsKey(page.id()) && !inherited.containsKey(page);
    }

    private final Object graphLock = new Object();
    private final Map<LogicGraph, LogicGraph> derivedGraphs = new IdentityHashMap<>();

    void refreshReaders(boolean normalize) {
        synchronized (graphLock) {
            derivedGraphs.clear();
            edits.graphs.forEach(
                    (id, original) -> {
                        var graph = normalize ? original : original.copy();
                        boolean changed = refresh(graph);
                        var choices = bindingPins.get(Page.parse(id));
                        if (choices != null) {
                            changed |= graph.output().bindingChanges(choices);
                            graph.output().bind(choices);
                        }
                        if (!normalize && changed) derivedGraphs.put(original, graph);
                    });
            for (var g : inherited.values()) refresh(g);
            bindingPins.forEach(
                    (page, choices) -> {
                        var manual = edits.graphs.get(page.id());
                        var graph =
                                manual != null && canEdit(page)
                                        ? derivedGraphs.getOrDefault(manual, manual)
                                        : inherited.get(page);
                        if (graph == null) {
                            graph = new LogicGraph();
                            graph.add(Op.BIND, page.owner(), page.member(), 240, 40);
                            inherited.put(page, graph);
                        }
                        if (graph == manual && graph.output().bindingChanges(choices)) {
                            graph = graph.copy();
                            derivedGraphs.put(manual, graph);
                        }
                        graph.output().bind(choices);
                    });
        }
    }

    boolean refresh(LogicGraph g) {
        boolean changed = false;
        var used = g.connections();
        for (var n : g.nodes)
            if (n.op == Op.READ
                    && (n.reader != null || !n.extra.isEmpty())
                    && (n.merged || StateReader.of(p, n) == StateReader.SIGNAL))
                changed |= StateReader.sync(p, g, n, used);
        return changed;
    }

    private void bench(String owner, CombinationTemplate t, boolean root) {
        var children = new LinkedHashMap<String, Link>();
        for (var e : t.roles.entrySet()) {
            var r = e.getValue();
            var target = root ? e.getKey() : InterlockingPlan.key(owner + ":" + e.getKey());
            p.objects.put(target, new Device(target, r.kind(), "", r.name(), null));
            children.put(e.getKey(), new Link(target, t.searches.contains(e.getKey())));
            if (t.interfaces.containsKey(e.getKey()))
                stubs.put(target, t.interfaces.get(e.getKey()));
            if (r.kind() == Kind.SIGNAL) {
                var list = t.samples.get(e.getKey());
                if (list == null)
                    list =
                            RoleUsage.inspect(t, root ? edits.graphs : t.graphs, e.getKey())
                                    .inferredLamps();
                samples.put(target, list);
            }
            if (r.kind() == Kind.COMBINATION && !t.interfaces.containsKey(e.getKey()))
                bench(target, template(r.template()), false);
        }
        instances.put(owner, new Instance(t.uuid, children));
    }

    void prepare(boolean normalize) {
        samples.clear();
        stubs.clear();
        inherited.clear();
        inheritedMembers.clear();
        controlled.clear();
        instances.clear();
        controllers.clear();
        inputs.clear();
        drivers.clear();
        bindingPins.clear();
        missing.clear();
        if (edits.draft != null) {
            var t = edits.draft;
            var lib = new LinkedHashMap<>(edits.templates);
            lib.put(t.uuid, t);
            collect(t.uuid, lib);
            p.objects.put(SELF, new Device(SELF, Kind.COMBINATION, "", t.name, null));
            bench(SELF, t, true);
        } else {
            edits.instances.forEach(
                    (id, instance) ->
                            instances.put(
                                    id,
                                    normalize
                                            ? instance
                                            : new Instance(
                                                    instance.template(),
                                                    new LinkedHashMap<>(instance.children()))));
            for (var id : edits.templates.keySet()) collect(id, edits.templates);
        }
        if (edits.draft == null) refreshSearches();
        var visited = new HashSet<String>();
        for (var id : instances.keySet()) checkLinks(id, new HashSet<>(), visited);
    }

    public String master(String owner) {
        var i = instances.get(owner);
        if (i == null) return "";
        var t = template(i.template());
        if (t.master.isEmpty()) return "";
        return i.children().getOrDefault(t.master, Link.pending()).target();
    }

    private boolean activeOutput(String owner, Instance i, CombinationTemplate t, String role) {
        return !i.children().getOrDefault(role, Link.pending()).reference()
                && !(role.equals(t.master) && edits.detachedOutputs.contains(owner));
    }

    private RoleUsage usage(String owner, String slot) {
        var i = instances.get(owner);
        var t = template(i.template());
        var active = new LinkedHashMap<String, LogicGraph>();
        t.graphs.forEach(
                (path, graph) -> {
                    var page = Page.parse(path);
                    if (page.owner().equals(SELF) || activeOutput(owner, i, t, page.owner()))
                        active.put(path, graph);
                });
        return RoleUsage.inspect(active, edits.boards.getOrDefault(owner, t.board), slot);
    }

    public List<String> candidates(String owner, String slot, boolean local) {
        var instance = instances.get(owner);
        var t = template(instance.template());
        var role = t.roles.get(slot);
        var spec = t.interfaces.get(slot);
        var usage = usage(owner, slot);
        String host = master(owner);
        String scope = t.opposite.contains(slot) ? edits.paired.getOrDefault(host, "") : host;
        if (local && scope.isEmpty()) return List.of();
        return p.objects.keySet().stream()
                .filter(id -> !id.equals(owner) && accepts(role, id))
                .filter(id -> spec == null || spec.matches(p, id, usage))
                .filter(id -> role.kind() != Kind.SIGNAL || usage.acceptsSignal(p, id))
                .filter(
                        id ->
                                !local
                                        || scope.equals(
                                                role.kind() == Kind.COMBINATION ? master(id) : id))
                .toList();
    }

    private void refreshSearches() {
        instances.forEach(
                (owner, i) ->
                        i.children()
                                .replaceAll(
                                        (slot, link) -> {
                                            if (!link.search()) return link;
                                            if (template(i.template()).parentRole.equals(slot)) {
                                                for (var e : instances.entrySet())
                                                    for (var entry :
                                                            e.getValue().children().entrySet()) {
                                                        var child = entry.getValue();
                                                        if (!child.reference()
                                                                && child.target().equals(owner)
                                                                && !template(
                                                                                e.getValue()
                                                                                        .template())
                                                                        .master
                                                                        .equals(entry.getKey()))
                                                            return Link.search(e.getKey());
                                                    }
                                                return Link.search("");
                                            }
                                            var match = candidates(owner, slot, true);
                                            return Link.search(
                                                    match.size() == 1
                                                            ? match.getFirst()
                                                            : match.contains(link.target())
                                                                    ? link.target()
                                                                    : "");
                                        }));
    }

    private void checkLinks(String id, Set<String> stack, Set<String> visited) {
        if (visited.contains(id)) return;
        if (!stack.add(id)) throw new IllegalArgumentException("组合循环引用 " + p.name(id));
        var instance = instances.get(id);
        var t = template(instance.template());
        if (t == null || !p.objects.containsKey(id) || p.objects.get(id).kind() != Kind.COMBINATION)
            throw new IllegalArgumentException("缺少组合实例或模板");
        if (!instance.children().keySet().equals(t.roles.keySet()))
            throw new IllegalArgumentException("请先匹配组合角色 " + t.name);
        for (var e : instance.children().entrySet()) {
            var role = t.roles.get(e.getKey());
            var link = e.getValue();
            var child = link.target();
            var d = p.objects.get(child);
            if (d == null) {
                missing.add(p.name(id) + " · " + role.name() + " [待绑定]");
                continue;
            }
            var spec = t.interfaces.get(e.getKey());
            if (spec != null
                    && edits.draft == null
                    && !spec.matches(p, child, usage(id, e.getKey())))
                missing.add(p.name(id) + " · " + role.name() + " 接口不匹配");
            if (!accepts(role, child)) throw new IllegalArgumentException("角色类型不符 " + role.name());
            boolean master = e.getKey().equals(t.master);
            if (master && link.reference()) throw new IllegalArgumentException("宿主不能同时是引用");
            if (!link.reference()
                    && (!master
                            || !edits.detachedOutputs.contains(id)
                                    && t.graphs.containsKey(new Page(e.getKey(), "output").id()))) {
                if (p.plan.external.contains(child)) throw new IllegalArgumentException("邻端只读");
                if (controllers.putIfAbsent(child, new Page(id, e.getKey())) != null)
                    throw new IllegalArgumentException(p.name(child) + " 已被接管");
            }
            if (!master && !link.reference() && instances.containsKey(child))
                checkLinks(child, stack, visited);
        }
        stack.remove(id);
        visited.add(id);
    }

    public boolean accepts(Role r, String id) {
        var d = p.objects.get(id);
        return d != null
                && r.kind() == d.kind()
                && !p.partWays.containsKey(id)
                && (r.kind() != Kind.COMBINATION
                        || r.template().isEmpty()
                        || instances.containsKey(id)
                                && instances.get(id).template().equals(r.template()));
    }

    public boolean visible(String target) {
        return edits.draft == null || target.equals(SELF) || edits.draft.roles.containsKey(target);
    }

    static String address(String owner, Instance i, String local) {
        if (local.equals(SELF)) return owner;
        var r = i.children().get(local);
        if (r == null) throw new IllegalArgumentException("无此角色 " + local);
        return r.bound() ? r.target() : "pending:" + owner + ":" + local;
    }

    String mapped(String owner, String role, String port) {
        if (edits.draft != null) return port;
        var i = instances.get(owner);
        if (i == null) return port;
        var spec = template(i.template()).interfaces.get(role);
        if (spec == null) return port;
        return spec.resolve(p, address(owner, i, role)).getOrDefault(port, "missing:" + port);
    }

    void resolve() {
        stubs.forEach((slot, spec) -> spec.bench(p, slot));
        // The enclosing role wins over the object's ordinary defaults and local edits.
        for (boolean override : List.of(false, true)) {
            for (var e : instances.entrySet()) {
                String owner = e.getKey();
                if (edits.draft != null && owner.equals(SELF)) continue;
                var i = e.getValue();
                var t = template(i.template());
                var pages = new LinkedHashSet<>(t.definitions.keySet());
                pages.addAll(t.graphs.keySet());
                pages.addAll(t.inputs.keySet());
                for (var path : pages) {
                    var local = Page.parse(path);
                    if (override == local.owner().equals(SELF)) continue;
                    if (override && !activeOutput(owner, i, t, local.owner())) continue;
                    String target = address(owner, i, local.owner());
                    if (!p.objects.containsKey(target)) continue;
                    var page = new Page(target, local.member());
                    if (override) {
                        if (p.sectionOf.containsKey(target))
                            throw new IllegalArgumentException(p.name(target) + " 由信号区段统一发码");
                        controlled.add(page);
                    }
                    var m = t.definitions.get(path);
                    if (m != null) inheritedMembers.put(page, m);
                    var input = t.inputs.get(path);
                    if (input != null) {
                        inputs.put(page.id(), input);
                    }
                    var graph = t.graphs.get(path);
                    if (graph != null) {
                        var effective = graph.copy();
                        for (var n : effective.nodes)
                            if (n.op.sink() || n.op == Op.READ) {
                                if (n.op == Op.READ) {
                                    n.port = mapped(owner, n.target, n.port);
                                    n.extra.replaceAll(
                                            (pin, state) -> mapped(owner, n.target, state));
                                }
                                if (n.op == Op.BIND)
                                    n.bindings.replaceAll(
                                            pin -> mapped(owner, n.port.substring(1), pin));
                                n.target = address(owner, i, n.target);
                            }
                        inherited.put(page, effective);
                    }
                }
            }
        }
        edits.inputs.forEach(
                (key, pin) -> {
                    if (canEdit(Page.parse(key))) inputs.put(key, pin);
                });
        inheritedMembers.forEach(
                (page, m) -> {
                    if (!edits.removed.contains(page.id()) || controlled.contains(page))
                        p.install(page, m);
                });
    }

    void bindings() {
        var incoming = new LinkedHashMap<Page, InputCircuit>();
        for (var entry : instances.entrySet()) {
            String owner = entry.getKey();
            var instance = entry.getValue();
            for (var e : instance.children().entrySet()) {
                var target = e.getValue().target();
                if (!p.objects.containsKey(target)) continue;
                var page = new Page(owner, binding(e.getKey()));
                // The library can express multiple role outputs in one template graph.
                // Resolve them to the actual receiving pins before installing any pages.
                // Explicitly authored role drawings still belong to their author.
                if ((edits.generatedAreas.containsKey(owner) || edits.blockCabinet)
                        && !edits.graphs.containsKey(page.id())) {
                    var graph = inherited.remove(page);
                    if (graph != null) collectInputs(target, graph, incoming);
                    continue;
                }
                var choices = pins(target);
                var spec = template(instance.template()).interfaces.get(e.getKey());
                if (spec != null)
                    choices.values()
                            .removeIf(
                                    in ->
                                            spec.required.get(in.id())
                                                    != CombinationInterface.Type.INPUT);
                var keys =
                        choices.entrySet().stream()
                                .filter(pin -> !pin.getValue().hidden())
                                .map(Map.Entry::getKey)
                                .toList();
                if (keys.isEmpty()
                        && !inherited.containsKey(page)
                        && !edits.graphs.containsKey(page.id())) continue;
                var role = template(instance.template()).roles.get(e.getKey());
                p.install(
                        page,
                        new Member(
                                page.member(),
                                page.member(),
                                role.name() + " · 输入绑定",
                                Op.BIND,
                                true));
                bindingPins.put(page, choices);
                for (var key : keys)
                    drivers.computeIfAbsent(new Page(target, key), k -> new ArrayList<>())
                            .add(page);
            }
        }
        incoming.forEach((pin, circuit) ->
                inherited.put(pin, circuit.finish(pin, inputs.get(pin.id()).all())));
        inputs.forEach((id, input) -> {
            if (input.hidden()) return;
            var page = Page.parse(id);
            if (!inherited.containsKey(page) && !edits.graphs.containsKey(id)) return;
            p.install(page, new Member(page.member(), input.id(), input.name(), Op.RESULT, true, RelayKind.VIRTUAL));
            drivers.computeIfAbsent(page, k -> new ArrayList<>()).add(page);
        });
    }

    private void collectInputs(String target, LogicGraph graph, Map<Page, InputCircuit> incoming) {
        var out = graph.output();
        for (int i = 0; i < out.bindings.size(); i++) {
            int source = out.sources.get(i);
            if (source == 0) continue;
            var page = new Page(target, out.bindings.get(i));
            var input = inputs.get(page.id());
            if (input == null) {
                missing.add(p.name(target) + " · 缺少输入 " + page.member());
            } else if (!input.hidden() && !edits.graphs.containsKey(page.id())) {
                incoming.computeIfAbsent(page, k -> new InputCircuit()).add(graph, source);
            }
        }
    }

    public Map<String, Input> pins(String owner) {
        var list = new LinkedHashMap<String, Input>();
        inputs.forEach(
                (k, v) -> {
                    if (k.startsWith(owner + "/")) list.put(Page.parse(k).member(), v);
                });
        return list;
    }

    boolean acceptsInput(Page page, String key) {
        var input = bindingPins.getOrDefault(page, Map.of()).get(key);
        return input != null && !input.hidden();
    }

    public List<String> publicPins(String owner) {
        return pins(owner).entrySet().stream()
                .filter(e -> !e.getValue().hidden())
                .map(Map.Entry::getKey)
                .toList();
    }

    public Page input(String owner, String code, String name, boolean all, boolean initial) {
        var page = new Page(owner, "#" + UUID.randomUUID());
        changeInput(page, new Input(code, name, all, initial, false));
        return page;
    }

    public void changeInput(Page page, Input value) {
        if (!canEdit(page)
                || p.fields(page.owner()).stream().anyMatch(m -> !m.key().equals(page.member()) && m.id().equals(value.id()))
                || pins(page.owner()).entrySet().stream()
                        .anyMatch(
                                e ->
                                        !e.getKey().equals(page.member())
                                                && e.getValue().id().equals(value.id())))
            throw new IllegalArgumentException("输入已接管或 ID 重复");
        edits.inputs.put(page.id(), value);
        p.normalize();
    }

    public boolean canEdit(Page page) {
        if (edits.draft != null) {
            var role = edits.draft.roles.get(page.owner());
            return page.owner().equals(SELF) || role != null && page.member().equals("output");
        }
        // Instance wiring stays editable. Logic supplied by the template is edited once
        // on the definition. Only a device output can be replaced by its owner.
        if (controlled.contains(page)) return false;
        return !inheritedMembers.containsKey(page)
                && (!inherited.containsKey(page) || page.member().startsWith("!") || inputs.containsKey(page.id()));
    }

    String scope(Page page) {
        if (controlled.contains(page)) return controllers.get(page.owner()).owner();
        if (edits.draft != null
                && page.member().equals("output")
                && edits.draft.roles.containsKey(page.owner())) return SELF;
        return page.owner();
    }

    public String origin(Page page) {
        if (controlled.contains(page)) return "接管";
        if (edits.graphs.containsKey(page.id()) || edits.inputs.containsKey(page.id())) return "本地";
        if (inherited.containsKey(page) || inheritedMembers.containsKey(page)) return "模板";
        return "默认";
    }

    public LogicGraph graph(Page page) {
        synchronized (graphLock) {
            var manual = edits.graphs.get(page.id());
            var graph =
                    manual != null && canEdit(page)
                            ? derivedGraphs.getOrDefault(manual, manual)
                            : inherited.get(page);
            var choices = bindingPins.get(page);
            if (choices != null) {
                if (graph == null) {
                    graph = new LogicGraph();
                    graph.add(Op.BIND, page.owner(), page.member(), 240, 40);
                    graph.output().bind(choices);
                    inherited.put(page, graph);
                } else if (graph == manual && graph.output().bindingChanges(choices)) {
                    graph = graph.copy();
                    graph.output().bind(choices);
                    derivedGraphs.put(manual, graph);
                } else if (graph.output().bindingChanges(choices)) {
                    graph.output().bind(choices);
                }
            }
            return graph;
        }
    }

    public void detach(String child) {
        var owner = controllers.get(child);
        if (owner == null || edits.draft != null)
            throw new IllegalArgumentException("请选择工程中被接管的对象");
        for (var page : controlled)
            if (page.owner().equals(child)) {
                if (inherited.containsKey(page)) edits.graphs.put(page.id(), inherited.get(page));
                edits.removed.remove(page.id());
            }
        if (master(owner.owner()).equals(child)) edits.detachedOutputs.add(owner.owner());
        else
            edits.instances
                    .get(owner.owner())
                    .children()
                    .put(owner.member(), new Link(child, true));
        p.normalize();
    }

    public void install(Pack pack, boolean update) {
        if (update) {
            update(pack, Map.of());
            return;
        }
        var copy = new LinkedHashMap<>(edits.templates);
        pack.checked()
                .templates()
                .forEach(
                        (id, t) -> {
                            if (!copy.containsKey(id)) copy.put(id, t.copy());
                        });
        replace(copy, new LinkedHashMap<>(edits.instances), new LinkedHashMap<>(edits.groups));
    }

    // Match by stable role key. Only new sockets need a decision from the station designer.
    public Map<String, Set<String>> unassigned(CombinationTemplate t) {
        Map<String, Set<String>> result = new LinkedHashMap<>();
        edits.instances.forEach(
                (id, i) -> {
                    if (!i.template().equals(t.uuid)) return;
                    var missingRoles = new LinkedHashSet<>(t.roles.keySet());
                    missingRoles.removeAll(i.children().keySet());
                    if (!missingRoles.isEmpty()) result.put(id, missingRoles);
                });
        return result;
    }

    public void update(Pack pack, Map<String, Link> choices) {
        var lib = new LinkedHashMap<>(edits.templates);
        pack.checked()
                .templates()
                .forEach(
                        (id, t) -> {
                            if (!lib.containsKey(id) || id.equals(pack.root()))
                                lib.put(id, t.copy());
                        });
        var all = new LinkedHashMap<>(edits.instances);
        var groups = new LinkedHashMap<>(edits.groups);
        var t = lib.get(pack.root());
        for (var e : edits.instances.entrySet()) {
            var i = e.getValue();
            if (!i.template().equals(t.uuid)) continue;
            var id = e.getKey();
            var children = new LinkedHashMap<String, Link>();
            for (var slot : t.roles.entrySet()) {
                var role = slot.getKey();
                var link = i.children().get(role);
                if (link == null && t.searches.contains(role)) link = Link.search("");
                if (link == null)
                    link =
                            assign(
                                    lib,
                                    all,
                                    groups,
                                    p.name(id),
                                    choices,
                                    id + "/" + role,
                                    slot.getValue());
                children.put(role, link);
            }
            all.put(id, new Instance(t.uuid, children));
        }
        replace(lib, all, groups);
    }

    public String instantiate(Pack pack, String name, Map<String, Link> choices) {
        if (name.isBlank()) throw new IllegalArgumentException("请输入实例名");
        var lib = new LinkedHashMap<>(edits.templates);
        pack.checked().templates().forEach((k, t) -> lib.computeIfAbsent(k, a -> t.copy()));
        var all = new LinkedHashMap<>(edits.instances);
        var groups = new LinkedHashMap<>(edits.groups);
        String id = instantiate(lib, all, groups, pack.root(), name, choices, "");
        replace(lib, all, groups);
        return id;
    }

    private String instantiate(
            Map<String, CombinationTemplate> lib,
            Map<String, Instance> all,
            Map<String, Group> groups,
            String key,
            String name,
            Map<String, Link> choices,
            String prefix) {
        var t = lib.get(key);
        String id = UUID.randomUUID().toString();
        var children = new LinkedHashMap<String, Link>();
        for (var e : t.roles.entrySet()) {
            String path = prefix + e.getKey();
            var link =
                    t.searches.contains(e.getKey()) && !choices.containsKey(path)
                            ? Link.search("")
                            : assign(lib, all, groups, name, choices, path, e.getValue());
            children.put(e.getKey(), link);
        }
        all.put(id, new Instance(key, children));
        groups.put(id, new Group(Kind.COMBINATION, name, new LinkedHashSet<>()));
        return id;
    }

    private Link assign(
            Map<String, CombinationTemplate> lib,
            Map<String, Instance> all,
            Map<String, Group> groups,
            String name,
            Map<String, Link> choices,
            String path,
            Role r) {
        Link link = choices.get(path);
        if (link == null && choices.keySet().stream().noneMatch(s -> s.startsWith(path + "/")))
            return Link.pending();
        if (r.kind() == Kind.COMBINATION && (link == null || link.target().isEmpty())) {
            String next =
                    instantiate(
                            lib,
                            all,
                            groups,
                            r.template(),
                            name + " · " + r.name(),
                            choices,
                            path + "/");
            link = new Link(next, link != null && link.reference());
        }
        if (link == null
                || link.target().isEmpty()
                || !groups.containsKey(link.target()) && !p.objects.containsKey(link.target()))
            throw new IllegalArgumentException("请选择 " + r.name());
        return link;
    }

    public String create(Pack pack, String folder) {
        String title = pack.main().name;
        Set<String> names = new HashSet<>();
        p.objects.keySet().forEach(id -> names.add(p.name(id)));
        for (int n = 2; names.contains(title); n++) title = pack.main().name + " " + n;
        String id = instantiate(pack, title, Map.of());
        if (edits.folders.containsKey(folder)) edits.placement.put(id, folder);
        return id;
    }

    public void rebind(String owner, String slot, Link link) {
        var all = new LinkedHashMap<>(edits.instances);
        var instance = all.get(owner);
        var refs = new LinkedHashMap<>(instance.children());
        if (link.bound() && !p.objects.containsKey(link.target()) || !refs.containsKey(slot))
            throw new IllegalArgumentException("目标不存在");
        var old = refs.get(slot);
        var spec = template(instance.template());
        if (spec.parentRole.equals(slot)) throw new IllegalArgumentException("Parent 由从属关系确定");
        if (spec.master.equals(slot)) {
            var m = p.bus.mount(owner);
            if (m != null && !m.host.equals(link.target()))
                throw new IllegalArgumentException("请在总线图上移动宿主");
            link = new Link(link.target(), false);
        }
        if (link.bound()
                && spec.interfaces.containsKey(slot)
                && !spec.interfaces.get(slot).matches(p, link.target(), usage(owner, slot)))
            throw new IllegalArgumentException("公开接口不符");
        if (spec.searches.contains(slot) && !link.reference()) link = new Link(link.target(), true);
        if (!spec.master.equals(slot)
                && old.bound()
                && old.target().equals(link.target())
                && !old.reference()
                && link.reference()) {
            detach(old.target());
            return;
        }
        refs.put(slot, link);
        all.put(owner, new Instance(instance.template(), refs));
        replace(new LinkedHashMap<>(edits.templates), all, new LinkedHashMap<>(edits.groups));
    }

    // Validate the complete candidate first. Failed nested assignments leave no partial objects.
    private void replace(
            Map<String, CombinationTemplate> lib,
            Map<String, Instance> all,
            Map<String, Group> groups) {
        var next = edits.copy();
        next.templates.clear();
        next.templates.putAll(lib);
        next.instances.clear();
        next.instances.putAll(all);
        next.groups.clear();
        next.groups.putAll(groups);
        new InterlockingProject(p.available, next.copy());
        edits.templates.clear();
        edits.templates.putAll(lib);
        edits.instances.clear();
        edits.instances.putAll(all);
        edits.groups.clear();
        edits.groups.putAll(groups);
        p.normalize();
    }
}
