package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import cn.kycraft.kuayue.interlocking.plan.*;
import cn.kycraft.kuayue.interlocking.survey.*;

import java.util.*;

/**
 * Frozen compiler product. Recovery uses the saved Definition. When Source is present,
 * RelayPlanCodec also constructs a compiler to verify ports and wiring against the project.
 * That verification does not replace the installed definition with newly generated wiring.
 */
public final class RelayPlan {
    public enum Type {
        NORMAL,
        DELAY,
        HOLD
    }

    public record Socket(
            int index,
            Page page,
            String label,
            Type type,
            int rack,
            int layer,
            int hole,
            int copy) {
        String address() {
            return rackNumber(rack) + "-" + layer + "-" + hole;
        }
    }

    // A contact group has one common terminal. Independent branches cannot share it.
    // Game specification, not a catalogue number.
    static final int CONTACTS = 16;
    // Two blocks share each row. Each socket is a bit in both rack bitmaps.
    static final int HOLES = 10, PER_BLOCK = HOLES / 2, LAYERS = 10;

    record Expr(Op op, Page ref, List<Expr> parts, int group) {
        Expr {
            parts = List.copyOf(parts);
        }

        Expr(Op op, List<Expr> parts) {
            this(op, null, List.copyOf(parts), 0);
        }

        static Expr read(Page ref) {
            return new Expr(Op.READ, ref, List.of(), 0);
        }

        static final Expr OPEN = new Expr(Op.FALSE, List.of()),
                LIVE = new Expr(Op.TRUE, List.of()),
                UNKNOWN = new Expr(Op.READ, List.of());

        Expr inverse() {
            return switch (op) {
                case TRUE -> OPEN;
                case FALSE -> LIVE;
                case NOT -> parts.getFirst();
                case AND, OR ->
                        join(
                                op == Op.AND ? Op.OR : Op.AND,
                                parts.stream().map(Expr::inverse).toList());
                default -> new Expr(Op.NOT, List.of(this));
            };
        }

        static Expr join(Op op, List<Expr> parts) {
            var unique = new LinkedHashSet<Expr>();
            for (var part : parts) {
                if (part == (op == Op.AND ? OPEN : LIVE)) return part;
                if (part == (op == Op.AND ? LIVE : OPEN)) continue;
                if (part.op == op) unique.addAll(part.parts);
                else unique.add(part);
            }
            if (unique.isEmpty()) return parts.isEmpty() ? UNKNOWN : op == Op.AND ? LIVE : OPEN;
            if (unique.size() == 1) return unique.iterator().next();
            // Factoring distributes over the three-valued AND/OR lattice. Never collapse A | !A.
            if (op == Op.OR) {
                var counts = new LinkedHashMap<Expr, Integer>();
                for (var branch : unique)
                    if (branch.op == Op.AND)
                        for (var factor : branch.parts) counts.merge(factor, 1, Integer::sum);
                for (var entry : counts.entrySet())
                    if (entry.getValue() > 1) {
                        var rest = new ArrayList<Expr>();
                        var terms = new ArrayList<Expr>();
                        for (var branch : unique) {
                            if (branch.op == Op.AND && branch.parts.contains(entry.getKey())) {
                                var row = new ArrayList<>(branch.parts);
                                row.remove(entry.getKey());
                                terms.add(join(Op.AND, row));
                            } else rest.add(branch);
                        }
                        rest.add(join(Op.AND, List.of(entry.getKey(), join(Op.OR, terms))));
                        return join(Op.OR, rest);
                    }
            }
            return new Expr(op, List.copyOf(unique));
        }
    }

    record Winding(Page page, Output out, List<Expr> rows) {
        Winding {
            rows = List.copyOf(rows);
        }
    }

    record Output(
            Op op,
            boolean initial,
            Conflict conflict,
            int setDelayTicks,
            int resetDelayTicks,
            String type,
            List<Rule> rules,
            Map<String, String> defaults,
            List<String> labels,
            RelayKind relay) {
        Output {
            rules = List.copyOf(rules);
            defaults = Map.copyOf(defaults);
            labels = List.copyOf(labels);
        }

        static Output copy(Node node) {
            return copy(node, null);
        }

        static Output copy(Node node, RelayKind relay) {
            var defaults = new LinkedHashMap<String, String>();
            String type = node.op.rules() ? OutputTypes.of(node).id() : "";
            if (node.op.rules()) defaults.putAll(OutputTypes.select(node, i -> Value.OFF));
            return new Output(
                    node.op,
                    node.initial,
                    node.conflict,
                    node.setDelayTicks,
                    node.resetDelayTicks,
                    type,
                    node.rows,
                    defaults,
                    java.util.stream.IntStream.range(0, node.sources.size())
                            .mapToObj(node::label)
                            .toList(),
                    relay);
        }

        RelayKind relayKind(Page page) {
            if (relay != null) return relay;
            if (op == Op.STATE) {
                if ("@2DQJ".equals(page.member())) return RelayKind.LATCH_COIL;
                if (setDelayTicks > 0 || resetDelayTicks > 0) return RelayKind.DELAY_COIL;
                return RelayKind.NEUTRAL_COIL;
            }
            return RelayKind.NEUTRAL_COIL;
        }

        String label(int index) {
            return labels.get(index);
        }

        Map<String, String> select(java.util.function.IntFunction<Value> input) {
            var values = new LinkedHashMap<>(defaults);
            values.putAll(LogicExecution.select(rules, input, outputType().fallback()));
            return Collections.unmodifiableMap(values);
        }

        OutputTypes.Type outputType() {
            return switch (op) {
                case LAMP -> RailwayOutputs.LAMPS;
                case CODE -> RailwayOutputs.CODES;
                case POINTS -> RailwayOutputs.POINTS;
                default -> OutputTypes.require(type);
            };
        }
    }

    record Sheet(UUID id, UUID stationId, String name) {}

    record Site(
            InterlockingPlan.Device device,
            SurveyRails.Gate gate,
            List<InterlockingPlan.JointEnd> ends,
            SurveyRails.Point joint,
            int machineSlot,
            boolean inverted,
            StationDesign.Profile profile) implements FieldIndex.Site {
        Site {
            ends = List.copyOf(ends);
        }
    }

    record ExternalRead(
            Page page,
            ChannelKey channel,
            boolean all,
            boolean initial,
            boolean requireLinked) {}

    record ExternalWrite(
            ChannelKey channel, String sourceOwner, String terminalDevice, Expr expr) {
        ExternalWrite {
            terminalDevice = terminalDevice == null ? "" : terminalDevice;
        }
    }

    record AxleBinding(
            ChannelKey channel,
            String deviceId,
            boolean intoIntervalPositive,
            Page healthyPage,
            Page clearPage,
            Page occupiedPage,
            UUID headId,
            Page resetCmdPage) {}

    record Definition(
            Map<Page, Winding> coils,
            Map<Page, Winding> outputs,
            Map<Page, Expr> logic,
            Map<CircuitNetwork.Source, Expr> supply,
            Map<Page, Integer> counts,
            Map<Page, Set<Page>> uses,
            List<Socket> sockets,
            List<String> terminals,
            Map<String, DepartureDisplay> departures,
            Map<String, List<Page>> indicators,
            Map<String, Integer> rackOf,
            List<Td5Layout> panels,
            int racks,
            CircuitNetwork.Topology network,
            Map<String, Site> sites,
            Map<String, ObjectSchema> schemas,
            Map<String, List<String>> recipients,
            Map<String, Td5Layout.Element> panelElements,
            List<Sheet> sheets,
            Map<String, String> names,
            Map<Page, String> titles,
            Map<String, String> codes,
            Map<String, String> hosts,
            Map<Page, ExternalRead> externalReads,
            List<ExternalWrite> externalWrites,
            List<LinePorts.Link> lineLinks,
            List<AxleBinding> axleBindings,
            List<StandardPorts.PortBindingDescriptor> portBindings,
            StationTelemetry.StandardIndications indications) {}

    final Map<Page, Winding> coils, outputs;
    final Map<Page, Expr> logic;
    final Map<CircuitNetwork.Source, Expr> supply;
    final Map<Page, Integer> counts;
    final Map<Page, Set<Page>> uses;
    final Map<Page, List<Socket>> sockets;
    final Map<String, List<Socket>> modules;
    final List<Socket> list;
    final List<String> terminals;
    final Map<String, DepartureDisplay> departures;
    final Map<String, List<Page>> indicators;
    final Map<String, Integer> rackOf;
    final List<Td5Layout> panels;
    final Map<Integer, List<Socket>> rackSockets;
    final int racks;
    final CircuitNetwork network;
    final Map<String, Site> sites;
    final List<Site> outsidePorts;
    final Map<String, ObjectSchema> schemas;
    final Map<String, List<String>> recipients;
    final Map<String, Td5Layout.Element> panelElements;
    final List<Sheet> sheets;
    final Map<Page, ExternalRead> externalReads;
    final List<ExternalWrite> externalWrites;
    final List<LinePorts.Link> lineLinks;
    final List<AxleBinding> axleBindings;
    final List<StandardPorts.PortBindingDescriptor> portBindings;
    final StationTelemetry.StandardIndications indications;
    private final Map<String, String> names, codes, hosts;
    private final Map<Page, String> titles;
    private final net.minecraft.nbt.CompoundTag source;
    final RelayKernel kernel;
    private volatile byte[] cachedDefinitionBytes;

    public RelayPlan(InterlockingProject project) {
        this(compile(project), DesignFiles.encode(project));
    }

    private static Definition compile(InterlockingProject p) {
        var c = new RelayCompiler(p);
        var sites = new LinkedHashMap<String, Site>();
        var schemas = new LinkedHashMap<String, ObjectSchema>();
        var recipients = new LinkedHashMap<String, List<String>>();
        var names = new LinkedHashMap<String, String>();
        var codes = new LinkedHashMap<String, String>();
        var hosts = new LinkedHashMap<String, String>();
        var titles = new LinkedHashMap<Page, String>();
        p.objects.forEach(
                (id, device) -> {
                    sites.put(
                            id,
                            new Site(
                                    device,
                                    p.plan.signals.get(id),
                                    p.plan.jointEnds(id),
                                    p.plan.jointLocations.get(id),
                                    p.plan.machineSlots.getOrDefault(id, 0),
                                    p.inverted(id),
                                    p.station.ends.containsKey(id) ? p.station.profile(id) : null));
                    schemas.put(id, p.schema(id));
                    recipients.put(id, List.copyOf(p.codeRecipients(id)));
                    names.put(id, p.name(id));
                    codes.put(id, c.code(id));
                    hosts.put(id, c.host(id));
                });
        var pages = new LinkedHashSet<Page>(p.pages());
        pages.addAll(c.logic.keySet());
        c.supply
                .keySet()
                .forEach(s -> pages.add(new Page(s.owner(), "%" + s.circuit() + " #" + s.node())));
        pages.forEach(page -> titles.put(page, c.title(page)));
        return new Definition(
                c.coils,
                c.outputs,
                c.logic,
                c.supply,
                c.counts,
                c.uses,
                c.list,
                c.terminals,
                c.departures,
                c.indicators,
                c.rackOf,
                c.panels,
                c.racks,
                p.bus.network.topology(),
                sites,
                schemas,
                recipients,
                p.panelElements,
                p.sheets.stream()
                        .map(s -> new Sheet(s.id(), s.stationId(), p.name(s.id().toString())))
                        .toList(),
                names,
                titles,
                codes,
                hosts,
                c.externalReads,
                c.externalWrites,
                c.lineLinks,
                c.axleBindings,
                c.portBindings,
                c.indications);
    }

    RelayPlan(Definition d, net.minecraft.nbt.CompoundTag source) {
        coils = ordered(d.coils);
        outputs = ordered(d.outputs);
        logic = ordered(d.logic);
        supply = ordered(d.supply);
        counts = ordered(d.counts);
        var used = new LinkedHashMap<Page, Set<Page>>();
        d.uses.forEach((k, v) -> used.put(k, Set.copyOf(v)));
        uses = ordered(used);
        list = List.copyOf(d.sockets);
        terminals = List.copyOf(d.terminals);
        departures = ordered(d.departures);
        indicators = lists(d.indicators);
        rackOf = ordered(d.rackOf);
        panels = d.panels.stream().map(RelayPlan::freezePanel).toList();
        racks = d.racks;
        network = CircuitNetwork.frozen(d.network);
        sites = ordered(d.sites);
        outsidePorts =
                sites.values().stream()
                        .filter(site -> site.profile() != null && site.profile().outside())
                        .toList();
        schemas = ordered(d.schemas);
        recipients = lists(d.recipients);
        panelElements = ordered(d.panelElements);
        sheets = List.copyOf(d.sheets);
        names = ordered(d.names);
        titles = ordered(d.titles);
        codes = ordered(d.codes);
        hosts = ordered(d.hosts);
        externalReads = ordered(d.externalReads);
        externalWrites = List.copyOf(d.externalWrites);
        lineLinks = List.copyOf(d.lineLinks);
        axleBindings = List.copyOf(d.axleBindings);
        portBindings = d.portBindings == null ? List.of() : List.copyOf(d.portBindings);
        indications =
                d.indications == null
                        ? StationTelemetry.StandardIndications.EMPTY
                        : d.indications;
        var byPage = new LinkedHashMap<Page, List<Socket>>();
        var byModule = new LinkedHashMap<String, List<Socket>>();
        var byRack = new LinkedHashMap<Integer, List<Socket>>();
        for (var socket : list) {
            byPage.computeIfAbsent(socket.page(), ignored -> new ArrayList<>()).add(socket);
            byModule.computeIfAbsent(socket.page().owner(), ignored -> new ArrayList<>())
                    .add(socket);
            byRack.computeIfAbsent(socket.rack(), ignored -> new ArrayList<>()).add(socket);
        }
        sockets = lists(byPage);
        modules = lists(byModule);
        rackSockets = lists(byRack);
        this.source = source.copy();
        this.kernel = new RelayKernel(this);
    }

    byte[] cachedDefinitionBytes() {
        return cachedDefinitionBytes;
    }

    void cacheDefinitionBytes(byte[] bytes) {
        cachedDefinitionBytes = bytes;
    }

    private static Td5Layout freezePanel(Td5Layout panel) {
        return new Td5Layout(
                panel.area(),
                panel.columns(),
                panel.rows(),
                ordered(panel.elements()),
                List.copyOf(panel.strips()),
                List.copyOf(panel.fixtures()),
                List.copyOf(panel.labels()),
                List.copyOf(panel.junctions()),
                List.copyOf(panel.cuts()));
    }

    Definition definition() {
        return new Definition(
                coils,
                outputs,
                logic,
                supply,
                counts,
                uses,
                list,
                terminals,
                departures,
                indicators,
                rackOf,
                panels,
                racks,
                network.topology(),
                sites,
                schemas,
                recipients,
                panelElements,
                sheets,
                names,
                titles,
                codes,
                hosts,
                externalReads,
                externalWrites,
                lineLinks,
                axleBindings,
                portBindings,
                indications);
    }

    net.minecraft.nbt.CompoundTag source() {
        return source.copy();
    }

    String name(String id) {
        return names.getOrDefault(id, id);
    }

    String title(Page page) {
        return titles.getOrDefault(page, page.member());
    }

    String code(String owner) {
        return codes.getOrDefault(owner, name(owner));
    }

    String host(String owner) {
        return hosts.getOrDefault(owner, owner);
    }

    public List<StandardPorts.PortBindingDescriptor> portBindings() {
        return portBindings;
    }

    public StandardPorts.Resolution resolvePort(StandardPorts.StandardPortId requested) {
        return StandardPorts.PortBindingDescriptor.resolve(portBindings, requested);
    }

    public StationTelemetry.StandardIndications indications() {
        return indications;
    }

    static <K, V> Map<K, V> ordered(Map<K, V> values) {
        return Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    static <K, V> Map<K, List<V>> lists(Map<K, List<V>> values) {
        var result = new LinkedHashMap<K, List<V>>();
        values.forEach((key, value) -> result.put(key, List.copyOf(value)));
        return ordered(result);
    }

    static int rackNumber(int rack) {
        int row = rack / 4;
        return (row + 1) * 10 + (row % 2 == 0 ? 1 + rack % 4 : 4 - rack % 4);
    }

    static String size(Td5Layout p) {
        return "需要至少 " + PanelSurface.width(p) + "x" + PanelSurface.height(p) + " 大小的控制盘";
    }

    static int bank(int group, int banks) {
        return Math.min(banks - 1, Math.max(0, group - 1) / (CONTACTS - 1));
    }
}
