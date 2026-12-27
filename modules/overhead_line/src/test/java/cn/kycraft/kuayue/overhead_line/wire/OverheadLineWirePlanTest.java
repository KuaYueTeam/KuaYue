package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportAdjustment;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType;
import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.block.support.variants.NormalOverheadSupportBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

import java.util.List;

import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors.CONTACT_BONE;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors.MESSENGER_BONE;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind.ELECTRONIC_WIRE;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind.OVERHEAD_LINE_WIRE;
import static org.junit.jupiter.api.Assertions.*;

class OverheadLineWirePlanTest {
    private static final BlockPos C1 = new BlockPos(0, 64, 0);
    private static final BlockPos C2 = new BlockPos(12, 64, 0);
    private static final BlockPos A = new BlockPos(24, 64, 0);

    private static OverheadLineEndpoint endpoint(BlockPos pos, String bone) {
        return new OverheadLineEndpoint(Level.OVERWORLD, pos, bone, null);
    }

    private static OverheadLineAnchors.Resolved resolve(ModelledOverheadSupportBlock block, BlockPos pos, String bone) {
        var state = block.defaultBlockState().setValue(NormalOverheadSupportBlock.FACING, Direction.EAST);
        return OverheadLineAnchors.resolveEdited(block, pos, state, endpoint(pos, bone), OverheadSupportAdjustment.ZERO);
    }

    private static OverheadLineConnection installed(OverheadLineEndpoint from, OverheadLineEndpoint to,
                                                     OverheadLineAnchors.Resolved fromResolved,
                                                     OverheadLineAnchors.Resolved toResolved,
                                                     OverheadLineWireKind kind) {
        var material = kind.primaryMaterial();
        var installation = OverheadLineAnchors.Span.between(fromResolved, toResolved).install(material);
        return new OverheadLineConnection(from, to, kind, material, false, WireDiameter.DEFAULT, installation);
    }

    private static void assertMessengerPlan(OverheadLineConnection top,
                                            OverheadLineAnchors.Resolved from, OverheadLineAnchors.Resolved to) {
        var plan = OverheadLineWirePlan.of(top, from, to);
        assertNotNull(plan, "cross-arm messenger must still have a render plan");
        assertFalse(plan.pins().railway());
        assertNull(plan.pins().contactFrom());
        assertNull(plan.pins().contactTo());
        assertEquals(from.primary(), plan.pins().from());
        assertEquals(to.primary(), plan.pins().to());
        assertEquals(OverheadLineMaterial.MESSENGER, plan.material());
        assertEquals(top.installation(), plan.installation());
    }

    @Test
    void messengerSpanRendersIndependentlyWhenBothEndsUseDifferentArms() {
        var cBlock = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.C.blockId());
        var c2Block = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.C2.blockId());
        for (var pair : List.of(new ModelledOverheadSupportBlock[]{cBlock, cBlock},
                new ModelledOverheadSupportBlock[]{c2Block, c2Block})) {
            var topFrom = resolve(pair[0], C1, OverheadSupportType.armBone(MESSENGER_BONE, 0));
            var topTo = resolve(pair[1], C2, OverheadSupportType.armBone(MESSENGER_BONE, 0));
            var bottomFrom = resolve(pair[0], C1, OverheadSupportType.armBone(CONTACT_BONE, 1));
            var bottomTo = resolve(pair[1], C2, OverheadSupportType.armBone(CONTACT_BONE, 1));
            var top = installed(endpoint(C1, OverheadSupportType.armBone(MESSENGER_BONE, 0)),
                    endpoint(C2, OverheadSupportType.armBone(MESSENGER_BONE, 0)), topFrom, topTo, OVERHEAD_LINE_WIRE);
            var bottom = installed(endpoint(C1, OverheadSupportType.armBone(CONTACT_BONE, 1)),
                    endpoint(C2, OverheadSupportType.armBone(CONTACT_BONE, 1)), bottomFrom, bottomTo, ELECTRONIC_WIRE);
            assertMessengerPlan(top, topFrom, topTo);
            assertNotNull(OverheadLineWirePlan.of(bottom, bottomFrom, bottomTo));
            assertTrue(WirePairs.match(List.of(top, bottom)).isEmpty(),
                    "opposite arms must not fabricate droppers");
        }
    }

    @Test
    void messengerSpanRendersWhenOnlyOneEndUsesADifferentArm() {
        var cBlock = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.C.blockId());
        var topFrom = resolve(cBlock, C1, OverheadSupportType.armBone(MESSENGER_BONE, 0));
        var topTo = resolve(cBlock, C2, OverheadSupportType.armBone(MESSENGER_BONE, 0));
        var bottomFrom = resolve(cBlock, C1, OverheadSupportType.armBone(CONTACT_BONE, 1));
        var bottomTo = resolve(cBlock, C2, OverheadSupportType.armBone(CONTACT_BONE, 0));
        var top = installed(endpoint(C1, OverheadSupportType.armBone(MESSENGER_BONE, 0)),
                endpoint(C2, OverheadSupportType.armBone(MESSENGER_BONE, 0)), topFrom, topTo, OVERHEAD_LINE_WIRE);
        var bottom = installed(endpoint(C1, OverheadSupportType.armBone(CONTACT_BONE, 1)),
                endpoint(C2, OverheadSupportType.armBone(CONTACT_BONE, 0)), bottomFrom, bottomTo, ELECTRONIC_WIRE);
        assertMessengerPlan(top, topFrom, topTo);
        assertNotNull(OverheadLineWirePlan.of(bottom, bottomFrom, bottomTo));
        assertTrue(WirePairs.match(List.of(top, bottom)).isEmpty());
    }

    @Test
    void messengerSpanRendersAcrossCompositeAndPlainSupportWithDifferentArms() {
        var cBlock = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.C.blockId());
        var aBlock = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.A1.blockId());
        var topFrom = resolve(cBlock, C1, OverheadSupportType.armBone(MESSENGER_BONE, 0));
        var topTo = resolve(aBlock, A, MESSENGER_BONE);
        var bottomFrom = resolve(cBlock, C1, OverheadSupportType.armBone(CONTACT_BONE, 1));
        var bottomTo = resolve(aBlock, A, CONTACT_BONE);
        var top = installed(endpoint(C1, OverheadSupportType.armBone(MESSENGER_BONE, 0)),
                endpoint(A, MESSENGER_BONE), topFrom, topTo, OVERHEAD_LINE_WIRE);
        var bottom = installed(endpoint(C1, OverheadSupportType.armBone(CONTACT_BONE, 1)),
                endpoint(A, CONTACT_BONE), bottomFrom, bottomTo, ELECTRONIC_WIRE);
        assertMessengerPlan(top, topFrom, topTo);
        assertNotNull(OverheadLineWirePlan.of(bottom, bottomFrom, bottomTo));
        assertTrue(WirePairs.match(List.of(top, bottom)).isEmpty());
    }

    @Test
    void sameArmCompositeSpanStillPairsAndRenders() {
        var cBlock = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.C.blockId());
        var topFrom = resolve(cBlock, C1, OverheadSupportType.armBone(MESSENGER_BONE, 0));
        var topTo = resolve(cBlock, C2, OverheadSupportType.armBone(MESSENGER_BONE, 0));
        var bottomFrom = resolve(cBlock, C1, OverheadSupportType.armBone(CONTACT_BONE, 0));
        var bottomTo = resolve(cBlock, C2, OverheadSupportType.armBone(CONTACT_BONE, 0));
        var top = installed(endpoint(C1, OverheadSupportType.armBone(MESSENGER_BONE, 0)),
                endpoint(C2, OverheadSupportType.armBone(MESSENGER_BONE, 0)), topFrom, topTo, OVERHEAD_LINE_WIRE);
        var bottom = installed(endpoint(C1, OverheadSupportType.armBone(CONTACT_BONE, 0)),
                endpoint(C2, OverheadSupportType.armBone(CONTACT_BONE, 0)), bottomFrom, bottomTo, ELECTRONIC_WIRE);
        assertMessengerPlan(top, topFrom, topTo);
        assertEquals(java.util.Map.of(top, bottom), WirePairs.match(List.of(top, bottom)));
    }
}
