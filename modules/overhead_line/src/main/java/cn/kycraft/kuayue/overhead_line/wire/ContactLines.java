package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.pantograph.contact.OverheadLineContactWireSource;
import cn.kycraft.lattice.content.line.Label;
import cn.kycraft.lattice.content.line.Line;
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
    private static final String REF = "line:";

    private ContactLines() {}

    static boolean carries(OverheadLineConnection span) {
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

    /** Reference used by a pantograph's mechanical query. */
    public static String reference(UUID id) { return REF + id; }

    /** Looks up the fixed conductor under the selected bow contact, on the owning server thread. */
    public static Optional<Line> conductor(LineNetwork net, String reference) {
        if (!reference.startsWith(REF)) return Optional.empty();
        return net.fixedInsert(UUID.fromString(reference.substring(REF.length())), 0);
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
        Line first = net.fixedInsert(spans.getFirst().id(), 0).orElseThrow();
        Line second = net.fixedInsert(spans.getLast().id(), 0).orElseThrow();
        if (!first.type().equals(second.type())) return;
        var a = port(spans.getFirst(), first, anchor);
        var b = port(spans.getLast(), second, anchor);
        if (net.mate(a).isEmpty() && net.mate(b).isEmpty()) net.connect(a, b);
    }

    private static Line.Port port(Line span, Line insert, Section.Anchor anchor) {
        var curve = (Section.Run) span.route().getFirst();
        return (curve.start().orElseThrow().equals(anchor) ? insert.a() : insert.b()).port();
    }

    static void dismantle(LineNetwork net, OverheadLineConnection span) {
        if (carries(span)) net.find(id(span)).ifPresent(line -> net.remove(line.id(), line.revision()));
    }
}
