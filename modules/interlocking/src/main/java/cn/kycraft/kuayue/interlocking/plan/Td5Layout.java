package cn.kycraft.kuayue.interlocking.plan;

import cn.kycraft.kuayue.interlocking.survey.*;

import static cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.key;

import java.util.*;

/** Saved drawing of one surveyed sheet. All coordinates use TD5 cell units. */
public record Td5Layout(
        String area,
        int columns,
        int rows,
        Map<String, Element> elements,
        List<Strip> strips,
        List<Fixture> fixtures,
        List<Label> labels,
        List<Junction> junctions,
        List<Cut> cuts) {
    public static final int WIDTH = 42, HEIGHT = 32;

    public enum Role {
        BUTTON,
        LAMP,
        BAND
    }

    public enum Hue {
        WHITE,
        GREEN,
        YELLOW,
        RED
    }

    public record Element(String name, Role role, String source, boolean maintained) {
        public Element(String name, Role role, String source) {
            this(name, role, source, false);
        }
    }

    public record XY(double x, double y) {
        XY mix(XY b, double t) {
            return new XY(x + (b.x - x) * t, y + (b.y - y) * t);
        }

        XY shift(double x, double y) {
            return new XY(this.x + x, this.y + y);
        }
    }

    public record Strip(String element, String track, List<XY> path) {
        public Strip {
            path = List.copyOf(path);
        }
    }

    /** Only the first lens of a signal symbol carries the signed offset to its post, in mm. */
    public record Fixture(String element, XY pos, Hue color, double radius, double post) {
        public Fixture(String element, XY pos, Hue color, double radius) {
            this(element, pos, color, radius, 0);
        }
    }

    public record Label(String text, XY pos, int size) {
        // Fig. 2-14. Typeset the index at draw time. The survey key and button
        // binding keep the original spelling, including ASCII I / II.
        public List<Label> runs(boolean flipped) {
            if (!text.matches("(?:[XS](?:[0-9]+|I{1,3}|IV|V|VI{1,3}|IX|X|[Ⅰ-Ⅹ]|F)|D[0-9]+)"))
                return List.of(this);
            String index = text.substring(1);
            if (index.matches("[IVX]+")) {
                int n =
                        List.of("I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X")
                                .indexOf(index);
                if (n >= 0) index = String.valueOf((char) ('Ⅰ' + n));
            }
            int small = Math.max(5, size * 3 / 4);
            double k = flipped ? -1 : 1;
            double width = small * (index.length() + .1);
            return List.of(
                    new Label(text.substring(0, 1), pos.shift(-k * width * .45 / WIDTH, 0), size),
                    new Label(
                            index,
                            pos.shift(k * size * .42 / WIDTH, k * size * .32 / HEIGHT),
                            small));
        }
    }

    public record Junction(
            String device,
            String name,
            XY pos,
            List<String> directions,
            List<List<XY>> arcs,
            Map<Integer, XY> exitTips) {
        public Junction {
            directions = List.copyOf(directions);
            arcs = arcs.stream().map(List::copyOf).toList();
            exitTips = Map.copyOf(exitTips);
        }
    }

    public record Cut(XY pos, double angle) {}

    public static String elementId(String area, String source, String code) {
        return key("td5/" + area + "/" + source + "/" + code);
    }

    public boolean isStockMiddle(Strip strip) {
        var element = elements.get(strip.element());
        return element != null
                && strip.element()
                        .equals(elementId(area, element.source(), strip.track() + "middle"));
    }

    public String bandId(String name) {
        return key("td5/" + area + "/draw/" + name);
    }

    public enum BlockKind {
        SEMI,
        D64_AUX,
        STATION,
        FB,
        JB,
        FB_MONITOR,
        JB_MONITOR,
        DIRECTION,
        REVERSE;

        /** Four-wire direction controls for reversible automatic block. */
        public boolean direction() {
            return this == DIRECTION || this == REVERSE;
        }

        public boolean d64() {
            return this == SEMI || this == D64_AUX || this == STATION;
        }

        public boolean send() {
            return this == FB || this == FB_MONITOR;
        }

        public boolean axle() {
            return this == D64_AUX || this == STATION || this == FB_MONITOR || this == JB_MONITOR;
        }
    }

    public static class Limit extends IllegalArgumentException {
        public Limit(String why) {
            super(why);
        }
    }

    public static Td5Layout generate(
            SurveyDocument doc,
            InterlockingPlan plan,
            Map<String, String> names,
            Map<String, String> paired,
            Td5Layout previous,
            Map<String, BlockKind> blockModes) {
        return generate(doc, plan, names, paired, previous, blockModes, new LinkedHashMap<>());
    }

    /** Label ownership is an authoring hint. The installed TD5 needs only the finished lettering. */
    public static Td5Layout generate(
            SurveyDocument doc, InterlockingPlan plan, Map<String, String> names,
            Map<String, String> paired, Td5Layout previous, Map<String, BlockKind> blockModes,
            Map<String, List<Integer>> lettering) {
        var next = new Td5Planner(doc, plan, names, paired, blockModes).generate(lettering);
        if (previous != null && previous.area().equals(next.area())) {
            previous.elements.forEach(
                    (id, e) -> {
                        if (e.source().equals("manual")) next.elements.put(id, e);
                    });
            for (var f : previous.fixtures)
                if (previous.elements.containsKey(f.element()) && "manual".equals(previous.elements.get(f.element()).source()))
                    next.fixtures.add(f);
            for (var strip : previous.strips)
                if (strip.track().isEmpty() && next.elements.containsKey(strip.element()))
                    next.strips.add(strip);
        }
        return next;
    }

    public Td5Layout copy() {
        return new Td5Layout(
                area,
                columns,
                rows,
                new LinkedHashMap<>(elements),
                new ArrayList<>(strips),
                new ArrayList<>(fixtures),
                new ArrayList<>(labels),
                new ArrayList<>(junctions),
                new ArrayList<>(cuts));
    }
}
