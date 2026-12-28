package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.storage.RailwayNbt;

import cn.kycraft.kuayue.interlocking.plan.Td5Layout;

import com.google.gson.*;

import java.util.*;
import java.util.function.Function;
import java.util.function.Supplier;

/** Stable authoring file DTOs. Runtime objects and undo snapshots have independent contracts. */
final class AuthoringCodec {
    private static final Gson JSON = new Gson();
    private static final int VERSION = 1;
    private static final int EDITS_VERSION = 5;

    static <T> T decode(String kind, Supplier<T> reader) {
        try {
            return reader.get();
        } catch (JsonParseException | NullPointerException invalid) {
            throw new IllegalArgumentException(kind + "格式错误或缺少必填项", invalid);
        }
    }

    record BuiltinTemplate(String format, int version, TemplateData data) {}

    static TemplateData template(java.io.Reader reader) {
        return decode("内置组合模板", () -> {
            var file = JSON.fromJson(reader, BuiltinTemplate.class);
            version(file.format, file.version, "kuayue:template");
            if (file.data == null) throw new IllegalArgumentException("内置组合模板缺少 data");
            return file.data;
        });
    }

    record TemplateFile(String root, Map<String, TemplateData> templates) {}

    static byte[] edits(InterlockingProject.Edits edits) {
        return RailwayNbt.write(editTag(edits));
    }

    static net.minecraft.nbt.CompoundTag editTag(InterlockingProject.Edits edits) {
        var root = new net.minecraft.nbt.CompoundTag();
        RailwayNbt.stamp(root, EDITS_VERSION);
        root.putString("Format", "kuayue:interlocking-edits");
        root.put("Data", RailwayNbt.fields(EditsData.from(edits)));
        return root;
    }

    static InterlockingProject.Edits edits(byte[] bytes) {
        return edits(RailwayNbt.read(bytes));
    }

    static InterlockingProject.Edits edits(net.minecraft.nbt.CompoundTag root) {
        return decode("联锁工程", () -> {
            if (!"kuayue:interlocking-edits".equals(root.getString("Format"))
                    || !RailwayNbt.isVersion(root, EDITS_VERSION))
                throw new IllegalArgumentException("Unsupported authoring format or version");
            return RailwayNbt.model(root.get("Data"), EditsData.class).toModel();
        });
    }

    static net.minecraft.nbt.CompoundTag templateTag(CombinationTemplate.Pack pack) {
        return RailwayNbt.document("kuayue:combination",
                new TemplateFile(pack.root(), map(pack.templates(), TemplateData::from)));
    }

    static byte[] template(CombinationTemplate.Pack pack) {
        return RailwayNbt.write(templateTag(pack));
    }

    static CombinationTemplate.Pack template(byte[] bytes) {
        return template(RailwayNbt.read(bytes));
    }

    static CombinationTemplate.Pack template(net.minecraft.nbt.CompoundTag tag) {
        return decode("组合模板", () -> {
            var file = RailwayNbt.decode(tag, "kuayue:combination", TemplateFile.class);
            return new CombinationTemplate.Pack(file.root, map(file.templates, TemplateData::toModel)).checked();
        });
    }

    private static void version(String actual, int version, String expected) {
        if (!expected.equals(actual) || version != VERSION)
            throw new IllegalArgumentException("Unsupported authoring format or version");
    }

    private static <K, V, R> Map<K, R> map(Map<K, V> source, Function<V, R> convert) {
        var result = new LinkedHashMap<K, R>();
        source.forEach((key, value) -> result.put(key, convert.apply(value)));
        return result;
    }

    record NodeData(
            int id,
            LogicGraph.Op op,
            String target,
            String port,
            String range,
            String combine,
            String outputType,
            StateReader reader,
            boolean merged,
            Map<Integer, String> extra,
            List<String> also,
            int x,
            int y,
            int facing,
            List<Integer> sources,
            List<LogicGraph.Rule> rows,
            List<String> bindings,
            Map<String, Integer> hiddenWires,
            boolean initial,
            int setDelayTicks,
            int resetDelayTicks,
            LogicGraph.Conflict conflict) {
        static NodeData from(LogicGraph.Node n) {
            return new NodeData(
                    n.id,
                    n.op,
                    n.target,
                    n.port,
                    n.range,
                    n.combine,
                    n.outputType,
                    n.reader,
                    n.merged,
                    n.extra,
                    n.also,
                    n.x,
                    n.y,
                    n.facing,
                    n.sources,
                    n.rows,
                    n.bindings,
                    n.hiddenWires(),
                    n.initial,
                    n.setDelayTicks,
                    n.resetDelayTicks,
                    n.conflict);
        }

        LogicGraph.Node toModel() {
            if (op == null) throw new IllegalArgumentException("节点 #" + id + " 使用未知运算");
            var n = new LogicGraph.Node(id, op, target, port, x, y);
            n.facing = facing;
            n.range = range;
            n.combine = combine;
            n.outputType = outputType;
            n.reader = reader;
            n.merged = merged;
            n.extra.clear();
            n.extra.putAll(extra);
            n.also.clear();
            n.also.addAll(also);
            n.sources.clear();
            n.sources.addAll(sources);
            n.rows.clear();
            n.rows.addAll(rows);
            n.bindings.clear();
            n.bindings.addAll(bindings);
            n.hiddenWires(hiddenWires);
            n.initial = initial;
            n.setDelayTicks = setDelayTicks;
            n.resetDelayTicks = resetDelayTicks;
            n.conflict = conflict;
            return n;
        }
    }

    record GraphData(List<NodeData> nodes, int sequence) {
        static GraphData from(LogicGraph g) {
            return new GraphData(g.nodes.stream().map(NodeData::from).toList(), g.sequence());
        }

        LogicGraph toModel() {
            var g = new LogicGraph();
            g.nodes.addAll(nodes.stream().map(NodeData::toModel).toList());
            g.sequence(sequence);
            return g;
        }
    }

    record InterfaceData(
            String purpose,
            Map<String, CombinationInterface.Type> required,
            Set<String> sampled,
            Set<String> memory) {
        static InterfaceData from(CombinationInterface g) {
            return new InterfaceData(g.purpose, g.required, g.sampled, g.memory);
        }

        CombinationInterface toModel() {
            var g = new CombinationInterface();
            g.purpose = purpose;
            g.required.putAll(required);
            g.sampled.addAll(sampled);
            g.memory.addAll(memory);
            return g;
        }
    }

    record CircuitData(
            boolean bundle,
            List<String> fields,
            Map<String, CircuitBoard.Point> points,
            List<CircuitBoard.Wire> wires,
            List<CircuitBoard.Feed> feeds,
            GraphData logic) {
        static CircuitData from(CircuitBoard.Circuit g) {
            return new CircuitData(
                    g.bundle, g.fields, g.points, g.wires, g.feeds, GraphData.from(g.logic));
        }

        CircuitBoard.Circuit toModel() {
            var g = new CircuitBoard.Circuit();
            g.bundle = bundle;
            g.fields.addAll(fields);
            g.points.putAll(points);
            g.wires.addAll(wires);
            g.feeds.addAll(feeds);
            g.logic.nodes.addAll(logic.toModel().nodes);
            g.logic.sequence(logic.sequence);
            return g;
        }
    }

    record BoardData(
            Map<String, CircuitBoard.Terminal> terminals, Map<String, CircuitData> circuits) {
        static BoardData from(CircuitBoard g) {
            return new BoardData(g.terminals, map(g.circuits, CircuitData::from));
        }

        CircuitBoard toModel() {
            var g = new CircuitBoard();
            g.terminals.putAll(terminals);
            g.circuits.putAll(map(circuits, CircuitData::toModel));
            return g;
        }
    }

    record MountData(String host, String site, String leg, Map<String, String> mapping) {
        static MountData from(StationBus.Mount g) {
            return new MountData(g.host, g.site, g.leg, g.mapping);
        }

        StationBus.Mount toModel() {
            var g = new StationBus.Mount(host, site);
            g.host = host;
            g.site = site;
            g.leg = leg;
            g.mapping.putAll(mapping);
            return g;
        }
    }

    record BusData(
            String name, Map<String, List<String>> bundles, Map<String, MountData> children) {
        static BusData from(StationBus g) {
            return new BusData(g.name, g.bundles, map(g.children, MountData::from));
        }

        StationBus toModel() {
            var g = new StationBus(name);
            g.name = name;
            g.bundles.putAll(bundles);
            g.children.putAll(map(children, MountData::toModel));
            return g;
        }
    }

    record StationData(
            List<UUID> managedAreas,
            Map<String, StationDesign.Route> routes,
            Map<String, StationDesign.Profile> profiles,
            Map<String, String> lines,
            Map<String, String> names,
            Set<String> singles,
            Set<String> safetyTracks,
            Map<String, StationDiff.Fact> baseline) {
        static StationData from(StationDesign.Data g) {
            return new StationData(
                    List.copyOf(g.managedAreas),
                    g.routes,
                    g.profiles,
                    g.lines,
                    g.names,
                    g.singles,
                    g.safetyTracks,
                    g.baseline);
        }

        StationDesign.Data toModel() {
            var g = new StationDesign.Data();
            g.managedAreas.addAll(managedAreas);
            if (routes == null && !managedAreas.isEmpty()) throw new IllegalArgumentException("工程缺少进路表");
            g.routes = routes == null ? null : new LinkedHashMap<>(routes);
            g.profiles.putAll(profiles);
            g.lines.putAll(lines);
            g.names.putAll(names);
            g.singles.addAll(singles);
            g.safetyTracks.addAll(safetyTracks);
            g.baseline.putAll(baseline);
            return g;
        }
    }

    record TemplateData(
            String uuid,
            String id,
            String name,
            String category,
            String description,
            BoardData board,
            String master,
            String parentRole,
            Map<String, InterfaceData> interfaces,
            Set<String> searches,
            Set<String> opposite,
            Map<String, List<String>> samples,
            Map<String, CombinationTemplate.Role> roles,
            Map<String, InterlockingProject.Member> definitions,
            Map<String, GraphData> graphs,
            Map<String, CombinationTemplate.Input> inputs) {
        static TemplateData from(CombinationTemplate g) {
            return new TemplateData(
                    g.uuid,
                    g.id,
                    g.name,
                    g.category,
                    g.description,
                    BoardData.from(g.board),
                    g.master,
                    g.parentRole,
                    map(g.interfaces, InterfaceData::from),
                    g.searches,
                    g.opposite,
                    g.samples,
                    g.roles,
                    g.definitions,
                    map(g.graphs, GraphData::from),
                    g.inputs);
        }

        CombinationTemplate toModel() {
            var g = new CombinationTemplate();
            g.uuid = uuid;
            g.id = id;
            g.name = name;
            g.category = category;
            g.description = description;
            copyBoard(board, g.board);
            g.master = master;
            g.parentRole = parentRole;
            g.interfaces.putAll(map(interfaces, InterfaceData::toModel));
            g.searches.addAll(searches);
            g.opposite.addAll(opposite);
            g.samples.putAll(samples);
            g.roles.putAll(roles);
            g.definitions.putAll(definitions);
            g.graphs.putAll(map(graphs, GraphData::toModel));
            g.inputs.putAll(inputs);
            return g;
        }
    }

    record EditsData(
            DiagramData diagram,
            Map<String, EditsData> parked,
            Map<String, String> generatedAreas,
            boolean blockCabinet,
            TemplateData draft,
            Map<String, Td5Layout> panels,
            Map<String, CbiScreenCodec.ScreenData> cbiScreens,
            Map<String, BusData> buses,
            Map<String, BoardData> boards,
            Map<String, String> paired,
            Set<String> detachedOutputs,
            Map<String, TemplateData> templates,
            Map<String, CombinationTemplate.Instance> instances,
            Map<String, CombinationTemplate.Input> inputs,
            Map<String, InterlockingProject.ExternalBinding> externalBindings,
            Map<String, String> names,
            Map<String, String> normal,
            Map<String, Integer> frog,
            Map<String, InterlockingProject.Group> groups,
            Map<String, InterlockingProject.Member> definitions,
            Map<String, String> directionOutlets,
            Map<String, String> departureOutlets,
            Set<String> removed,
            Map<String, String> folders,
            Map<String, String> placement,
            Map<String, String> ids,
            Map<String, String> basic,
            StationData station,
            Set<String> enemies,
            Map<String, String> outputs,
            Map<String, GraphData> graphs) {
        static EditsData from(InterlockingProject.Edits g) {
            return new EditsData(
                    g.diagram,
                    g.parked.isEmpty() ? null : map(g.parked, EditsData::from),
                    g.generatedAreas.isEmpty() ? null : g.generatedAreas,
                    g.blockCabinet,
                    g.draft == null ? null : TemplateData.from(g.draft),
                    g.panels,
                    map(g.cbiScreens, CbiScreenCodec.ScreenData::from),
                    map(g.buses, BusData::from),
                    map(g.boards, BoardData::from),
                    g.paired,
                    g.detachedOutputs,
                    map(g.templates, TemplateData::from),
                    g.instances,
                    g.inputs,
                    g.externalBindings,
                    g.names,
                    g.normal,
                    g.frog,
                    g.groups,
                    g.definitions,
                    g.directionOutlets,
                    g.departureOutlets,
                    g.removed,
                    g.folders,
                    g.placement,
                    g.ids,
                    g.basic,
                    StationData.from(g.station),
                    g.enemies,
                    g.outputs,
                    map(g.graphs, GraphData::from));
        }

        InterlockingProject.Edits toModel() {
            var g = new InterlockingProject.Edits();
            if (diagram != null) diagram.copyTo(g.diagram);
            if (generatedAreas != null) g.generatedAreas.putAll(generatedAreas);
            if (parked != null) g.parked.putAll(map(parked, EditsData::toModel));
            g.blockCabinet = blockCabinet;
            g.draft = draft == null ? null : draft.toModel();
            g.panels.putAll(panels);
            if (cbiScreens != null) {
                g.cbiScreens.putAll(map(cbiScreens, CbiScreenCodec.ScreenData::toModel));
            }
            g.buses.putAll(map(buses, BusData::toModel));
            g.boards.putAll(map(boards, BoardData::toModel));
            g.paired.putAll(paired);
            g.detachedOutputs.addAll(detachedOutputs);
            g.templates.putAll(map(templates, TemplateData::toModel));
            g.instances.putAll(instances);
            g.inputs.putAll(inputs);
            if (externalBindings == null)
                throw new IllegalArgumentException("联锁工程缺少外线表 externalBindings");
            externalBindings.forEach(
                    (k, v) -> {
                        if (k == null || v == null)
                            throw new IllegalArgumentException("联锁工程外线表条目无效 " + k);
                        g.externalBindings.put(
                                k,
                                new InterlockingProject.ExternalBinding(
                                        v.channel(),
                                        v.publish(),
                                        v.subscribe(),
                                        v.requireLinked(),
                                        v.terminalDevice()));
                    });
            g.names.putAll(names);
            g.normal.putAll(normal);
            g.frog.putAll(frog);
            g.groups.putAll(groups);
            g.definitions.putAll(definitions);
            g.directionOutlets.putAll(directionOutlets);
            g.departureOutlets.putAll(departureOutlets);
            g.removed.addAll(removed);
            g.folders.putAll(folders);
            g.placement.putAll(placement);
            g.ids.putAll(ids);
            g.basic.putAll(basic);
            copyStation(station, g.station);
            g.enemies.addAll(enemies);
            g.outputs.putAll(outputs);
            g.graphs.putAll(map(graphs, GraphData::toModel));
            return g;
        }
    }

    static void copyBoard(BoardData data, CircuitBoard target) {
        var source = data.toModel();
        target.terminals.putAll(source.terminals);
        target.circuits.putAll(source.circuits);
    }

    static void copyStation(StationData data, StationDesign.Data target) {
        var source = data.toModel();
        target.managedAreas.addAll(source.managedAreas);
        target.routes = source.routes;
        target.profiles.putAll(source.profiles);
        target.lines.putAll(source.lines);
        target.names.putAll(source.names);
        target.singles.addAll(source.singles);
        target.safetyTracks.addAll(source.safetyTracks);
        target.baseline.putAll(source.baseline);
    }
}
