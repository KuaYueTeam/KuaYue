package cn.kycraft.kuayue.parts.locomotives.dfh;

import net.minecraft.resources.ResourceLocation;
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
    void brakingAtLowSpeedKeepsTheLeadingEndThroughPositionReconciliation() {
        var cab = new DFH2LampDirection(false);
        var other = new DFH2LampDirection(true);
        var host = new Matrix4f();
        // Client Z positions in blocks during a 0.105 block/tick run and abrupt stop.
        for (float z : new float[]{
                16.0125f, 16.3975f, 16.7825f, 17.1675f, 17.5525f, 17.745f, 17.8733f, 17.9696f,
                17.4222f, 16.8749f, 16.3275f, 16.4325f, 16.6289f, 16.8151f, 16.9936f, 17.1664f,
                17.3349f, 17.5001f, 17.6629f, 17.7434f, 17.7966f, 17.8363f, 17.8679f, 17.6668f,
                17.4663f, 17.2662f, 17.2157f, 17.1608f, 17.1027f, 17.0421f, 16.9797f, 16.9159f,
                16.8511f, 16.8183f, 16.7963f, 16.7796f, 16.7662f, 16.755f, 16.7454f, 16.8505f,
                16.9557f, 16.9912f, 17.0267f, 17.0622f, 17.0978f, 17.1333f, 17.1689f, 17.2045f,
                17.2223f, 17.2342f, 17.2431f, 17.2502f, 17.1876f, 17.1251f, 17.0625f}) {
            host.translation(0, 0, z);
            assertFalse(cab.sample(host, 0, -1));
            assertTrue(other.sample(host, 0, 1));
        }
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

    @Test
    void contraptionDirectionSurvivesClientBlockEntityRebuildAtRest() {
        DFH2LampPanelBlock.clearContraptionDirections();
        ResourceLocation end1Id = ResourceLocation.fromNamespaceAndPath(
                "lattice", "contraption_model/test-dfh3/0/1/-9");
        ResourceLocation end2Id = ResourceLocation.fromNamespaceAndPath(
                "lattice", "contraption_model/test-dfh3/0/1/9");

        // Both symmetrical DFH3 heads start with initialLeading=true.
        var end1 = DFH2LampPanelBlock.contraptionDirection(end1Id, true);
        var end2 = DFH2LampPanelBlock.contraptionDirection(end2Id, true);
        var host = new Matrix4f();

        // Drive toward -Z (end1 leads, end2 trails).
        for (int tick = 0; tick < 10; tick++) {
            host.translation(0, 0, -tick * 0.36f);
            end1.sample(host, 0, -1);
            end2.sample(host, 0, 1);
        }
        assertTrue(end1.sample(host, 0, -1));
        assertFalse(end2.sample(host, 0, 1));

        // Simulate Create rebuilding client contraption BEs on door interaction while stopped.
        var rebuiltEnd1 = DFH2LampPanelBlock.contraptionDirection(end1Id, true);
        var rebuiltEnd2 = DFH2LampPanelBlock.contraptionDirection(end2Id, true);
        for (int tick = 0; tick < 10; tick++) {
            assertTrue(rebuiltEnd1.sample(host, 0, -1));
            assertFalse(rebuiltEnd2.sample(host, 0, 1));
        }

        // A freshly assembled contraption gets a new UUID/identity and starts clean.
        ResourceLocation reassembledEnd2 = ResourceLocation.fromNamespaceAndPath(
                "lattice", "contraption_model/test-dfh3-new/0/1/9");
        assertTrue(DFH2LampPanelBlock.contraptionDirection(reassembledEnd2, true).sample(host, 0, 1));
    }
}
