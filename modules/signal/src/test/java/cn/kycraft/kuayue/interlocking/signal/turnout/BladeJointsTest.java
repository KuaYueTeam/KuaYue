package cn.kycraft.kuayue.interlocking.signal.turnout;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class BladeJointsTest {
    // Two linear rail paths make the exact intersection and the gap easy to verify.
    private static BladeJoints crossing(double half, double width, double divergence) {
        return BladeJoints.fit(
                half, width, half - width, BladeJoints.clearance(width) / divergence);
    }

    @Test
    void gapsFollowMeasuredGaugeAndDivergence() {
        for (double half : new double[] {.55, .96, 1.32}) {
            for (double slope : new double[] {.14, .24, .6}) {
                var shape = crossing(half, .16, slope);
                assertNotNull(shape);
                double x = 2 * half / slope;
                var frog = BladeJoints.Frog.fit(.16, 30, spacing -> (2 * half - spacing) / slope);
                assertNotNull(frog);
                assertTrue(shape.toe() < 0 && shape.heel() < frog.throat());
                assertTrue(frog.throat() < x);
                assertEquals(x, frog.nose(), 1e-8);
                assertTrue(frog.fork() > x);
                assertEquals(.16, slope * frog.fork() - 2 * half, 1e-7);
                assertEquals(.5 * shape.joint(), shape.groove(shape.heel(), shape.heel()), 1e-9);
                for (int sign : new int[] {-1, 1}) {
                    double at = shape.heel() + sign * shape.joint();
                    assertEquals(0, shape.groove(at, shape.heel()), 1e-9);
                }
                assertTrue(frog.fork() < 30);
            }
        }
        assertTrue(crossing(1, .24, .3).travel() > crossing(1, .15, .3).travel());
    }

    @Test
    void onlyTheBladeToeTapers() {
        assertEquals(.24, BladeJoints.bladeWidth(0), 1e-9);
        assertEquals(1, BladeJoints.bladeWidth(1), 1e-9);
        double width = 0;
        for (int i = 0; i <= 100; i++) {
            double current = BladeJoints.bladeWidth(i / 100.);
            assertTrue(current >= width && current <= 1);
            width = current;
        }
    }

    @Test
    void nestedBladesSeatAgainstEachOtherAndShareOneThrow() {
        var s = crossing(.96, .25, .35);
        double stock = .96 - .25 / 2;
        double tip = .25 * BladeJoints.bladeWidth(0);
        var fixed = new BladeJoints.Head(.96, .25);
        var seated = fixed.seat(.96, tip);
        double outer = seated.centre();
        double inner = seated.seat(.96, tip).centre();
        assertEquals(stock, outer + tip / 2, 1e-9);
        assertEquals(outer - tip / 2, inner + tip / 2, 1e-9);
        assertEquals(s.travel(), s.opening(s.toe()), 1e-9);
        assertEquals(0, s.opening(s.heel()), 1e-9);
        for (int i = 0; i <= 100; i++) {
            double t = i / 100.;
            double closed = BladeJoints.seatedCentre(t, inner, .49, -1.2);
            double opposite = BladeJoints.seatedCentre(t, outer, .96, 0);
            double throwAt = s.opening(s.heel() * t);
            double distance = closed + opposite - throwAt;
            for (double stroke : new double[] {0, .25, .5, .75, 1}) {
                assertEquals(
                        distance,
                        closed - throwAt * (1 - stroke) + opposite - throwAt * stroke,
                        1e-9);
            }
        }
    }

    @Test
    void seatedBladeNeverReversesBeforeTheHeel() {
        for (double tip : new double[] {.81, .75, .69, .63})
            for (double target : new double[] {.3, .6, .96})
                for (double slope : new double[] {-2, 0, 2}) {
                    double previous = BladeJoints.seatedCentre(0, tip, target, slope);
                    for (int step = 1; step <= 100; step++) {
                        double current = BladeJoints.seatedCentre(step / 100., tip, target, slope);
                        assertTrue(
                                current >= Math.min(previous, target) - 1e-9
                                        && current <= Math.max(previous, target) + 1e-9);
                        previous = current;
                    }
                    assertEquals(target, previous, 1e-9);
                }
    }

    @Test
    void wingsTurnContinuouslyWithoutEnteringTheFlangeway() {
        for (double other : new double[] {.7, 1, 1.25, 1.4}) {
            double previous = 0;
            for (int i = 275; i >= -100; --i) {
                double q = i / 100.;
                var wing = BladeJoints.Frog.wing(q, other);
                assertTrue(wing.shift() >= 0);
                assertTrue(q + wing.shift() >= 1.25 * other - 1e-9);
                double eps = 1e-6;
                double tangent =
                        (BladeJoints.Frog.wing(q - eps, other).shift()
                                        - BladeJoints.Frog.wing(q + eps, other).shift())
                                / (2 * eps);
                assertEquals(wing.blend(), tangent, 1e-6);
                assertTrue(wing.blend() >= previous);
                previous = wing.blend();
            }
            assertEquals(1, previous, 1e-9);
        }
    }

    @Test
    void overlappingApproachesJoinThePreviousNoseWithoutAStep() {
        var frog = new BladeJoints.Frog(6, 9, 10);
        for (double fork : new double[] {6.4, 7.5, 8.3}) {
            assertEquals(new BladeJoints.Frog.Wing(0, 0), frog.approach(fork, fork, 9 - fork, 1));
            var next = frog.approach(fork + 1e-5, fork, 9 - fork - 1e-5, 1);
            assertEquals(0, next.shift(), 1e-9);
            assertEquals(0, next.blend(), 1e-9);
            for (double u : new double[] {9, 9.25, 9.7, 10}) {
                assertEquals(BladeJoints.Frog.wing(9 - u, 1), frog.approach(u, fork, 9 - u, 1));
            }
        }
    }

    @Test
    void eachWingRunsBesideTheOtherExitForTheLengthOfTheBluntNose() {
        for (double angle : new double[] {0, 15, 30, 45, 60}) {
            double c = Math.cos(Math.toRadians(angle));
            double straight = BladeJoints.Frog.projectedWidth(.25, 1);
            double diagonal = BladeJoints.Frog.projectedWidth(.25, c);
            assertEquals(.25, diagonal * c, 1e-9);
            assertEquals(diagonal, BladeJoints.Frog.projectedWidth(.25, -c), 1e-9);
            double head = (straight + diagonal) * .5;
            for (double rail : new double[] {straight, diagonal}) {
                for (int i = 0; i <= 100; i++) {
                    double q = -i / 100.;
                    var wing = BladeJoints.Frog.wing(q, rail / head);
                    double centre = (q + wing.shift()) * head;
                    // The wing is parallel to the exit at the fork. A quarter
                    // of a head remains clear between the two working faces.
                    assertTrue(centre - rail >= .25 * rail - 1e-9);
                    if (i == 100) assertEquals(.25 * rail, centre - rail, 1e-9);
                }
            }
        }
    }

    @Test
    void halvesMakeOneFlatHeadThenSeparateAlongTheOriginalRunningEdges() {
        for (double left : new double[] {.18, .25, .36}) {
            double right = .25;
            double mean = .5 * (left + right);
            for (int i = 0; i <= 100; i++) {
                double q = -i / 100.;
                double share = BladeJoints.Frog.share(q);
                double leftFace = q * mean - left * .5;
                double rightFace = right * .5;
                if (i == 0) assertEquals(mean, rightFace - leftFace, 1e-9);
                assertEquals(leftFace + left * share, rightFace - right * share, 1e-9);
                if (i == 100) assertEquals(1, share, 1e-9);
            }
        }
    }

    @Test
    void shortCurvesHaveNoInventedCrossing() {
        assertNull(BladeJoints.Frog.fit(.25, 3, q -> Double.NaN));
        assertNull(BladeJoints.fit(0, .25, 1, 5));
        assertNull(BladeJoints.fit(.96, .25, .05, 5));
    }

    @Test
    void adjacentHeadsDetermineSeatsAndThrow() {
        var fixed = new BladeJoints.Head(.96, .25);
        var outer = fixed.seat(1, .06);
        var inside = outer.seat(1, .035);
        assertEquals(fixed.inside(), outer.centre() + .03, 1e-9);
        assertEquals(outer.inside(), inside.centre() + .0175, 1e-9);
        assertEquals(.5, outer.seat(.5, .25).centre());
        var a = BladeJoints.fit(.96, .25, outer.inside(), 4);
        var b = BladeJoints.fit(.96, .25, inside.inside(), 4);
        assertEquals(a.travel(), b.travel());
        assertTrue(BladeJoints.fit(.96, .25, .22, 4).travel() < a.travel());
    }
}
