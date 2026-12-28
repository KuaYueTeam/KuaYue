package cn.kycraft.kuayue.interlocking.design;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.design.DiagramData.Anchor;
import cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import java.util.*;
import org.junit.jupiter.api.Test;

class RailGuideTest {
    private final InterlockingPlan plan = new InterlockingPlan();
    private final Map<String, List<Pt>> rails = new LinkedHashMap<>();
    private final Map<String, Anchor> seats = new LinkedHashMap<>();

    private void add(String span, String from, String to, Pt... line) {
        rails.put(span, List.of(line));
        plan.ends.put(span, new InterlockingPlan.Ends(from, to, span));
        for (var site : List.of(from, to)) {
            plan.sites.put(site, site);
            seats.put(site, new Anchor(site, "", 0, 0, 0));
        }
    }

    private RailGuide fork() {
        add("in", "A", "X", new Pt(0,0), new Pt(200,0));
        add("curve", "X", "Y", new Pt(200,0), new Pt(400,200), new Pt(600,200));
        add("out", "Z", "Y", new Pt(800,200), new Pt(600,200));
        add("loop", "X", "Z", new Pt(200,0), new Pt(500,-500), new Pt(800,200));
        add("stub", "Y", "P", new Pt(600,200), new Pt(660,300));
        add("bridge", "M", "N", new Pt(500,-100), new Pt(500,400));
        seats.put("Q1", new Anchor("T", "in", .25, 0, 0));
        seats.put("Q2", new Anchor("U", "out", .25, 0, 0));
        seats.put("end", new Anchor("T", "in", 1, 0, 0));
        return new RailGuide(rails, plan, seats);
    }

    @Test void followsShortestDrawnEdgesPastForksAndClipsAtBothSeats() {
        var guide = fork();
        var expected = List.of(new Pt(50,0), new Pt(200,0), new Pt(400,200), new Pt(750,200));
        assertEquals(expected, guide.between("Q1", "Q2"));
        assertEquals(expected.reversed(), guide.between("Q2", "Q1"));
        assertEquals(List.of(new Pt(50,0), new Pt(200,0)), guide.between("Q1", "end"));
        assertEquals(guide.between("X", "Y"), guide.between("end", "Y"));
        assertTrue(guide.between("X", "end").isEmpty());
        assertTrue(guide.between("A", "N").isEmpty(), "A crossing on screen does not join the two tracks");
        assertTrue(guide.between("A", "floating").isEmpty());
        var bundle = RailGuide.route(expected, new CircuitLeads.Pin(new Pt(103,0), true,0,0),
                new CircuitLeads.Pin(new Pt(697,200), false,0,0));
        assertTrue(bundle.contains(new Pt(200,0)));
        assertTrue(bundle.contains(new Pt(400,200)));
    }

    @Test void tiesUseTheSameBranchInEitherDirectionRegardlessOfInsertionOrder() {
        add("b", "A", "B", new Pt(0,0), new Pt(60,80), new Pt(120,0));
        add("a", "A", "B", new Pt(0,0), new Pt(60,-80), new Pt(120,0));
        var forward = new RailGuide(rails, plan, seats).between("A","B");
        assertEquals(rails.get("a"), forward);
        var copy = new LinkedHashMap<String, List<Pt>>();
        copy.put("a", rails.get("a"));
        copy.put("b", rails.get("b"));
        assertEquals(forward.reversed(), new RailGuide(copy, plan, seats).between("B", "A"));
    }

    private static CircuitSignals.Link link(String a, String b) {
        var receiving = new Page(b, "#contact");
        return new CircuitSignals.Link(new Page(a, "@proof"), receiving, receiving, 1);
    }

    @Test void busyThroatStaysInOneBandAndEveryLeadCanBeTraced() {
        add("leg", "X", "Y", new Pt(0,0), new Pt(400,0));
        var links = new ArrayList<CircuitSignals.Link>();
        var boxes = new HashMap<String, DigitalLeads.Box>();
        boxes.put("Y", new DigitalLeads.Box(new Pt(400,0),53,24,24));
        for (int i = 0; i < 40; i++) {
            var id = "source" + i;
            boxes.put(id, new DigitalLeads.Box(new Pt(0,60*i),53,24,24));
            seats.put(id, seats.get("X"));
            links.add(link(id, "Y"));
        }
        var guide = new RailGuide(rails, plan, seats);
        var drawing = new DigitalLeads(links, boxes, id -> id, guide);
        assertEquals(40, drawing.paths.size());
        for (var path : drawing.paths) {
            var points = path.points();
            var run = points.stream().filter(pt -> pt.y() < -30).findFirst().orElseThrow();
            assertTrue(run.y() >= -56);
            assertSame(path, drawing.near(new Pt(200, run.y()), .1));
        }
    }

    @Test void oppositeLeadsKeepSeparateLanesAndOnlyTheDiagonalIsClickable() {
        var guide = fork();
        var boxes = Map.of("A", new DigitalLeads.Box(new Pt(0,0),53,24,24),
                "Z", new DigitalLeads.Box(new Pt(800,200),53,24,24));
        var leads = new DigitalLeads(List.of(link("A","Z"), link("Z","A")), boxes, id -> id, guide);
        for (var path : leads.paths) {
            var points = path.points();
            assertEquals(boxes.get(path.pair().from()).center().add(0,24), path.start());
            assertEquals(boxes.get(path.pair().to()).center().add(0,-24), path.end());
            boolean diagonal = false;
            for (int i = 1; i < points.size(); i++) {
                var a = points.get(i - 1);
                var b = points.get(i);
                if (Math.abs(b.y() - a.y()) < 100 || Math.abs(b.x() - a.x()) < 100) continue;
                assertEquals(b.y() - a.y(), b.x() - a.x(), 1e-6);
                assertSame(path, leads.near(a.mix(b,.5), 1));
                assertNull(leads.near(a.mix(b,.5).add(0,30), 1));
                diagonal = true;
            }
            assertTrue(diagonal);
        }
    }
}
