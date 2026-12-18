package cn.kycraft.kuayue.interlocking.ponder;

import static cn.kycraft.kuayue.interlocking.ponder.Lesson.*;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class RunningLessonTest {
    private RunningLesson at(Lesson lesson, double t) {
        return new RunningLesson(lesson, t, 3);
    }

    @Test
    void noOvertakingThroughTheStandingFreight() {
        for (var lesson : new Lesson[] {PASS, CABIN, FREE}) {
            for (int tick = 0; tick <= lesson.length(); tick++) {
                var r = at(lesson, tick / 20.);
                double tail = r.freight() - RunningLesson.LENGTH;
                if (tail < r.sidingStart())
                    assertTrue(r.express() + 11.5 < tail, lesson + " " + tick);
                if (r.express() + 11.5 >= 70) {
                    assertEquals(0, r.blade(), 1e-9);
                    assertTrue(tail > r.sidingStart());
                }
            }
        }
    }

    @Test
    void theLongFreightStopsAtTheSameSiteWithItsLastWagonStillOutsideX() {
        var stopped = at(STOPS, 18);
        for (int tick = 5 * 20; tick <= ENDS.length(); tick++) {
            var train = at(ENDS, tick / 20.);
            assertEquals(stopped.freight(), train.freight(), .001);
            assertTrue(train.freight() > train.sidingStart());
            assertTrue(train.rear() + 10 < RunningLesson.WEST);
            assertEquals(1, train.blade());
        }
    }

    @Test
    void surveyTrainLeavesThroughTheEastEndWithoutBeingReset() {
        var parked = at(NAME, 4);
        assertTrue(parked.rear() > parked.sidingStart());
        assertTrue(parked.sidingDepartureOpen());
        double last = parked.freight();
        for (int tick = 80; tick <= NAME.length(); tick++) {
            var now = at(NAME, tick / 20.);
            assertTrue(now.freight() >= last && now.freight() - last < .81);
            assertEquals(1, now.eastBlade());
            last = now.freight();
        }
        assertFalse(at(NAME, 8).sidingDepartureOpen());
        assertTrue(at(NAME, 14).rear() > 185);
        assertTrue(at(PASS, PASS.length() / 20.).express() > 280);
    }

    @Test
    void twoWhatIfsReturnToTheSameRedSignalWithoutAnotherMovement() {
        assertFalse(at(CROSS, 8).exampleOpen());
        var misplaced = at(CROSS, 21);
        assertTrue(misplaced.wrongTrack() && misplaced.freight() > 89);
        assertTrue(misplaced.hypothetical());
        assertEquals(0, misplaced.blade());
        for (double extra : new double[] {0, 2.8, 4}) {
            var impact = new RunningLesson(CROSS, RunningLesson.IMPACT, extra);
            assertTrue(impact.worksite());
            assertEquals(1, impact.blade());
            assertEquals(113.5, impact.freight() - extra, .001);
            assertTrue(impact.hypothetical());
        }
        assertEquals(57 * 20, CROSS.length());
        assertEquals(0, at(CROSS, 22).blade());
        assertEquals(.5, at(CROSS, 24.75).blade(), .0001);
        assertEquals(1, at(CROSS, 27).blade());
        int releases = 0;
        var camera = new CameraPath(CROSS);
        for (int tick = 1; tick <= CROSS.length(); tick++) {
            var r = at(CROSS, tick / 20.);
            var previous = at(CROSS, (tick - 1) / 20.);
            if (r.exampleOpen() && !previous.exampleOpen()) releases++;
            if (r.exampleOpen()) assertTrue(r.freight() - RunningLesson.FIRST < RunningLesson.WEST);
            if (r.freight() < previous.freight()) {
                assertTrue(r.resetAtCut());
                assertTrue(camera.cutAt(tick));
            }
            if (r.time() >= RunningLesson.BACK_TO_X) {
                assertFalse(r.hypothetical());
                assertFalse(r.worksite());
                assertEquals(at(CROSS, 0).freight(), r.freight());
                assertEquals(0, r.blade());
            }
        }
        assertEquals(2, releases);
        assertTrue(
                LessonSounds.forPage(CROSS).stream()
                        .allMatch(c -> c.tick() < RunningLesson.BACK_TO_X * 20));
        assertEquals(camera.at(1), camera.at(48));
        assertEquals(camera.at(6), camera.at(24));
    }

    @Test
    void workerStaysUprightUntilContactAndFallsClearOfTheTrain() {
        double t = RunningLesson.IMPACT;
        var contact = at(CROSS, t);
        assertEquals(contact.freight() - contact.sidingExtra(), contact.worker().z(), .001);
        assertEquals(contact.worker(), at(CROSS, t - .05).worker());
        assertEquals(0, contact.worker().tilt());
        var falling = at(CROSS, t + .3).worker();
        assertTrue(falling.x() < contact.worker().x() && falling.y() > contact.worker().y());
        assertTrue(falling.tilt() > 0 && falling.tilt() < 90);
        var down = at(CROSS, t + 1).worker();
        assertEquals(90, down.tilt());
        assertTrue(contact.worker().x() - down.x() > 3);
        // Even the outer corner of the head must rest on the grass at x >= 0.
        double yaw = Math.toRadians(down.yaw());
        assertTrue(down.x() - 1.9 * Math.cos(yaw) - .26 * Math.sin(yaw) > 0);
        assertEquals(down, at(CROSS, t + 4).worker());
        assertTrue(at(CROSS, t + 4).freight() - contact.sidingExtra() > down.z());
    }

    @Test
    void selectsEachEndBeforeMovingTheTrainOrOpeningTheSignal() {
        assertFalse(at(PARALLEL, RunningLesson.SECOND_END).eastRoute());
        assertTrue(at(PARALLEL, 24).eastRoute());
        assertFalse(at(PARALLEL, 23).eastOpen());
        assertTrue(at(PARALLEL, 25).eastOpen());
        assertEquals(at(PARALLEL, 18).eastArrival(), at(PARALLEL, 28).eastArrival());
        assertEquals(at(PARALLEL, 18).freight(), at(PARALLEL, 28).freight());
        assertEquals(1, at(FREE, RunningLesson.NEXT_END).blade());
        assertFalse(at(FREE, 38).mainRoute());
        assertTrue(at(FREE, RunningLesson.NEXT_CLEAR).mainRoute());
        assertEquals(0, at(FREE, RunningLesson.NEXT_CLEAR).blade());
    }

    @Test
    void changingDaysDoesNotDisplaceTheFreightOnTrackThree() {
        var path = new CameraPath(THROUGH);
        var start = path.at(101);
        var end = path.at(107);
        assertEquals(start.z(), end.z(), .001);
        assertEquals(start.width(), end.width(), .001);
        assertEquals(path.at(91), path.at(104));
        assertEquals(path.at(95), path.at(109));
        assertTrue(at(THROUGH, 103.95).blockedBeyondStation());
        assertFalse(at(THROUGH, 104).blockedBeyondStation());
        var previous = at(THROUGH, THROUGH.length() / 20.);
        assertTrue(previous.express() > 254);
        for (int i = 0; i <= CABIN.length(); i++) {
            var next = at(CABIN, i / 20.);
            assertEquals(previous.freight(), next.freight(), .001);
            assertEquals(previous.blade(), next.blade(), .001);
            assertTrue(next.rear() > next.sidingStart());
        }
    }

    @Test
    void seekingIsReproducibleAndNoPageSpins() {
        for (var lesson : Lesson.values()) {
            var camera = new CameraPath(lesson);
            double rotation = 0;
            for (int tick = 1; tick <= lesson.length(); tick++) {
                if (camera.cutAt(tick)) {
                    rotation = 0;
                    continue;
                }
                double d = camera.at(tick / 20.).yaw() - camera.at((tick - 1) / 20.).yaw();
                rotation = Math.signum(rotation) == Math.signum(d) ? rotation + d : d;
                assertTrue(Math.abs(rotation) < 180, lesson + " at " + tick);
            }
        }
        assertFalse(new CameraPath(NAME).cutAt(630));
        var camera = new CameraPath(THROUGH);
        var wide = camera.at(104);
        camera.at(116);
        camera.at(31);
        assertEquals(wide, camera.at(104));
    }

    @Test
    void nonStopTrainNeedsBothEndsAndBothSignals() {
        for (int tick = 73 * 20; tick < 104 * 20; tick++) {
            var r = at(THROUGH, tick / 20.);
            assertTrue(r.blockedBeyondStation());
            assertFalse(r.throughExit());
            assertTrue(r.expressBefore(RunningLesson.WEST));
        }
        var camera = new CameraPath(THROUGH);
        assertTrue(camera.cutAt(104 * 20));
        assertTrue(camera.cutAt(107 * 20));
        assertFalse(at(THROUGH, 107).throughExit());
        assertFalse(at(THROUGH, 110).throughEntry());
        assertFalse(at(THROUGH, 107).blockedBeyondStation());
        assertTrue(at(THROUGH, 77).throughEntry());
        assertFalse(at(THROUGH, 77).throughExit());
        assertTrue(at(THROUGH, 113).throughEntry());
        assertTrue(at(THROUGH, 112).throughExit());
        assertFalse(at(THROUGH, 118).throughEntry());
        assertTrue(at(THROUGH, 118).throughExit());
        assertFalse(at(THROUGH, 124).throughExit());
        for (int frame = 0; frame < THROUGH.length() * 3; frame++) {
            var r = at(THROUGH, frame / 60.);
            if (r.throughEntry() || r.throughExit()) {
                assertEquals(0, r.blade(), 1e-9);
                assertEquals(0, r.eastBlade(), 1e-9);
            }
            if (r.express() >= 30 && r.express() <= 216) {
                assertTrue(r.rear() > r.sidingStart());
                assertEquals(
                        18., 60 * (at(THROUGH, (frame + 1) / 60.).express() - r.express()), 1e-8);
            }
        }
    }

    @Test
    void operatorRunsFromTheWestToTheEastBeforeTheSecondTurnoutMoves() {
        var path = new CameraPath(THROUGH);
        assertEquals(73, RunningLesson.operatorZ(37));
        assertEquals(184, RunningLesson.operatorZ(58));
        assertEquals(128.5, RunningLesson.operatorZ(47.5), .0001);
        double last = 73;
        for (int frame = 37 * 60; frame <= 58 * 60; frame++) {
            double t = frame / 60.;
            double z = RunningLesson.operatorZ(t);
            assertTrue(z >= last && (z - last) * 60 <= 5.62);
            assertEquals(1, at(THROUGH, t).eastBlade());
            assertEquals(0, at(THROUGH, t).blade());
            assertFalse(path.cutAt((int) (t * 20)));
            assertEquals(z, path.at(t).z(), .5);
            last = z;
        }
        assertEquals(0, at(THROUGH, 65).eastBlade());
    }

    @Test
    void firstWheelClosesSignalAndLastWheelReleasesInOrder() {
        for (var lesson : new Lesson[] {LOCK, FREE, PARALLEL}) {
            for (int frame = 0; frame < lesson.length() * 3; frame++) {
                var r = at(lesson, frame / 60.);
                if (r.westOpen()) {
                    assertEquals(1, r.blade(), 1e-9);
                    assertEquals(1, r.band(52, 70));
                }
                if (r.freight() - RunningLesson.FIRST >= 52) assertFalse(r.westOpen());
                if (r.westRoute() && r.rear() < r.sidingStart()) assertTrue(r.sidingLocked());
            }
        }
        assertTrue(at(PARALLEL, 25).westOpen() && at(PARALLEL, 25).eastOpen());
        var r = at(FREE, 21.5);
        assertFalse(r.crossoverLocked());
        assertTrue(r.sidingLocked());
        assertFalse(at(FREE, 28).sidingLocked());
        assertEquals(1, at(FREE, 28).blade());
        assertEquals(1, at(FREE, 35).blade());
        assertEquals(3, at(FREE, 35).band(92, 170));
    }

    @Test
    void everyCutIsCoveredAndCameraRemainsFinite() {
        for (var page : values()) {
            var path = new CameraPath(page);
            for (int i = 1; i <= page.length(); i++) {
                var v = path.at(i / 20.);
                assertTrue(v.width() > 1);
                if (path.cutAt(i)) assertEquals(i / 20., path.cutNear(i / 20.), 1e-6);
                var before = path.at((i - 1) / 20.);
                if (!path.cutAt(i))
                    assertTrue(Math.abs(v.yaw() - before.yaw()) < 10, page + " " + i);
            }
        }
    }

    @Test
    void magnifiedPanelSlidesInAndOutWithoutExposingItsTopRowOnTheFirstTick() {
        int height = 360;
        for (double zoom : new double[] {0, .72, .92}) {
            double ph = height * .405 * (1 + 1.69 * zoom);
            double bottom = height * 811 / 1000;
            double hidden = DeskLesson.panelY(height, ph, 0, 0);
            assertTrue(hidden - ph / 2 >= bottom);
            assertEquals(height * .556, DeskLesson.panelY(height, ph, 0, 1), .001);
            for (double first : new double[] {.05, 5.05}) {
                double visible = DeskLesson.window(first, 0, 5.1, .55);
                double edge = DeskLesson.panelY(height, ph, 0, visible) - ph / 2;
                assertTrue(bottom - edge < height * .025);
            }
        }
    }

    @Test
    void startCruiseAndStopAreContinuousBetweenTicks() {
        for (var page : new Lesson[] {PASS, LOCK, STOPS, THROUGH}) {
            double previous = 0;
            for (int i = 0; i <= page.length(); i++) {
                double now = at(page, i / 20.).freight();
                double next = at(page, (i + 1) / 20.).freight();
                double speed = (next - now) * 20;
                assertTrue(speed >= 0);
                assertTrue(Math.abs(speed - previous) < 1.3, page + " tick " + i);
                previous = speed;
            }
            assertEquals(0, previous, 1e-6);
        }
    }

    @Test
    void sameEmptyPointsWithAndWithoutAnActiveRoute() {
        var before = at(LOCK, 17);
        var after = at(LOCK, 77);
        assertEquals(before.freight(), after.freight());
        assertEquals(0, before.blade());
        assertEquals(1, after.blade());
        assertFalse(before.sidingLocked());
        assertTrue(after.sidingLocked());
        assertFalse(before.westOpen());
        assertTrue(after.westOpen());
        assertEquals(new CameraPath(LOCK).at(17), new CameraPath(LOCK).at(77));
        assertEquals(at(CROSS, CROSS.length() / 20.).freight(), at(LOCK, 0).freight());
        assertEquals(at(CROSS, CROSS.length() / 20.).blade(), at(LOCK, 0).blade());
        assertTrue(at(LOCK, 81).freight() > after.freight());
        assertTrue(at(LOCK, 87).sidingLocked());
        assertFalse(at(LOCK, 87).westOpen());
        assertFalse(at(LOCK, 97).sidingLocked());
        assertTrue(at(LOCK, 97).rear() > after.sidingStart());
    }

    @Test
    void redAndWhiteFollowTheWheelsNotTheChangeOfView() {
        var before = at(LOCK, 64);
        assertFalse(before.westOpen());
        assertEquals(1, before.band(52, 70));
        assertEquals(1, before.band(70, 92));
        assertEquals(1, before.band(92, 170));
        assertTrue(at(LOCK, 72).westOpen());
        var after = at(LOCK, 97);
        assertEquals(0, after.band(52, 70));
        assertEquals(0, after.band(70, 92));
        assertEquals(3, after.band(92, 170));
        for (int i = 0; i <= LOCK.length(); i++) {
            var r = at(LOCK, i / 20.);
            if (r.blade() < 1) assertFalse(r.westOpen());
        }
    }
}
