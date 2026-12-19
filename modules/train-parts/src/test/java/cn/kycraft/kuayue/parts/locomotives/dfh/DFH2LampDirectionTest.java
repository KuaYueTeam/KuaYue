package cn.kycraft.kuayue.parts.locomotives.dfh;

import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DFH2LampDirectionTest {
    @Test
    void correctsBothEndsOnReversalAndRetainsDirectionAtRest() {
        var cab = new DFH2LampDirection(true);
        var other = new DFH2LampDirection(false);
        var host = new Matrix4f();
        assertTrue(cab.sample(null, 0, -1));
        assertFalse(other.sample(null, 0, 1));
        for (int tick = 0; tick < 10; tick++) {
            host.translation(0, 0, -tick * 0.36f);
            assertTrue(cab.sample(host, 0, -1));
            assertFalse(other.sample(host, 0, 1));
        }
        for (int tick = 0; tick < 12; tick++) {
            host.translate(0, 0, 0.36f);
            cab.sample(host, 0, -1);
            other.sample(host, 0, 1);
        }
        for (int tick = 0; tick < 12; tick++) {
            assertFalse(cab.sample(host, 0, -1));
            assertTrue(other.sample(host, 0, 1));
        }
    }

    @Test
    void clientCorrectionsDoNotTurnTheHeadlightsAround() {
        var cab = new DFH2LampDirection(true);
        var host = new Matrix4f();
        // Rounded panel positions during a forward run with Create synchronizing the carriage.
        for (float z : new float[]{-9.98f, -10.78f, -11.58f, -12.38f, -11.67f, -10.97f, -10.26f,
                -10.62f, -11.20f, -12.18f, -13.38f, -14.58f, -15.78f}) {
            assertTrue(cab.sample(host.translation(0, 0, z), 0, -1));
        }
    }

    @Test
    void aLongSlowCorrectionAndItsExpiryAtRestKeepTheRunningEnd() {
        var cab = new DFH2LampDirection(true);
        var host = new Matrix4f();
        for (int tick = 0; tick < 12; tick++) {
            assertTrue(cab.sample(host.translate(0, 0, -0.9f), 0, -1));
        }
        assertTrue(cab.sample(host.translate(0, 0, 1.20f), 0, -1));
        for (int tick = 0; tick < 8; tick++) {
            assertTrue(cab.sample(host.translate(0, 0, 0.08f), 0, -1));
        }
        for (int tick = 0; tick < 60; tick++) {
            assertTrue(cab.sample(host, 0, -1));
        }
        assertFalse(cab.sample(host.translate(0, 0, 0.1f), 0, -1));
    }

    @Test
    void localFacingFollowsHostYawAndIgnoresSidewaysTravel() {
        var east = new DFH2LampDirection(false);
        var host = new Matrix4f().rotationY((float) Math.PI / 2);
        for (int tick = 0; tick < 8; tick++) {
            assertFalse(east.sample(host.translate(0, 0, 1), 1, 0));
        }
        for (int tick = 0; tick < 5; tick++) {
            east.sample(host.translate(0.08f, 0, 0), 1, 0);
        }
        assertTrue(east.sample(host, 1, 0));
    }
}
