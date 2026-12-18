package cn.kycraft.kuayue.overhead_line.block.support;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OverheadSupportAdjustmentTest {
    @Test void blockAndWireLookupUseTheSharedPoseWithoutClientRendering() {
        var pos = new BlockPos(20,64,-30);
        for (var type : OverheadSupportType.values()) {
            var block = (cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock)
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(type.blockId());
            for (var facing : new net.minecraft.core.Direction[]{net.minecraft.core.Direction.EAST, net.minecraft.core.Direction.SOUTH,
                    net.minecraft.core.Direction.WEST, net.minecraft.core.Direction.NORTH}) {
                var state = block.defaultBlockState().setValue(
                        cn.kycraft.kuayue.overhead_line.block.support.variants.NormalOverheadSupportBlock.FACING, facing);
                var getter = new net.minecraft.world.level.BlockGetter() {
                    public net.minecraft.world.level.block.entity.BlockEntity getBlockEntity(BlockPos ignored) { return null; }
                    public net.minecraft.world.level.block.state.BlockState getBlockState(BlockPos ignored) { return state; }
                    public net.minecraft.world.level.material.FluidState getFluidState(BlockPos ignored) { return net.minecraft.world.level.material.Fluids.EMPTY.defaultFluidState(); }
                    public int getHeight() { return 384; }
                    public int getMinBuildHeight() { return -64; }
                };
                var endpoint = new cn.kycraft.kuayue.overhead_line.wire.OverheadLineEndpoint(net.minecraft.world.level.Level.OVERWORLD,
                        pos, "overheadlinewirepoint", "contactwirepoint");
                var wire = cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors.resolve(getter, state, endpoint,
                        cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind.OVERHEAD_LINE_WIRE);
                assertNotNull(wire);
                assertEquals(block.resolveBoneAnchor(getter,pos,state,"overheadlinewirepoint").orElseThrow(), wire.primary());
                assertEquals(block.resolveBoneAnchor(getter,pos,state,"electronicwire").orElseThrow(), wire.contact());
                var edit = new OverheadSupportAdjustment(.1f,.1f,.05f,-.05f,.3f,-.2f,.5f,37);
                assertEquals(OverheadSupportPose.anchor(type,edit,pos,block.modelYaw(state),"goal3"),
                        block.resolveEditedAnchor(pos,state,"contactwirepoint",edit));
            }
        }
    }
    @Test void specificationsAndUntrustedParameters() {
        float[] a1Min = {-.4f,-.1f,-.2f,-.1f,-1,-1,-1,-180};
        float[] a1Max = {.3f,.5f,.1f,.1f,1,1,1,180};
        for (int i = 0; i < 8; i++) {
            assertEquals(a1Min[i], OverheadSupportType.A1.min(i));
            assertEquals(a1Max[i], OverheadSupportType.A1.max(i));
        }
        assertNotEquals(OverheadSupportType.A1.max(1), OverheadSupportType.A2.max(1));
        for (var type : OverheadSupportType.values()) {
            assertTrue(type.accepts(type.blockId(), OverheadSupportAdjustment.ZERO));
            assertFalse(type.accepts(type == OverheadSupportType.A1 ? OverheadSupportType.A2.blockId() : OverheadSupportType.A1.blockId(), OverheadSupportAdjustment.ZERO));
            for (int i = 0; i < 8; i++) for (float invalid : new float[]{Float.NaN, Float.POSITIVE_INFINITY, type.max(i)+.01f, type.min(i)-.01f}) {
                var values = new float[8]; values[i] = invalid;
                assertFalse(type.accepts(type.blockId(), OverheadSupportAdjustment.of(values)));
            }
        }
    }
    @Test void nbtRoundTripAndOldOrCorruptSaves() {
        var value = new OverheadSupportAdjustment(.1f,.2f,-.1f,.05f,.25f,-.5f,.75f,90);
        for (var type : OverheadSupportType.values()) {
            assertEquals(value, OverheadSupportAdjustment.load(value.save(), type));
            assertEquals(OverheadSupportAdjustment.ZERO, OverheadSupportAdjustment.load(new CompoundTag(), type));
            var corrupt = value.save(); corrupt.putFloat("messenger_x", Float.NaN);
            assertEquals(OverheadSupportAdjustment.ZERO, OverheadSupportAdjustment.load(corrupt, type));
            corrupt.putFloat("messenger_x", 100);
            assertEquals(OverheadSupportAdjustment.ZERO, OverheadSupportAdjustment.load(corrupt, type));
            corrupt.putString("messenger_x", "bad");
            assertEquals(OverheadSupportAdjustment.ZERO, OverheadSupportAdjustment.load(corrupt, type));
        }
    }
    @Test void bothAssetsSolveAllSevenChainsByDefault() {
        for (var type : OverheadSupportType.values()) try (var instance = ModelInstance.forSimulation(OverheadSupportPose.geometry(type), new Transform())) {
            assertTrue(instance.getModel().getVertices().length > 0);
            OverheadSupportPose.pose(instance, OverheadSupportAdjustment.ZERO);
            assertEquals(7, instance.getSkeletonInstance().ikResults().size());
            for (var result : instance.getSkeletonInstance().ikResults().values()) {
                assertEquals(IkSolveStatus.SATISFIED, result.status(), type + " " + result);
                assertTrue(result.diagnostics().isEmpty(), type + " " + result);
            }
            System.out.println(type + " default goals: " + OverheadSupportPose.goalPosition(instance, "goal1")
                    + " / " + OverheadSupportPose.goalPosition(instance, "goal3"));
        }
    }
    @Test void typeBoundariesStayFiniteAndContactUsesCurrentUpstreamFrame() {
        for (var type : OverheadSupportType.values()) {
            try (var reused = ModelInstance.forSimulation(OverheadSupportPose.geometry(type), new Transform())) {
            for (int mask = 0; mask < 16; mask++) {
                var values = new float[8];
                for (int i = 0; i < 4; i++) values[i] = (mask & (1 << i)) == 0 ? type.min(i) : type.max(i);
                try (var instance = ModelInstance.forSimulation(OverheadSupportPose.geometry(type), new Transform())) {
                    OverheadSupportPose.pose(instance, OverheadSupportAdjustment.of(values));
                    OverheadSupportPose.pose(reused, OverheadSupportAdjustment.of(values));
                    assertTrue(OverheadSupportPose.goalPosition(reused, "goal3").distance(OverheadSupportPose.goalPosition(instance, "goal3")) < 2e-4, type + " path dependent mask " + mask);
                    assertTrue(OverheadSupportPose.goalPosition(instance, "goal1").isFinite());
                    assertTrue(OverheadSupportPose.goalPosition(instance, "goal3").isFinite());
                    System.out.println(type + " corner " + mask + " " + instance.getSkeletonInstance().ikResults());
                    for (var result : instance.getSkeletonInstance().ikResults().values()) assertNotEquals(IkSolveStatus.BACKEND_ERROR, result.status());
                }
            }
            }
            try (var instance = ModelInstance.forSimulation(OverheadSupportPose.geometry(type), new Transform())) {
                var upstream = new OverheadSupportAdjustment(.1f,.1f,0,0,0,0,0,0);
                OverheadSupportPose.pose(instance, upstream);
                var base = OverheadSupportPose.goalPosition(instance, "goal3");
                var edit = new OverheadSupportAdjustment(.1f,.1f,.05f,-.05f,0,0,0,0);
                OverheadSupportPose.pose(instance, edit);
                var contact = OverheadSupportPose.goalPosition(instance, "goal3");
                assertEquals(.05f, contact.x-base.x, 2e-4);
                assertEquals(-.05f, contact.y-base.y, 2e-4);
            }
        }
    }
    @Test void wireAliasesMatchRenderedIkAfterHeadingTranslationAndYaw() {
        var pos = new BlockPos(30000000, 72, -30000000);
        var edit = new OverheadSupportAdjustment(.1f,.15f,.05f,-.05f,.3f,-.2f,.5f,37);
        for (var type : OverheadSupportType.values()) for (int heading : new int[]{0,90,180,270}) {
            try (var instance = ModelInstance.forSimulation(OverheadSupportPose.geometry(type), new Transform())) {
                OverheadSupportPose.pose(instance, edit);
                var root = OverheadSupportPose.placement(heading, edit);
                var localMessenger = root.transformPosition(OverheadSupportPose.goalPosition(instance, "goal1"));
                var localContact = root.transformPosition(OverheadSupportPose.goalPosition(instance, "goal3"));
                OverheadSupportPose.freeze(instance);
                // The actual renderer places the root after local IK and evaluates again.
                instance.getSkeletonInstance().transformRoot(new Transform().set(root));
                for (int frame = 0; frame < 40; frame++) { instance.updateImmediate(); instance.sample(1); }
                assertTrue(localMessenger.distance(OverheadSupportPose.goalPosition(instance, "goal1")) < 2e-4);
                assertTrue(localContact.distance(OverheadSupportPose.goalPosition(instance, "goal3")) < 2e-4);
                for (var bone : new String[]{"overheadlinewirepoint","contactwirepoint","electronicwire"}) {
                    var actual = OverheadSupportPose.anchor(type, edit, pos, heading, bone).orElseThrow();
                    var expected = bone.equals("overheadlinewirepoint") ? localMessenger : localContact;
                    assertEquals((double) pos.getX()+expected.x, actual.x, 2e-4);
                    assertEquals((double) pos.getY()+expected.y, actual.y, 2e-4);
                    assertEquals((double) pos.getZ()+expected.z, actual.z, 2e-4);
                }
            }
        }
        var south = OverheadSupportPose.placement(90, OverheadSupportAdjustment.ZERO).transformDirection(new Vector3f(1,0,0));
        assertEquals(1, south.z, 1e-5);
    }
}
