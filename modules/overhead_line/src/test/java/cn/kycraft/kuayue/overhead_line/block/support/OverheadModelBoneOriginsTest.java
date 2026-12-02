package cn.kycraft.kuayue.overhead_line.block.support;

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
    void packagedA1HasThreeIndependentUsableMarkers() throws Exception {
        var model = ResourceLocation.fromNamespaceAndPath("kuayue", "models/block/overhead_line/overhead_line_grid_a1.geo.json");
        var messenger = OverheadModelBoneOrigins.origin(model, "overheadlinewirepoint").orElseThrow();
        var contact = OverheadModelBoneOrigins.origin(model, "contactwirepoint").orElseThrow();
        var electronic = OverheadModelBoneOrigins.origin(model, "electronicwire").orElseThrow();
        assertVector(new Vec3(7.15 / 16, 17.25 / 16, 0), messenger);
        assertVector(new Vec3(7.15 / 16, 1.25 / 16, 0), contact);
        assertVector(new Vec3(0.15 / 16, 17.25 / 16, 0), electronic);
    }

    private static void assertVector(Vec3 expected, Vec3 actual) {
        assertNotNull(actual);
        assertEquals(0, expected.distanceTo(actual), 1.0e-6);
    }
}
