package cn.kycraft.kuayue.overhead_line.block.support;

import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.block.support.variants.NormalOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.block.support.variants.OverheadSupportRotation;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineEndpoint;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** A1/A2/B/B2 share the C/C2 diagonal state: eight directions, unit block shape and rotated anchors. */
class OverheadSupportEightDirectionTest {
    private static final Direction[] CARDINALS = {Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.NORTH};
    private static final OverheadSupportType[] TYPES = {
            OverheadSupportType.A1, OverheadSupportType.A2,
            OverheadSupportType.B1, OverheadSupportType.B2};
    private static final Vec3 PIVOT = new Vec3(.5, 0, .5);

    private static ModelledOverheadSupportBlock block(OverheadSupportType type) {
        return (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(type.blockId());
    }

    private static BlockState state(ModelledOverheadSupportBlock block, Direction facing, boolean diagonal) {
        return block.defaultBlockState()
                .setValue(NormalOverheadSupportBlock.FACING, facing)
                .setValue(ModelledOverheadSupportBlock.DIAGONAL, diagonal);
    }

    @Test
    void aAndBSupportsRegisterAllEightAngles() {
        for (var type : TYPES) {
            var block = block(type);
            assertTrue(block.defaultBlockState().hasProperty(ModelledOverheadSupportBlock.DIAGONAL), type + " diagonal");
            assertFalse(block.defaultBlockState().getValue(ModelledOverheadSupportBlock.DIAGONAL), type + " default");
            Set<Integer> angles = new HashSet<>();
            for (int i = 0; i < CARDINALS.length; i++) {
                var cardinal = state(block, CARDINALS[i], false);
                var diagonal = state(block, CARDINALS[i], true);
                assertEquals(i * 90, block.modelYaw(cardinal), type + " cardinal yaw " + CARDINALS[i]);
                assertEquals((i * 90 + 45) % 360, block.modelYaw(diagonal),
                        type + " diagonal yaw " + CARDINALS[i]);
                angles.add(block.modelYaw(cardinal));
                angles.add(block.modelYaw(diagonal));
            }
            assertEquals(8, angles.size(), type + " must expose eight distinct model angles");
        }
    }

    @Test
    void cardinalPlacementMatchesLegacyFacingAndDiagonalAddsHalfStep() {
        for (var type : TYPES) {
            for (float yaw : new float[]{0, 90, 180, 270, -90, -180, 360}) {
                int index = OverheadSupportRotation.placementIndex(yaw, true);
                assertEquals(0, index % 2, type + " cardinal placement " + yaw);
                // Old NormalOverheadSupportBlock placed FULL_BLOCK supports using getHorizontalDirection().
                assertEquals(Direction.fromYRot(yaw), OverheadSupportRotation.facing(index),
                        type + " facing for player yaw " + yaw);
                assertEquals(OverheadSupportRotation.modelYaw(0, 90, index),
                        OverheadSupportRotation.modelYaw(0, 45, index),
                        type + " legacy model angle for yaw " + yaw);
            }
            for (float yaw : new float[]{45, -45, 135, -135, 225, 315}) {
                int index = OverheadSupportRotation.placementIndex(yaw, true);
                assertEquals(1, index % 2, type + " diagonal placement " + yaw);
                int cardinalYaw = OverheadSupportRotation.modelYaw(0, 45, index - 1);
                assertEquals((cardinalYaw + 45) % 360, OverheadSupportRotation.modelYaw(0, 45, index),
                        type + " diagonal model angle for yaw " + yaw);
            }
        }
    }

    @Test
    void diagonalNamedIndexedAndEditedAnchorsRotateBy45() {
        var pos = new BlockPos(31_000_001, 73, -29_000_002);
        var pivot = Vec3.atLowerCornerOf(pos).add(PIVOT);
        var edit = new OverheadSupportAdjustment(.1f, .1f, .05f, -.05f, .3f, -.2f, .5f, 37);
        for (var type : TYPES) {
            var block = block(type);
            for (var facing : CARDINALS) {
                var base = state(block, facing, false);
                var diagonal = state(block, facing, true);
                for (var bone : new String[]{type.primaryGoal(), type.secondaryGoal()}) {
                    var expected = OverheadSupportRotation.rotatePoint(
                            block.resolveBoneAnchor(pos, base, bone).orElseThrow(), pivot, 45);
                    assertPoint(expected, block.resolveBoneAnchor(pos, diagonal, bone).orElseThrow(),
                            type + " named anchor " + bone + " " + facing);
                }
                var baseIndexed = block.resolveAnchor(pos, base, 0, OverheadLineWireKind.OVERHEAD_LINE_WIRE).orElseThrow();
                var diagonalIndexed = block.resolveAnchor(pos, diagonal, 0,
                        OverheadLineWireKind.OVERHEAD_LINE_WIRE).orElseThrow();
                assertPoint(OverheadSupportRotation.rotatePoint(baseIndexed, pivot, 45), diagonalIndexed,
                        type + " indexed anchor " + facing);

                var endpoint = new OverheadLineEndpoint(Level.OVERWORLD, pos,
                        OverheadLineAnchors.MESSENGER_BONE, OverheadLineAnchors.CONTACT_BONE);
                var baseEdited = OverheadLineAnchors.resolveEdited(block, pos, base, endpoint, edit);
                var diagonalEdited = OverheadLineAnchors.resolveEdited(block, pos, diagonal, endpoint, edit);
                assertNotNull(baseEdited, type + " base edited " + facing);
                assertNotNull(diagonalEdited, type + " diagonal edited " + facing);
                assertPoint(OverheadSupportRotation.rotatePoint(baseEdited.primary(), pivot, 45),
                        diagonalEdited.primary(), type + " edited primary " + facing);
                assertPoint(OverheadSupportRotation.rotatePoint(baseEdited.contact(), pivot, 45),
                        diagonalEdited.contact(), type + " edited contact " + facing);
            }
        }
    }

    @Test
    void rotationsAndMirrorsAdvanceEveryIndexInEightDirections() {
        for (var type : TYPES) {
            var block = block(type);
            for (int index = 0; index < 8; index++) {
                var current = state(block, OverheadSupportRotation.facing(index),
                        OverheadSupportRotation.diagonal(index));
                for (var rotation : Rotation.values()) {
                    int expected = rotation.rotate(index, 8);
                    var rotated = current.rotate(rotation);
                    assertState(block, rotated, expected, type + " rotate " + rotation + " from " + index);
                }
                for (var mirror : Mirror.values()) {
                    int expected = OverheadSupportRotation.mirror(index, mirror);
                    var mirrored = current.mirror(mirror);
                    assertState(block, mirrored, expected, type + " mirror " + mirror + " from " + index);
                }
            }
        }
    }

    @Test
    void diagonalStatesKeepTheUnitBlockShapeAndCollision() {
        var pos = new BlockPos(3, 64, -5);
        var expected = new AABB(0, 0, 0, 1, 1, 1);
        var context = CollisionContext.empty();
        for (var type : TYPES) {
            var block = block(type);
            for (int index = 0; index < 8; index++) {
                var current = state(block, OverheadSupportRotation.facing(index),
                        OverheadSupportRotation.diagonal(index));
                assertEquals(expected, current.getShape(null, pos, context).bounds(),
                        type + " selection shape index " + index);
                assertEquals(expected, current.getCollisionShape(null, pos, context).bounds(),
                        type + " collision shape index " + index);
            }
        }
    }

    private static void assertState(ModelledOverheadSupportBlock block, BlockState actual, int expectedIndex,
                                    String message) {
        assertEquals(OverheadSupportRotation.facing(expectedIndex),
                actual.getValue(NormalOverheadSupportBlock.FACING), message + " facing");
        assertEquals(OverheadSupportRotation.diagonal(expectedIndex),
                actual.getValue(ModelledOverheadSupportBlock.DIAGONAL), message + " diagonal");
    }

    private static void assertPoint(Vec3 expected, Vec3 actual, String message) {
        assertEquals(0, expected.distanceTo(actual), 1e-6, () -> message + ": " + expected + " != " + actual);
    }
}
