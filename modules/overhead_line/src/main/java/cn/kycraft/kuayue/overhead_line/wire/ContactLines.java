package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.pantograph.contact.OverheadLineContactWireSource;
import cn.kycraft.lattice.content.line.Label;
import cn.kycraft.lattice.content.line.Line;
import cn.kycraft.lattice.content.line.LineData;
import cn.kycraft.lattice.content.line.LineNetwork;
import cn.kycraft.lattice.content.line.LinePreset;
import cn.kycraft.lattice.content.line.Section;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The overhead renderer owns the visible suspension. Each installed contact surface carries
 * one fixed, concealed Line. Its type identifies the supply system independently of the mesh.
 */
public final class ContactLines {
    /** Carrier type shared by the different contact wire items. */
    public static final ResourceLocation CARRIER = ResourceLocation.parse("kuayue:contact_span");
    /** Default conductor for ordinary electric wires installed on contact anchors. */
    public static final ResourceLocation TRACTION = ResourceLocation.parse("kuayue:traction");
    /** Two-bit ice grades on the physical contact surface, independent of conductor splits. */
    public static final LineData ICE = LineData.register(ResourceLocation.parse("kuayue:contact_ice"),
            LineData.packed(16, 2).track(CARRIER, ContactIce.INTERVAL).persistent().synchronizedToClient());
    private static final String REF = "line:";

    private ContactLines() {}

    /** Whether this installation has a contact surface with an independently addressable carrier. */
    public static boolean carries(OverheadLineConnection span) {
        return span.kind() != OverheadLineWireKind.STEEL_STRING && span.installation() != null
                && (WirePairs.contact(span) || span.from().contactBone() != null);
    }

    private static Section.Anchor anchor(OverheadLineEndpoint endpoint) {
        String name = endpoint.contactBone() == null ? endpoint.bone() : endpoint.contactBone();
        return new Section.Anchor(new UUID(0x4b59434f4e544143L, endpoint.blockPos().asLong()), name);
    }

    /** Key of a contact span in its dimension. Support adjustments and tension preserve this identity. */
    public static UUID id(OverheadLineConnection span) {
        String key = CARRIER + "/" + span.kind().id() + "/" + anchor(span.from()) + "/" + anchor(span.to());
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
    }

    static UUID carrierId(String reference) {
        return reference.startsWith(REF) ? UUID.fromString(reference.substring(REF.length())) : null;
    }

    /** Reference used by a pantograph's mechanical query. */
    public static String reference(UUID id) { return REF + id; }

    /**
     * Finds the fixed piece at a world-space bow contact on the owning server thread.
     * The carrier reference stays constant over an insulator, which has no conductor.
     */
    public static Optional<Line> conductor(LineNetwork net, String reference, Vec3 point) {
        UUID id = carrierId(reference);
        if (id == null) return Optional.empty();
        if (net.find(id).isEmpty()) return Optional.empty();
        return net.fixedInsertAt(id, 0, net.path(id).project(point));
    }

    /** Tests the physical sliding surface, independently of the voltage of adjacent pieces. */
    public static boolean insulated(LineNetwork net, String reference, Vec3 point) {
        return nearInsulator(net, reference, point, 0);
    }

    /** Checks the projected contact against insulating runners, allowing a margin in blocks along the span. */
    public static boolean nearInsulator(LineNetwork net, String reference, Vec3 point, double margin) {
        UUID id = carrierId(reference);
        if (id == null) return false;
        var carrier = net.find(id);
        if (carrier.isEmpty() || carrier.get().attachments().isEmpty()) return false;
        return PhaseInsulator.at(carrier.get(), net.path(id).project(point), margin).isPresent();
    }

    private static Section.Run curve(ServerLevel level, OverheadLineConnection span) {
        var a = OverheadLineAnchors.resolveLoaded(level, span.from(), span.kind());
        var b = OverheadLineAnchors.resolveLoaded(level, span.to(), span.kind());
        if (a == null || b == null) throw new IllegalStateException("Contact anchor unavailable");
        var pins = OverheadLineAnchors.Span.between(a, b);
        var shape = OverheadLineContactWireSource.settledSimulationGeometry(pins.pins(),
                pins.restore(span.installation()), pins.material(span.material()), span.straight());
        return curve(span, WirePairs.contact(span) || pins.contactOnly() ? shape.primary() : shape.contact());
    }

    static Section.Run curve(OverheadLineConnection span, List<Vec3> samples) {
        return new Section.Run(CARRIER, samples).anchored(anchor(span.from()), anchor(span.to()));
    }

    static void install(ServerLevel level, OverheadLineConnection span, ItemStack used) {
        if (!carries(span)) return;
        var type = used.getItem() instanceof OverheadLineEltricWire wire ? wire.lineType() : TRACTION;
        install(LineNetwork.get(level), span, curve(level, span), type);
    }

    static void install(LineNetwork net, OverheadLineConnection span, Section.Run curve, ResourceLocation type) {
        Line carrier = new Line(id(span), 0, CARRIER, span.wireDia() / 2, 1, List.of(curve),
                Line.End.bare(), Line.End.bare(), Label.EMPTY, List.of(), Map.of()).enclosed();
        net.install(carrier, List.of(new LinePreset(0, LinePreset.Mode.FIXED, path -> Line.create(type, 0, path))));
        splice(net, anchor(span.from()));
        splice(net, anchor(span.to()));
    }

    static void reshape(ServerLevel level, List<OverheadLineConnection> spans) {
        LineNetwork net = LineNetwork.get(level);
        Map<Line, List<Section>> curves = new HashMap<>();
        for (var span : spans) {
            if (carries(span)) net.find(id(span)).ifPresent(line -> curves.put(line, List.of(curve(level, span))));
        }
        net.reshape(curves);
    }

    // Only an unambiguous through arm can splice two matching fixed conductors.
    private static void splice(LineNetwork net, Section.Anchor anchor) {
        var spans = net.supportedBy(anchor).stream().map(net::line).filter(l -> l.type().equals(CARRIER)).toList();
        if (spans.size() != 2) return;
        var first = endpoint(net, spans.getFirst(), anchor);
        var second = endpoint(net, spans.getLast(), anchor);
        if (!first.wire().type().equals(second.wire().type())) return;
        if (net.mate(first.port()).isEmpty() && net.mate(second.port()).isEmpty())
            net.connect(first.port(), second.port());
    }

    private record Endpoint(Line wire, Line.Port port) {}

    private static Endpoint endpoint(LineNetwork net, Line span, Section.Anchor anchor) {
        var curve = (Section.Run) span.route().getFirst();
        boolean start = curve.start().orElseThrow().equals(anchor);
        var wire = net.fixedInsertAt(span.id(), 0, start ? 0 : net.path(span.id()).length()).orElseThrow();
        return new Endpoint(wire, (start ? wire.a() : wire.b()).port());
    }

    static Optional<Line> dismantle(LineNetwork net, OverheadLineConnection span) {
        if (!carries(span)) return Optional.empty();
        var carrier = net.find(id(span));
        carrier.ifPresent(line -> net.remove(line.id(), line.revision()));
        return carrier;
    }
}
