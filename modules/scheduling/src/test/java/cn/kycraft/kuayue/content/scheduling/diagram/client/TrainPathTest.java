package cn.kycraft.kuayue.content.scheduling.diagram.client;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class TrainPathTest {
    @Test
    void normalDirectionDefaultsAndReverseSelectionUseTheChosenPhysicalPath() throws Exception {
        var lines = cn.kycraft.kuayue.content.scheduling.diagram.SurveyLines.read(
                cn.kycraft.kuayue.interlocking.survey.DiagramAtlas.scan());
        var routes = lines.stream().map(l -> new Route("同卡", l)).toList();
        var path = new TrainPath(routes, 1, null);
        assertTrue(path.at(0).exit.up());
        assertEquals(1, path.at(0).track);
        path.direct(0, false);
        path.onward(1, new TrainPath.Exit(1, 1, false));
        var legs = path.legs("K51");
        assertEquals(7000, legs.get(0).metres(lines.getFirst()));
        assertEquals(6300, legs.get(1).metres(lines.getLast()));
        assertTrue(routes.get(1).reverse(legs.get(1).up()));
        assertEquals(0, path.at(1).track);
        assertEquals(1, path.at(2).track);
        var changed = new Route("同卡", lines.getFirst(), Primary.DECREASING);
        var up = new TrainPath(List.of(changed), 0, null);
        assertTrue(up.at(0).exit.up());
        assertEquals(0, up.at(0).track);
    }

    private Station station(String name) {
        return new Station(
                UUID.randomUUID(),
                name,
                List.of(new Track(UUID.randomUUID(), "Ⅰ"), new Track(UUID.randomUUID(), "3")),
                0,
                1);
    }

    private Route route(String name, Station... stations) {
        return new Route(
                name,
                new Line(
                        UUID.randomUUID(),
                        name,
                        List.of(stations),
                        Collections.nCopies(stations.length - 1, new Section(1200, 1400))));
    }

    @Test
    void editOnwardRouteKeepPreviousCallsAndReopen() {
        var b = station("乙");
        var d = station("丁");
        var routes =
                List.of(
                        route("甲乙丙", station("甲"), b, station("丙")),
                        route("支线", d, b),
                        route("联络", d, station("戊")),
                        route("同名", station("乙"), station("己")));
        var path = new TrainPath(routes, 0, null);
        var main = new TrainPath.Exit(0, 1, false);
        var branch = new TrainPath.Exit(1, 1, true);
        assertEquals(List.of(main, branch), path.choices(1));
        path.at(1).dwell.derive(44);
        path.at(1).run.derive(195);
        path.at(1).track = 1;
        path.at(2).run.derive(500);
        path.onward(1, branch);
        path.at(1).number = "K102";
        assertEquals(0, path.at(2).run.seconds());
        assertEquals(44, path.at(1).dwell.seconds());
        assertEquals(195, path.at(1).run.seconds());
        assertEquals(1, path.at(1).track);
        assertEquals(d, path.at(2).station);
        path.onward(2, new TrainPath.Exit(2, 0, false));
        assertEquals("戊", path.at(3).station.name());
        assertEquals("K102", path.legs("K101").getLast().number());
        path.at(1).number = "K104";
        assertEquals("K104", path.legs("K101").getLast().number());
        var request =
                new Request(
                        "K101",
                        true,
                        new Stock("客", 100, 1, 1),
                        0,
                        path.stops(),
                        true,
                        true,
                        List.of(0),
                        null,
                        0,
                        path.legs("K101"));
        var edited = new TrainPath(routes, 0, request);
        assertEquals(request.stops(), edited.stops());
        assertEquals(request.legs(), edited.legs("K101"));
        edited.onward(1, main);
        assertEquals("K104", edited.legs("K101").getLast().number());
        edited.at(1).number = "";
        assertEquals(3, edited.size());
        assertEquals("丙", edited.at(2).station.name());
        assertEquals("K101", edited.legs("K101").getLast().number());
        edited.endAt(1);
        assertEquals(2, edited.size());
        edited.endAt(2);
        assertEquals(3, edited.size());
    }

    @Test
    void speedEditsOnlyPureTimeAndEditingTimeUpdatesSpeed() {
        var b = station("乙");
        var routes =
                List.of(route("甲乙丙", station("甲"), b, station("丙")), route("丁乙", station("丁"), b));
        var path = new TrainPath(routes, 0, null);
        path.at(1).run.derive(7200);
        path.at(1).acc.derive(180);
        path.at(1).brake.derive(90);
        path.speedInput(1, "54");
        assertEquals(5760, path.at(1).run.seconds());
        path.speedInput(1, "");
        assertEquals(7200, path.at(1).run.seconds());
        path.speedInput(1, "54");
        path.speedInput(2, "50");
        path.onward(1, new TrainPath.Exit(1, 1, true));
        path.at(1).number = "K2";
        assertEquals(
                new Standard(new Interval(5760), new Interval(180), new Interval(90)),
                path.stops().get(1).standard());
        assertNull(path.stops().get(2).standard());
        var train =
                new Request(
                        "K1",
                        true,
                        new Stock("客", 100, 1, 1),
                        0,
                        path.stops(),
                        true,
                        true,
                        List.of(0),
                        null,
                        0,
                        path.legs("K1"));
        var loaded = new TrainPath(routes, 0, train);
        assertEquals(path.stops(), loaded.stops());
        assertEquals("54.00", loaded.speedText(1));
        loaded.speedInput(1, "60");
        loaded.at(1).run.derive(7200);
        loaded.timeInput(1);
        assertEquals("43.20", loaded.speedText(1));
        assertEquals(180, loaded.stops().get(1).standard().startExtra().railwaySeconds());
        assertEquals(90, loaded.stops().get(1).standard().stopExtra().railwaySeconds());
        assertEquals(7200, loaded.stops().get(1).standard().through().railwaySeconds());
    }

    @Test
    void pickAnyEndpointsAndRestoreTheOuterSectionsInEitherDirection() {
        var routes =
                List.of(
                        route(
                                "正线",
                                station("甲"),
                                station("乙"),
                                station("丙"),
                                station("丁"),
                                station("戊")));
        for (boolean up : new boolean[] {true, false}) {
            var path = new TrainPath(routes, 0, null);
            path.direct(0, up);
            var original = path.legs("K1");
            path.at(2).track = 1;
            path.speedInput(2, "42");
            path.endAt(3);
            path.startAt(1, "K1");
            assertEquals(original.subList(1, 3), path.legs("K1"));
            assertEquals(1, path.at(1).track);
            assertEquals("42", path.speedText(1));
            assertEquals(-1, path.earliest());
            assertEquals(3, path.latest());
            assertEquals(up ? "戊" : "甲", path.endpoint(-1).name());
            assertEquals(up ? "甲" : "戊", path.endpoint(3).name());
            path.startAt(-1, "K1");
            path.endAt(4);
            assertEquals(original, path.legs("K1"));
            assertEquals("42", path.speedText(2));
        }
    }

    @Test
    void startAtJunctionKeepsOutgoingNumberAndMapsPlatformsByIdentity() {
        var b = station("乙");
        var b2 = new Station(b.id(), b.name(), b.tracks().reversed(), 0, 1);
        var routes =
                List.of(
                        route("干线", station("甲"), b, station("丙")),
                        route("支线", station("丁"), station("戊"), b2));
        var path = new TrainPath(routes, 0, null);
        path.at(1).number = "K102";
        path.onward(1, new TrainPath.Exit(1, 2, true));
        path.speedInput(2, "55");
        path.at(2).number = "  ";
        assertEquals("K102", path.legs("K101").getLast().number());
        path.at(1).number = "";
        assertEquals("K101", path.legs("K101").getLast().number());
        path.at(1).number = "K102";
        String first = path.startAt(1, "K101");
        assertEquals("K102", first);
        assertEquals(2, path.at(0).row);
        assertEquals(1, path.at(0).track);
        assertEquals("", path.at(0).number);
        assertEquals("55", path.speedText(1));
        assertEquals(new Leg(1, 2, 1, "K102"), path.legs(first).getFirst());
        assertEquals(new Leg(1, 1, 0, "K102"), path.legs(first).getLast());
        path.onward(0, new TrainPath.Exit(0, 1, false));
        assertEquals(new Leg(0, 1, 2, "K102"), path.legs(first).getFirst());
        assertEquals(0, path.at(0).track);
        assertEquals(1, path.at(0).row);
    }

    @Test
    void sharedDraftKeepsBranchTrackAndUnfinishedInputAndRejectsDisconnectedLegs() {
        var b = station("乙");
        var routes = List.of(route("甲乙丙", station("甲"), b, station("丙")),
                route("支线", station("丁"), b));
        var first = new TrainPath(routes, 0, null);
        first.onward(1, new TrainPath.Exit(1, 1, true));
        first.at(1).track = 1;
        first.at(1).number = "K27";
        first.at(1).dwell.derive(45);
        first.speedInput(2, "12.");
        var tag = new net.minecraft.nbt.CompoundTag();
        first.capture(tag);
        var second = new TrainPath(routes, 0, null);
        assertTrue(second.restore(tag));
        assertEquals(first.at(1).exit, second.at(1).exit);
        assertEquals("丁", second.at(2).station.name());
        assertEquals("K27", second.at(1).number);
        assertEquals(1, second.at(1).track);
        assertEquals(45, second.at(1).dwell.seconds());
        assertEquals("12.", second.speedText(2));
        int[] damaged = tag.getIntArray("form.visits");
        damaged[10] = 0;
        damaged[11] = 0;
        tag.putIntArray("form.visits", damaged);
        assertFalse(second.restore(tag));
        assertEquals("丁", second.at(2).station.name());
    }
}
