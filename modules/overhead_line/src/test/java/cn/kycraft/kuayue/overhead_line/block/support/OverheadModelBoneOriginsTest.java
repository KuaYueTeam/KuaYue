package cn.kycraft.kuayue.overhead_line.block.support;

import cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class OverheadModelBoneOriginsTest {
    @Test
    void emptyBoneFollowsItsRotatedParentAndPlacedModelPose() throws Exception {
        var json = """
                {"minecraft:geometry":[{"bones":[
                  {"name":"parent","pivot":[0,0,0],"rotation":[0,0,90]},
                  {"name":"overheadlinewirepoint","parent":"parent","pivot":[-16,0,0]}
                ]}]}
                """;
        var anchor = OverheadModelBoneOrigins.parse(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)))
                .get("overheadlinewirepoint");
        assertVector(new Vec3(0, 1, 0), anchor);
        var base = new OverheadModelPose(0, Vec3.ZERO, OverheadModelPose.Adjustment.IDENTITY);
        var moved = new OverheadModelPose(0, Vec3.ZERO,
                new OverheadModelPose.Adjustment(new Vec3(2, -0.5, 4), 90, new Vec3(1, 2, 1)));
        var origin = new BlockPos(20, 64, -20);
        assertVector(new Vec3(20, 65, -20), base.toWorld(origin, anchor));
        assertVector(new Vec3(17, 65.5, -18), moved.toWorld(origin, anchor));
    }

    @Test
    void packagedA1ObjSharesLowerMarkerBetweenContactAndElectronicWire() {
        var model = ResourceLocation.fromNamespaceAndPath("kuayue", "models/block/overhead_line/overhead_line_grid_a1.geo.obj");
        var messenger = OverheadModelBoneOrigins.origin(model, OverheadLineAnchors.MESSENGER_BONE).orElseThrow();
        var contact = OverheadModelBoneOrigins.origin(model, OverheadLineAnchors.CONTACT_BONE).orElseThrow();
        var electronic = OverheadModelBoneOrigins.origin(model, OverheadLineAnchors.ELECTRONIC_BONE).orElseThrow();
        assertVector(new Vec3(-1.659375, 0.9375, 0), messenger);
        assertVector(new Vec3(-1.25, 0.0625, 0), electronic);
        assertEquals(electronic, contact);
        assertTrue(OverheadModelBoneOrigins.origin(model, "root").isEmpty());
    }

    @Test
    void endWeightUsesLowerTerminalForElectricWireAndSeparateUpperTerminalForMessenger() {
        var model = ResourceLocation.parse("kuayue:models/block/overhead_line/overhead_line_end_counterweight.geo.json");
        var lower = OverheadModelBoneOrigins.origin(model, OverheadLineAnchors.ELECTRONIC_BONE).orElseThrow();
        assertVector(new Vec3(-33 / 16d, 1 / 16d, 0), lower);
        assertEquals(lower, OverheadModelBoneOrigins.origin(model, OverheadLineAnchors.CONTACT_BONE).orElseThrow());
        assertVector(lower.add(0, 1, 0),
                OverheadModelBoneOrigins.origin(model, OverheadLineAnchors.MESSENGER_BONE).orElseThrow());
    }

    @Test
    void packagedEndWeightObjAliasesAndOutletsResolve() {
        var model = ResourceLocation.fromNamespaceAndPath("kuayue", "models/block/overhead_line/end_weight.geo.obj");
        var contact = OverheadModelBoneOrigins.origin(model, OverheadLineAnchors.CONTACT_BONE).orElseThrow();
        var electronic = OverheadModelBoneOrigins.origin(model, OverheadLineAnchors.ELECTRONIC_BONE).orElseThrow();
        var messenger = OverheadModelBoneOrigins.origin(model, OverheadLineAnchors.MESSENGER_BONE).orElseThrow();
        var contactBone = OverheadModelBoneOrigins.origin(model, "wire_goal_contact").orElseThrow();
        var messengerBone = OverheadModelBoneOrigins.origin(model, "wire_goal_messenger").orElseThrow();
        assertVector(new Vec3(38.5 / 16d, 12 / 16d, -6 / 16d), contact);
        assertEquals(contact, electronic);
        assertEquals(contact, contactBone);
        assertVector(new Vec3(38.5 / 16d, 24 / 16d, 6 / 16d), messenger);
        assertEquals(messenger, messengerBone);

        var weight = new EndWeight();
        assertVector(new Vec3(33 / 16d, 12 / 16d, 0), weight.outletPoint(contact));
        assertVector(new Vec3(33 / 16d, 28 / 16d, 0), weight.outletPoint(messenger));
    }

    private static void assertVector(Vec3 expected, Vec3 actual) {
        assertNotNull(actual);
        assertEquals(0, expected.distanceTo(actual), 1.0e-6);
    }
}
