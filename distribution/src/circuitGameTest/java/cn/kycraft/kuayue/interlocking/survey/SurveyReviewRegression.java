package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.StationSheet.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.TrackGraphLocation;

import net.createmod.catnip.data.Couple;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Regression assertions against the real three-station survey produced in this GameTest world. */
public final class SurveyReviewRegression {
    private final GameTestHelper test;
    private final List<String> results = new ArrayList<>(List.of("case,result"));

    private SurveyReviewRegression(GameTestHelper test) {
        this.test = test;
    }

    public static void run(GameTestHelper test, List<ItemStack> items) {
        var checks = new SurveyReviewRegression(test);
        checks.merge(items);
        checks.network(items);
        checks.mileageDirection(items);
        checks.rebind(items);
        checks.localEdits(items);
        try {
            Files.createDirectories(Path.of("v2-survey"));
            Files.write(Path.of("v2-survey/review-regression.csv"), checks.results);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private void check(boolean condition, String name) {
        test.assertTrue(condition, name);
        results.add(name + ",PASS");
        System.out.println("SURVEY_REVIEW_PASS " + name);
    }

    private void merge(List<ItemStack> items) {
        var base = StationSheet.of(items.get(1));
        var incoming = new StationSheet(base.document.copy());
        var old = base.visit(false);
        working(old);
        old.draft.preview = List.copyOf(old.adopted.path);
        RouteEdits.automatic(incoming.visit(false));
        var changed = SheetMerge.merge(base, incoming, false);
        check(
                !(changed.visit(false).draft != null
                                && !changed.visit(false).draft.preview.isEmpty())
                        && !(changed.visit(false).draft != null),
                "merge discards destination preview");
        check(
                changed.adopt().equals("请先预览正线") && !(changed.visit(false).adopted != null),
                "old path cannot reappear after merge");

        var first = StationSheet.of(items.get(1));
        var second = StationSheet.of(items.get(3));
        var joined = SheetMerge.merge(first, second, true);
        var routes = joined.document.routes.stream().filter(r -> r.service.direction() == RouteService.Direction.DOWN).toList();
        check(routes.size() == 2, "different intervals retain both routes");
        for (var source : List.of(first, second))
            check(
                    routes.stream()
                            .anyMatch(
                                    r ->
                                            PaperNetwork.matches(
                                                    r.start(), source.visit(false).start())),
                    "interval endpoint retained " + source.id());
        for (int i = 0; i < routes.size(); i++) {
            var point = routes.get(i).start().point;
            var loc = locate(point);
            check(loc != null, "merged interval retains its live endpoint " + i);
            joined.field(Mark.MILEAGE, loc, null, "K" + (91 + i) + "+001", Vec3.ZERO);
            long expected = (91L + i) * 1_000_000 + 1000;
            check(
                    routes.get(i).mileage.stream().anyMatch(m -> m.millimetres == expected),
                    "merged interval edits its own main-line section " + i);
        }
        var revision = SheetMerge.merge(first, new StationSheet(first.document.copy()), true);
        check(
                revision.document.routes.size() == first.document.routes.size(),
                "same interval revision replaces once");
        var output = items.get(1).copy();
        output.remove(cn.kycraft.lattice.core.saved.SavedSystem.ITEM_SAVE_ID.getEntry());
        joined.save(output);
        var saved = PaperArchive.read(test.getLevel(), PaperArchive.id(output)).orElseThrow();
        check(
                saved.routes.size() == joined.document.routes.size(),
                "external archive retains merged routes");
    }

    private void network(List<ItemStack> items) {
        var network = new PaperNetwork(items);
        var visit =
                network.visits.stream()
                        .filter(v -> v.source().name().equals("东河") && v.state().service.direction() == RouteService.Direction.DOWN)
                        .findFirst()
                        .orElseThrow();
        var before = network.mileage(visit).at(0);
        var index = new HashMap<PaperNetwork.Visit, Integer>();
        index.put(visit, 1);
        visit.route().id = UUID.randomUUID();
        visit.route().centres.add(new Located(new Point("caller", 0, Vec3.ZERO)));
        check(
                Objects.equals(index.get(visit), 1) && before.equals(network.mileage(visit).at(0)),
                "external result mutation preserves network and mileage");
        boolean immutable = false;
        try {
            network.visits().clear();
        } catch (UnsupportedOperationException expected) {
            immutable = true;
        }
        check(immutable, "public network collections are read only");

        var broken = items.get(1).copy();
        var missingId = UUID.randomUUID();
        broken.set(cn.kycraft.lattice.core.saved.SavedSystem.ITEM_SAVE_ID.getEntry(), missingId);
        var damaged = new ArrayList<>(items);
        damaged.set(1, broken);
        var absent = new ArrayList<>(items);
        absent.remove(1);
        var unavailable = new PaperNetwork(damaged);
        check(
                unavailable.sheetErrors.containsKey(missingId),
                "missing archive points to its own slot reference");
        check(
                !unavailable.conflicts.equals(new PaperNetwork(absent).conflicts),
                "unreadable chart differs from removed chart");
    }

    private void mileageDirection(List<ItemStack> items) {
        var copies = new ArrayList<ItemStack>();
        for (var item : items) {
            var copy = PaperArchive.copy(item);
            var sheet = StationSheet.of(copy);
            for (var route : sheet.document.routes) {
                route.mileage.clear();
                route.references.clear();
            }
            sheet.save(copy);
            copies.add(copy);
        }
        var a = StationSheet.of(copies.get(0));
        var downA =
                a.document.routes.stream()
                        .filter(r -> r.service.direction() == RouteService.Direction.DOWN)
                        .findFirst()
                        .orElseThrow();
        var mark = add(downA.mileage, new MileageMark());
        mark.point = downA.start().point;
        mark.millimetres = 1_000_000L;
        a.save(copies.get(0));
        var b = StationSheet.of(copies.get(2));
        var downB =
                b.document.routes.stream()
                        .filter(r -> r.service.direction() == RouteService.Direction.DOWN)
                        .findFirst()
                        .orElseThrow();
        var downRead = new PaperNetwork(copies).mileage(new PaperNetwork.Visit(b, downB));
        long downEntry = downRead.at(0).after();
        check(
                Objects.equals(downEntry + 1000, downRead.at(1).after()),
                "down direction strictly increases mileage after the shared entry");

        // Fixed global convention: UP strictly decreases mileage (-1), leaving DOWN untouched.
        var c = StationSheet.of(copies.get(4));
        var upC =
                c.document.routes.stream()
                        .filter(r -> r.service.direction() == RouteService.Direction.UP)
                        .findFirst()
                        .orElseThrow();
        var upMark = add(upC.mileage, new MileageMark());
        upMark.point = upC.start().point;
        upMark.millimetres = 2_000_000L;
        c.save(copies.get(4));
        var upB =
                b.document.routes.stream()
                        .filter(r -> r.service.direction() == RouteService.Direction.UP)
                        .findFirst()
                        .orElseThrow();
        var upRead = new PaperNetwork(copies).mileage(new PaperNetwork.Visit(b, upB));
        long upEntry = upRead.at(0).after();
        check(
                Objects.equals(upEntry - 1000, upRead.at(1).after()),
                "up direction strictly decreases mileage after the shared entry");
        check(
                PaperArchive.read(test.getLevel(), PaperArchive.id(copies.get(0)))
                        .orElseThrow()
                        .equals(a.document),
                "upstream edit leaves independent chart unchanged");
    }

    private void rebind(List<ItemStack> items) {
        var station = StationSheet.of(items.get(0));
        var stocks = station.document.stocks;
        var moved = stocks.getFirst();
        var aim = stocks.get(1).point;
        var old = moved.copy();
        var loc = locate(aim);
        check(loc != null, "replacement stock resolves to real track");
        var message = station.field(Mark.TRACK, loc, null, moved.name, Vec3.ZERO);
        check(
                message.equals("已存在股道 " + moved.name + "，请删除后重新登记或接着标") && moved.equals(old),
                "duplicate stock reports conflict without moving original");

        var route = station.document.routes.getFirst();
        var pin = add(route.adopted.via, new Waypoint());
        pin.point = moved.point;
        pin.stock = moved.id;
        working(route);
        route.draft.preview = List.copyOf(route.adopted.path);
        moved.pending = true;
        station.field(Mark.REBIND, loc, null, moved.name, Vec3.ZERO);
        check(
                !moved.pending && !offsets(pathOf(moved), aim).isEmpty(),
                "rebound stock path contains its new anchor");
        check(!old.path.equals(moved.path), "rebound stock discards previous range");
        check(
                route.pending() && !(route.draft != null && !route.draft.preview.isEmpty()),
                "rebound stock invalidates its dependent route");
    }

    private void localEdits(List<ItemStack> items) {
        var sheet = StationSheet.of(items.getFirst());
        var route = sheet.visit(false);
        var stock = sheet.document.stocks.getFirst();
        var point = stock.point;
        var pin = add(route.adopted.via, new Waypoint());
        pin.point = point;
        pin.stock = stock.id;
        working(route);
        route.draft.preview = List.copyOf(route.adopted.path);
        sheet.mode(Mode.TRACK);
        var player =
                new net.neoforged.neoforge.common.util.FakePlayer(
                        test.getLevel(),
                        new com.mojang.authlib.GameProfile(UUID.randomUUID(), "local-correction"));
        var item =
                new ItemStack(
                        cn.kycraft.kuayue.interlocking.signal.SignalModule.STATION_PLAN.getEntry());
        sheet.save(item);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, item);
        var menu = fieldMenu(player, sheet, point);
        menu.action(player, "removeTrack", stock.name);
        var changed = StationSheet.of(item);
        check(
                changed.document.stocks.stream().noneMatch(t -> t.id.equals(stock.id))
                        && changed.visit(false).pending()
                        && !(changed.visit(false).draft != null),
                "field menu deletes a stock and invalidates its adopted route and draft");

        sheet = StationSheet.of(items.getFirst());
        route = sheet.visit(false);
        var leg = pathOf(route).getFirst();
        point = sheet.map().pointAt(leg.edge(), (leg.from() + leg.to()) / 2);
        route.adopted.via.add(new Waypoint(point));
        int before = route.via().size();
        sheet.mode(Mode.ROUTE);
        sheet.save(item);
        menu = fieldMenu(player, sheet, point);
        menu.action(player, "removeVia", "");
        changed = StationSheet.of(item);
        check(
                changed.visit(false).via().size() == before
                        && changed.visit(false).draft.via.size() == before - 1
                        && (changed.visit(false).draft != null
                                && !changed.visit(false).draft.preview.isEmpty()),
                "field menu removes one waypoint in a preview while keeping adopted route");
        changed.adopt();
        changed.save(item);
        changed = StationSheet.of(item);
        check(
                changed.visit(false).via().size() == before - 1
                        && !(changed.visit(false).draft != null)
                        && !pathOf(changed.visit(false)).isEmpty(),
                "drawing adopts the corrected route");
    }

    private PaperMenu fieldMenu(
            net.minecraft.server.level.ServerPlayer player, StationSheet sheet, Point point) {
        var loc = locate(point);
        check(loc != null, "correction target resolves to actual track");
        player.setPos(point.xyz().x, point.xyz().y, point.xyz().z);
        var menu = new PaperMenu(player, PaperMenu.Kind.FIELD);
        menu.target = new FieldTarget(RailRef.of(loc), point, null, null, sheet.mode());
        return menu;
    }

    static TrackGraphLocation locate(Point point) {
        for (var graph : Create.RAILWAYS.trackNetworks.values())
            for (var node : graph.getNodes())
                for (var edge : graph.getConnectionsFrom(graph.locateNode(node)).values()) {
                    if (edge.isInterDimensional()) continue;
                    var loc = new TrackGraphLocation();
                    loc.graph = graph;
                    loc.edge = Couple.create(node, edge.node2.getLocation());
                    for (double d : new double[] {point.at(), edge.getLength() - point.at()}) {
                        if (d < 0 || d > edge.getLength()) continue;
                        loc.position = d;
                        var found = CreateSurveyRails.point(loc);
                        if (found.key().equals(point.key())
                                && found.xyz().distanceTo(point.xyz()) < .1) return loc;
                    }
                }
        return null;
    }
}
