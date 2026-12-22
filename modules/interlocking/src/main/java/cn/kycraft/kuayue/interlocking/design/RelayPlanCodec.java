package cn.kycraft.kuayue.interlocking.design;

import com.google.gson.*;

import net.minecraft.nbt.CompoundTag;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Versioned compiler-product format, separate from editable project and live state. */
final class RelayPlanCodec {
    static final int VERSION = 4;
    private static final Gson JSON =
            new GsonBuilder()
                    .enableComplexMapKeySerialization()
                    .registerTypeHierarchyAdapter(GraphType.class, new Shapes())
                    .create();

    private RelayPlanCodec() {}

    static CompoundTag encode(RelayPlan plan) {
        var root = new CompoundTag();
        root.putInt("Version", VERSION);
        root.putByteArray(
                "Definition", JSON.toJson(plan.definition()).getBytes(StandardCharsets.UTF_8));
        var source = plan.source();
        if (!source.isEmpty()) root.put("Source", source);
        return root;
    }

    static RelayPlan decode(CompoundTag root) {
        if (root.getInt("Version") != VERSION)
            throw new IllegalArgumentException(
                    "Unsupported compiled interlocking version " + root.getInt("Version"));
        if (root.getByteArray("Definition").length == 0
                || root.getByteArray("Definition").length > 32 << 20)
            throw new IllegalArgumentException("Invalid compiled definition size");
        try {
            var definition =
                    Objects.requireNonNull(
                            JSON.fromJson(
                                    new String(
                                            root.getByteArray("Definition"),
                                            StandardCharsets.UTF_8),
                                    RelayPlan.Definition.class));
            validate(definition);
            TerminalPorts.validate(definition);
            if (root.contains("Source")) {
                var project = DesignFiles.decode(root.getCompound("Source"));
                require(
                        project.sheets.stream()
                                .map(s -> s.id())
                                .toList()
                                .equals(
                                        definition.sheets().stream()
                                                .map(RelayPlan.Sheet::id)
                                                .toList()),
                        "managed source");
                if (!definition.sites().keySet().equals(project.objects.keySet()))
                    throw new IllegalArgumentException("现场对象与设计源不符");
                for (var entry : project.station.ends.entrySet()) {
                    var gate = entry.getKey();
                    var site = definition.sites().get(gate);
                    require(
                            project.plan.signals.get(gate).equals(site.gate())
                                    && project.station.profile(gate).equals(site.profile()),
                            "station wiring");
                }
                if (!project.edits.externalBindings.isEmpty()
                        || !definition.externalReads().isEmpty()
                        || !definition.externalWrites().isEmpty()) {
                    var check = new RelayCompiler(project);
                    require(
                            check.externalReads.equals(definition.externalReads())
                                    && check.externalWrites.equals(definition.externalWrites())
                                    && check.axleBindings.equals(definition.axleBindings()),
                            "source ports");
                }
            }
            return new RelayPlan(definition, root.getCompound("Source"));
        } catch (RuntimeException invalid) {
            throw new IllegalArgumentException("Invalid compiled relay definition", invalid);
        }
    }

    private static void require(boolean valid, String field) {
        if (!valid) throw new IllegalArgumentException("Invalid compiled " + field);
    }

    private static void validate(RelayPlan.Definition d) {
        require(
                d.racks() >= 1 && d.racks() <= 100000 && d.sockets().size() <= 100000,
                "installation size");
        for (var map :
                List.of(
                        d.coils(),
                        d.outputs(),
                        d.logic(),
                        d.supply(),
                        d.counts(),
                        d.uses(),
                        d.departures(),
                        d.indicators(),
                        d.rackOf(),
                        d.sites(),
                        d.schemas(),
                        d.recipients(),
                        d.panelElements(),
                        d.names(),
                        d.titles(),
                        d.codes(),
                        d.hosts(),
                        d.externalReads()))
            for (var entry : map.entrySet()) {
                Objects.requireNonNull(entry.getKey());
                Objects.requireNonNull(entry.getValue());
            }
        Objects.requireNonNull(d.externalWrites(), "externalWrites");
        Objects.requireNonNull(d.axleBindings(), "axleBindings");
        require(d.schemas().keySet().equals(d.sites().keySet()), "object schemas");
        d.sites()
                .forEach(
                        (id, site) -> {
                            require(
                                    id.equals(site.device().id()) && site.device().kind() != null,
                                    "site identity");
                            Objects.requireNonNull(site.ends());
                        });
        d.rackOf()
                .forEach(
                        (owner, rack) ->
                                require(
                                        d.sites().containsKey(owner)
                                                && rack >= 0
                                                && rack < d.racks(),
                                        "rack reference"));
        var addresses = new HashSet<String>();
        var copies = new HashMap<InterlockingProject.Page, Integer>();
        for (int i = 0; i < d.sockets().size(); i++) {
            var socket = d.sockets().get(i);
            require(
                    socket.index() == i
                            && socket.rack() >= 0
                            && socket.rack() < d.racks()
                            && socket.layer() >= 1
                            && socket.layer() <= RelayPlan.LAYERS
                            && socket.hole() >= 1
                            && socket.hole() <= RelayPlan.HOLES
                            && socket.type() != null
                            && socket.label() != null
                            && addresses.add(
                                    socket.rack() + "/" + socket.layer() + "/" + socket.hole())
                            && d.coils().containsKey(socket.page())
                            && Objects.equals(d.rackOf().get(socket.page().owner()), socket.rack())
                            && socket.copy() == copies.getOrDefault(socket.page(), 0),
                    "socket address or copy");
            copies.merge(socket.page(), 1, Integer::sum);
        }
        require(copies.keySet().equals(d.coils().keySet()), "coil sockets");
        d.counts()
                .forEach(
                        (page, count) ->
                                require(
                                        d.coils().containsKey(page) && count >= 0,
                                        "contact count"));
        d.uses()
                .forEach(
                        (page, uses) -> {
                            require(d.coils().containsKey(page), "contact source");
                            uses.forEach(use -> page(d, use));
                        });
        require(
                Collections.disjoint(d.coils().keySet(), d.outputs().keySet())
                        && Collections.disjoint(d.coils().keySet(), d.logic().keySet())
                        && Collections.disjoint(d.outputs().keySet(), d.logic().keySet())
                        && Collections.disjoint(d.externalReads().keySet(), d.coils().keySet())
                        && Collections.disjoint(d.externalReads().keySet(), d.outputs().keySet())
                        && Collections.disjoint(d.externalReads().keySet(), d.logic().keySet()),
                "page definitions");
        d.externalReads()
                .forEach(
                        (key, read) -> {
                            page(d, key);
                            require(key.equals(read.page()), "external read identity");
                            channel(read.channel());
                            if (read.channel().local() != null) {
                                var local = read.channel().local();
                                if (local.port().isLineSide()) lineTerminal(d, read.channel());
                                else terminal(d, read.channel());
                                boolean expectedLinked = local.port() != ChannelKey.Port.DIR;
                                require(
                                        read.requireLinked() == expectedLinked
                                                && local.direction() == ChannelKey.Direction.RX,
                                        "terminal RX");
                            }
                        });
        for (var write : d.externalWrites()) {
            Objects.requireNonNull(write, "external write");
            channel(write.channel());
            if (write.channel().local() != null) {
                var local = write.channel().local();
                if (local.port().isLineSide()) {
                    lineTerminal(d, write.channel());
                    var dev = write.terminalDevice();
                    String tid = local.terminalId().toString();
                    boolean okDevice =
                            d.terminals().contains(tid)
                                    ? tid.equals(dev)
                                            || (d.sites().containsKey(dev)
                                                    && d.sites().get(dev).device().kind()
                                                            == cn.kycraft.kuayue.interlocking.plan
                                                                    .InterlockingPlan.Kind.TRACK)
                                    : d.sites().containsKey(dev)
                                            && d.sites().get(dev).device().kind()
                                                    == cn.kycraft.kuayue.interlocking.plan
                                                            .InterlockingPlan.Kind.TRACK;
                    require(
                            local.direction() == ChannelKey.Direction.TX && okDevice,
                            "line-side terminal TX");
                } else {
                    terminal(d, write.channel());
                    require(
                            local.direction() == ChannelKey.Direction.TX
                                    && local.terminalId().toString().equals(write.terminalDevice()),
                            "terminal TX");
                }
            }
            require(
                    write.sourceOwner() != null && d.sites().containsKey(write.sourceOwner()),
                    "external write source");
            require(
                    write.terminalDevice() != null
                            && (write.terminalDevice().isEmpty()
                                    || d.sites().containsKey(write.terminalDevice())),
                    "external write terminal");
            expression(d, write.expr());
        }
        for (var axle : d.axleBindings()) {
            Objects.requireNonNull(axle, "axle binding");
            channel(axle.channel());
            require(
                    axle.deviceId() != null && d.sites().containsKey(axle.deviceId()),
                    "axle device");
            page(d, axle.healthyPage());
            page(d, axle.clearPage());
            page(d, axle.occupiedPage());
            var port = axle.channel().local();
            require(
                    port != null
                            && port.port() == ChannelKey.Port.AXLE
                            && port.terminalId().toString().equals(axle.deviceId())
                            && d.sites().get(axle.deviceId()).device().kind()
                                    == cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind
                                            .TERMINAL,
                    "axle terminal");
            var local = terminal(d, axle.channel());
            var wiring = local.gate().terminal();
            require(
                    local.profile().axle()
                            && wiring.head() != null
                            && wiring.head().id().equals(axle.headId())
                            && wiring.intoPositive() == axle.intoIntervalPositive(),
                    "axle head");
            require(
                    axle.healthyPage().member().equals("#axleHealthy")
                            && axle.clearPage().member().equals("#axleClear")
                            && axle.occupiedPage().member().equals("#axleOccupied")
                            && axle.resetCmdPage().member().equals("@RST_CMD")
                            && List.of(axle.clearPage(), axle.occupiedPage(), axle.resetCmdPage())
                                    .stream()
                                    .allMatch(x -> x.owner().equals(axle.healthyPage().owner())),
                    "axle inputs");
            page(d, axle.resetCmdPage());
        }
        d.coils().forEach((key, winding) -> winding(d, key, winding, true));
        d.outputs().forEach((key, winding) -> winding(d, key, winding, false));
        d.logic()
                .forEach(
                        (key, expr) -> {
                            page(d, key);
                            expression(d, expr);
                        });
        d.supply()
                .forEach(
                        (source, expr) -> {
                            source(d, source);
                            expression(d, expr);
                        });
        var edges = d.network().edges();
        edges.forEach(
                (from, paths) -> {
                    page(d, from);
                    for (var path : paths) {
                        require(edges.containsKey(path.to()), "network endpoint");
                        if (path.control() != null)
                            require(d.supply().containsKey(path.control()), "contact control");
                    }
                });
        d.network()
                .feeds()
                .forEach(
                        (at, sources) -> {
                            require(edges.containsKey(at), "feed endpoint");
                            sources.forEach(
                                    source ->
                                            require(d.supply().containsKey(source), "feed source"));
                        });
        var terminalIds = new HashSet<String>();
        for (var id : d.terminals())
            require(d.sites().containsKey(id) && terminalIds.add(id), "terminal identity");
        d.recipients()
                .forEach(
                        (id, recipients) -> {
                            require(d.sites().containsKey(id), "recipient owner");
                            recipients.forEach(
                                    target ->
                                            require(
                                                    d.sites().containsKey(target),
                                                    "recipient target"));
                        });
        d.indicators()
                .forEach(
                        (id, pages) -> {
                            require(d.sites().containsKey(id), "indicator owner");
                            pages.forEach(page -> page(d, page));
                        });
        d.departures()
                .forEach(
                        (id, display) -> {
                            require(
                                    d.sites().containsKey(id)
                                            && display.directions() >= 0
                                            && display.directions() <= 7,
                                    "departure display");
                            display.indicated()
                                    .forEach(
                                            page ->
                                                    require(
                                                            display.exits().containsKey(page),
                                                            "departure direction"));
                            display.exits()
                                    .forEach(
                                            (page, target) -> {
                                                page(d, page);
                                                require(
                                                        d.sites().containsKey(target),
                                                        "departure target");
                                            });
                        });
        d.panelElements()
                .forEach(
                        (id, element) ->
                                require(
                                        d.sites().containsKey(id)
                                                && element.role() != null
                                                && element.name() != null,
                                        "panel element"));
        for (var panel : d.panels()) {
            require(panel.columns() > 0 && panel.rows() > 0, "panel dimensions");
            panel.elements()
                    .forEach(
                            (id, element) ->
                                    require(
                                            element.equals(d.panelElements().get(id)),
                                            "panel binding"));
        }
        var sheetIds = new HashSet<UUID>();
        for (var sheet : d.sheets())
            require(
                    sheet.id() != null && sheet.name() != null && sheetIds.add(sheet.id()),
                    "sheet identity");
    }

    static RelayPlan.Site lineTerminal(RelayPlan.Definition d, ChannelKey channel) {
        var id = channel.local().terminalId();
        return d.sites().values().stream()
                .filter(
                        s ->
                                s.gate() != null
                                        && s.gate().entry()
                                        && s.gate().terminal() != null
                                        && s.gate().terminal().id().equals(id))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Invalid compiled line-side terminal"));
    }

    static RelayPlan.Site terminal(RelayPlan.Definition d, ChannelKey channel) {
        var id = channel.local().terminalId();
        var site =
                d.sites().values().stream()
                        .filter(
                                s ->
                                        s.gate() != null
                                                && s.gate().terminal() != null
                                                && s.gate().terminal().id().equals(id))
                        .findFirst()
                        .orElseThrow();
        require(
                site.profile() != null
                        && site.profile().problem().isEmpty()
                        && site.profile().outside()
                        && d.terminals().contains(id.toString()),
                "terminal profile");
        return site;
    }

    private static void channel(ChannelKey channel) {
        if (channel != null && channel.local() != null) return;
        require(
                channel != null
                        && channel.dimension() != null
                        && !channel.dimension().isBlank()
                        && channel.boundary() != null
                        && !channel.boundary().isBlank()
                        && channel.slot() != null
                        && !channel.slot().isBlank(),
                "external channel");
    }

    private static void page(RelayPlan.Definition d, InterlockingProject.Page page) {
        require(
                page != null
                        && d.sites().containsKey(page.owner())
                        && page.member() != null
                        && !page.member().isEmpty(),
                "page reference");
    }

    private static void source(RelayPlan.Definition d, CircuitNetwork.Source source) {
        require(
                source != null
                        && d.sites().containsKey(source.owner())
                        && source.circuit() != null
                        && !source.circuit().isEmpty()
                        && source.node() > 0,
                "digital source");
    }

    private static void winding(
            RelayPlan.Definition d,
            InterlockingProject.Page key,
            RelayPlan.Winding winding,
            boolean coil) {
        page(d, key);
        require(key.equals(winding.page()), "winding identity");
        var out = winding.out();
        var op = out.op();
        require(
                op != null
                        && out.conflict() != null
                        && out.setDelayTicks() >= 0
                        && out.resetDelayTicks() >= 0,
                "winding parameters");
        require(
                coil
                        ? op == LogicGraph.Op.STATE || op == LogicGraph.Op.RESULT
                        : op == LogicGraph.Op.POINTS || op.rules(),
                "winding operation");
        int rows = op.rules() ? out.rules().size() : op.inputs;
        require(winding.rows().size() == rows && out.labels().size() == rows, "winding inputs");
        if (op.rules()) {
            out.outputType();
            for (var rule : out.rules())
                require(
                        rule.key() != null && rule.band() != null && rule.code() != null,
                        "output rule");
        }
        winding.rows().forEach(expr -> expression(d, expr));
    }

    private static void expression(RelayPlan.Definition d, RelayPlan.Expr root) {
        var pending = new ArrayDeque<RelayPlan.Expr>();
        pending.add(Objects.requireNonNull(root));
        while (!pending.isEmpty()) {
            var expr = pending.removeLast();
            var op = expr.op();
            require(
                    op != null
                            && (op == LogicGraph.Op.READ
                                    || op == LogicGraph.Op.NOT
                                    || op == LogicGraph.Op.TRUE
                                    || op == LogicGraph.Op.FALSE
                                    || op.gate()),
                    "expression operation");
            require(expr.group() >= 0, "contact group");
            if (op == LogicGraph.Op.READ) {
                require(expr.parts().isEmpty(), "read expression");
                if (expr.ref() != null) page(d, expr.ref());
                if (expr.group() > 0)
                    require(
                            d.coils().containsKey(expr.ref())
                                    && expr.group() <= d.counts().getOrDefault(expr.ref(), 0),
                            "contact group reference");
            } else {
                require(expr.ref() == null && expr.group() == 0, "gate reference");
                require(
                        op == LogicGraph.Op.NOT
                                ? expr.parts().size() == 1
                                : op.gate() || expr.parts().isEmpty(),
                        "gate inputs");
            }
            pending.addAll(expr.parts());
        }
    }

    private static final class Shapes
            implements JsonSerializer<GraphType>, JsonDeserializer<GraphType> {
        public JsonElement serialize(GraphType value, Type type, JsonSerializationContext context) {
            var result = new JsonObject();
            if (value == GraphType.Scalar.BOOL) result.addProperty("kind", "boolean");
            else if (value instanceof GraphType.Enumeration choices) {
                result.addProperty("kind", "enumeration");
                result.addProperty("id", choices.id());
                result.add("choices", context.serialize(choices.choices()));
            } else if (value instanceof GraphType.Bundle bundle) {
                result.addProperty("kind", "bundle");
                var fields = new JsonObject();
                bundle.fields()
                        .forEach(
                                (key, field) ->
                                        fields.add(
                                                key, serialize(field, GraphType.class, context)));
                result.add("fields", fields);
            } else throw new JsonParseException("Unknown graph value shape");
            return result;
        }

        public GraphType deserialize(
                JsonElement value, Type type, JsonDeserializationContext context) {
            var root = value.getAsJsonObject();
            return switch (root.get("kind").getAsString()) {
                case "boolean" -> GraphType.Scalar.BOOL;
                case "enumeration" ->
                        new GraphType.Enumeration(
                                root.get("id").getAsString(),
                                root.getAsJsonArray("choices").asList().stream()
                                        .map(JsonElement::getAsString)
                                        .toList());
                case "bundle" -> {
                    var fields = new LinkedHashMap<String, GraphType>();
                    root.getAsJsonObject("fields")
                            .entrySet()
                            .forEach(
                                    e ->
                                            fields.put(
                                                    e.getKey(),
                                                    deserialize(
                                                            e.getValue(),
                                                            GraphType.class,
                                                            context)));
                    yield new GraphType.Bundle(fields);
                }
                default -> throw new JsonParseException("Unknown graph value shape");
            };
        }
    }
}
