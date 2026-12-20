package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.StationSheet.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import com.simibubi.create.content.trains.graph.TrackGraphLocation;
import com.simibubi.create.content.trains.track.TrackTargetingBehaviour;

import net.createmod.catnip.data.Couple;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;

import java.nio.file.Files;
import java.util.*;
import java.util.function.*;

/** Real blocks, Create propagation and item/menu operations; no substituted graph. */
public final class RailAddressAcceptance extends PaperAcceptance {
    private final Function<String, TrackTargetingBehaviour<?>> target;
    private ItemStack original;
    private ItemStack oldInterval;
    private SurveyRails frozen;
    private Point boundary;
    private UUID device;

    public RailAddressAcceptance(
            GameTestHelper test,
            BiFunction<Integer, Integer, BlockPos> rail,
            Function<String, BlockPos> signal,
            Function<String, TrackTargetingBehaviour<?>> target) {
        super(test, rail, signal, "轨位回归线");
        this.target = target;
    }

    public void beforeSubdivision() {
        original = survey("轨位验收站", "ADDR", 12, 0);
        field(original, Mark.TRACK, "3", rail.apply(12, 0));
        field(original, Mark.EXTEND, "3", rail.apply(49, 0));
        route(original, signal.apply("west"), signal.apply("east"));
        var sheet = StationSheet.of(original);
        var stock = sheet.document.stocks.getFirst();
        check(stock.pins.size() == 2, "initial stock includes the player's turnout pick");
        frozen = sheet.document.map;
        boundary = CreateSurveyRails.point(target.apply("east").determineGraphLocation());
        device = target.apply("east").getEdgePoint().getId();

        var graph = target.apply("east").determineGraphLocation().graph;
        var curve =
                graph.getNodes().stream()
                        .flatMap(
                                n ->
                                        graph
                                                .getConnectionsFrom(graph.locateNode(n))
                                                .values()
                                                .stream())
                        .filter(e -> e.isTurn())
                        .findFirst()
                        .orElseThrow();
        var loc = new TrackGraphLocation();
        loc.graph = graph;
        loc.edge = Couple.create(curve.node1.getLocation(), curve.node2.getLocation());
        loc.position = 1.5;
        var reference = RailRef.of(loc);
        var frozenNode = reference.from();
        var resolved = Objects.requireNonNull(reference.resolve(graph));
        resolved.edge.getFirst().dimension = net.minecraft.world.level.Level.NETHER;
        resolved.edge.getFirst().yOffsetPixels += 8;
        check(
                reference.from().equals(frozenNode) && graph.locateNode(frozenNode) != null,
                "resolved track location cannot mutate the drawing or the live graph nodes");
        var picked = CreateSurveyRails.point(loc);
        loc.edge = loc.edge.swap();
        loc.position = curve.getLength() - loc.position;
        check(
                picked.key().equals(CreateSurveyRails.point(loc).key()),
                "both directions address the same real curve position");
        oldInterval = survey(null, "", 70, 0);
    }

    public void afterSubdivision() {
        var current = CreateSurveyRails.point(target.apply("east").determineGraphLocation());
        check(
                !boundary.edge().equals(current.edge()),
                "new turnout really subdivided the signal's Create edge");
        check(
                boundary.key().equals(current.key()),
                "signal address survives Create edge subdivision");
        var replacement = survey("轨位验收站", "ADDR", 12, 0);
        var incoming = StationSheet.of(original);
        var destination = StationSheet.of(replacement);
        var transferred = SheetMerge.merge(destination, incoming, false);
        var track = transferred.document.stocks.getFirst();
        check(!track.pending, "transcription preserves stock after subdivision");
        check(track.pins.size() == 2, "transcription retains every turnout pick");
        for (var pin : track.pins)
            check(
                    transferred.map().rail(pin) != null,
                    "copied pick resolves in the receiving chart " + pin.at());
        check(
                !transferred.visit(false).pending(),
                "same physical main line survives different edge partitions");
        var merged = SheetMerge.merge(destination, incoming, true);
        check(
                !merged.document.stocks.getFirst().pending
                        && merged.document.stocks.getFirst().pins.size() == 2,
                "geometry merge also retains the stock and every turnout pick");
        var right = survey(null, "", 70, 0);
        var oldRight = StationSheet.of(oldInterval);
        var newRight = StationSheet.of(right);
        var expanded = SheetMerge.merge(oldRight, newRight, true);
        check(
                expanded.map().rails.stream()
                        .anyMatch(r -> r.source() != null && !r.source().straight()),
                "incoming new turnout and its curved branch survive geometry merge");
        var untouched = newRight.document.copy();
        boolean rejected = false;
        try {
            SheetMerge.merge(newRight, oldRight, true);
        } catch (IllegalArgumentException e) {
            rejected = e.getMessage().contains("连接关系不同");
        }
        check(
                rejected && untouched.equals(newRight.document),
                "missing incoming turnout is reported instead of detaching the retained branch");
        check(
                joinedBoundaries(List.of(incoming.map(), StationSheet.of(right).map()))
                        .contains(boundary.key()),
                "old station and independently surveyed new interval share their boundary");
        check(
                PaperNetwork.sameLine(
                        new PaperNetwork.Visit(incoming, incoming.visit(false)),
                        new PaperNetwork.Visit(destination, destination.visit(true))),
                "independent charts registered with the same card share line identity");
        var next = survey("接续验收站", "NEXT", 82, 0);
        route(next, signal.apply("next"), signal.apply("last"));
        var network = new PaperNetwork(List.of(original, right, next));
        check(
                network.links().stream()
                        .anyMatch(
                                link ->
                                        link.from().source().id().equals(incoming.id())
                                                && link.to()
                                                        .source()
                                                        .id()
                                                        .equals(StationSheet.of(next).id())),
                "atlas infers a route between old and new charts using their own graph edges");
        field(original, Mark.MILEAGE, "K7+123", rail.apply(49, 0));
        check(
                StationSheet.of(original).visit(false).mileage.stream()
                        .anyMatch(m -> m.millimetres == 7_123_000),
                "player can still mark a frozen drawing after graph subdivision");
        check(
                frozen.equals(StationSheet.of(original).document.map),
                "field operation leaves the frozen base map untouched");
    }

    public void afterReplacement() {
        var binding = target.apply("east");
        check(
                !device.equals(binding.getEdgePoint().getId()),
                "replacement signal has a different device UUID");
        check(
                boundary.key().equals(CreateSurveyRails.point(binding.determineGraphLocation()).key()),
                "replacement signal at the same rail position retains its chart address");
        check(
                frozen.equals(StationSheet.of(original).document.map),
                "signal replacement does not resurvey the old chart");
        try {
            Files.createDirectories(OUT);
            var csv = new ArrayList<>(List.of("case,result"));
            for (var row : evidence) csv.add("\"" + row.replace("\"", "\"\"") + "\",PASS");
            Files.write(OUT.resolve("rail-address-regression.csv"), csv);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        System.out.println("RAIL ADDRESS GAME PASS " + evidence.size());
    }
}
