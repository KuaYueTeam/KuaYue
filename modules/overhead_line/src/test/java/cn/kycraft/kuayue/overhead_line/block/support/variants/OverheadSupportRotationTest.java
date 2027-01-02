package cn.kycraft.kuayue.overhead_line.block.support.variants;

import cn.kycraft.kuayue.overhead_line.block.support.OverheadLineAnchorTransform;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class OverheadSupportRotationTest {
    private static final Direction[] CARDINALS = {Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.NORTH};
    private static final Vec3 PIVOT = new Vec3(0.5, 0, 0.5);

    @Test
    void facingAndDiagonalRoundTripAllEightDirections() {
        for (int index = -16; index < 24; index++) {
            assertEquals(Math.floorMod(index, 8), OverheadSupportRotation.index(
                    OverheadSupportRotation.facing(index), OverheadSupportRotation.diagonal(index)));
        }
        for (int cardinal = 0; cardinal < CARDINALS.length; cardinal++) {
            assertEquals(cardinal * 2, OverheadSupportRotation.index(CARDINALS[cardinal], false));
            assertEquals(cardinal * 2 + 1, OverheadSupportRotation.index(CARDINALS[cardinal], true));
        }
        assertThrows(IllegalArgumentException.class, () -> OverheadSupportRotation.index(Direction.UP, false));
    }

    @Test
    void placementSnapsToEightDirectionsAndPreservesOppositeTrussFacing() {
        int[] expectedFull = {2, 3, 4, 5, 6, 7, 0, 1};
        int[] expectedTruss = {6, 7, 0, 1, 2, 3, 4, 5};
        for (int turn = -3; turn <= 3; turn++) {
            for (int i = 0; i < 8; i++) {
                float yaw = turn * 360 + i * 45;
                assertEquals(expectedFull[i], OverheadSupportRotation.placementIndex(yaw, true));
                assertEquals(expectedTruss[i], OverheadSupportRotation.placementIndex(yaw, false));
                assertEquals(expectedFull[i], OverheadSupportRotation.placementIndex(yaw - 22.5F, true));
                assertEquals(expectedFull[i], OverheadSupportRotation.placementIndex(yaw + 22.49F, true));
                assertEquals(Math.floorMod(expectedFull[i] - 1, 8),
                        OverheadSupportRotation.placementIndex(yaw - 22.51F, true));
                assertEquals((expectedFull[i] + 1) % 8,
                        OverheadSupportRotation.placementIndex(yaw + 22.5F, true));
            }
        }
    }

    @Test
    void onlyFortyFiveDegreeStepsEnableEightDirections() {
        assertTrue(OverheadSupportRotation.usesEightDirections(45));
        assertTrue(OverheadSupportRotation.usesEightDirections(-45));
        for (int step : new int[]{90, -90, 0, 89, -89, 180, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
            assertFalse(OverheadSupportRotation.usesEightDirections(step));
        }
    }

    @Test
    void eightDirectionStepsCoverAFullTurnAndMatchFourDirectionCardinals() {
        for (int base : new int[]{0, 37, 90, 180, 270, -90, 450}) {
            for (int step : new int[]{45, -45}) {
                Set<Integer> angles = new HashSet<>();
                for (int i = 0; i < 8; i++) {
                    int current = OverheadSupportRotation.modelYaw(base, step, i);
                    angles.add(current);
                    if (i % 2 == 0) {
                        assertEquals(OverheadSupportRotation.modelYaw(base, step * 2, i), current);
                    }
                    int next = OverheadSupportRotation.modelYaw(base, step, (i + 1) % 8);
                    assertEquals(Math.floorMod(step, 360), Math.floorMod(next - current, 360));
                    assertEquals(current, OverheadSupportRotation.modelYaw(base, step, i - 16));
                    assertEquals(current, OverheadSupportRotation.modelYaw(base, step, i + 24));
                }
                assertEquals(8, angles.size());
            }
        }
    }

    @Test
    void fourDirectionAndOtherLegacyCardinalStepsStayUnchanged() {
        for (int base : new int[]{0, 37, 270, -90}) {
            for (int step : new int[]{90, -90, 0, 89, -89, 180}) {
                Set<Integer> angles = new HashSet<>();
                for (int i = 0; i < 4; i++) {
                    int current = OverheadSupportRotation.modelYaw(base, step, i * 2);
                    assertEquals(Math.floorMod(base + i * step, 360), current);
                    // Diagonal state bits cannot introduce an extra angle for a four-direction block.
                    assertEquals(current, OverheadSupportRotation.modelYaw(base, step, i * 2 + 1));
                    angles.add(current);
                }
                if (step == 90 || step == -90) assertEquals(4, angles.size());
            }
        }
        assertEquals(270, OverheadSupportRotation.modelYaw(270, -90, 0));
        assertEquals(180, OverheadSupportRotation.modelYaw(270, -90, 2));
        assertEquals(90, OverheadSupportRotation.modelYaw(270, -90, 4));
        assertEquals(0, OverheadSupportRotation.modelYaw(270, -90, 6));
    }

    @Test
    void rotationsAndMirrorsRespectTheEastBasedIndex() {
        int[] leftRight = {0, 7, 6, 5, 4, 3, 2, 1};
        int[] frontBack = {4, 3, 2, 1, 0, 7, 6, 5};
        for (int i = 0; i < 8; i++) {
            assertEquals((i + 2) % 8, Rotation.CLOCKWISE_90.rotate(i, 8));
            assertEquals((i + 4) % 8, Rotation.CLOCKWISE_180.rotate(i, 8));
            assertEquals((i + 6) % 8, Rotation.COUNTERCLOCKWISE_90.rotate(i, 8));
            assertEquals(leftRight[i], OverheadSupportRotation.mirror(i, Mirror.LEFT_RIGHT));
            assertEquals(frontBack[i], OverheadSupportRotation.mirror(i, Mirror.FRONT_BACK));
            for (Mirror mirror : Mirror.values()) {
                int mirrored = OverheadSupportRotation.mirror(i, mirror);
                assertEquals(i, OverheadSupportRotation.mirror(mirrored, mirror));
                assertEquals(i % 2, mirrored % 2);
            }
        }
    }

    @Test
    void diagonalAnchorsFollowTheModelWithoutChangingHeightOrRadius() {
        BlockPos pos = new BlockPos(29_999_001, 73, -29_999_002);
        Vec3 pivot = Vec3.atLowerCornerOf(pos).add(PIVOT);
        Vec3 local = new Vec3(1.55, 0.125, -0.73);
        for (Direction facing : CARDINALS) {
            Vec3 anchor = OverheadLineAnchorTransform.toWorld(pos, facing, local);
            for (int step : new int[]{45, -45}) {
                int cardinalIndex = OverheadSupportRotation.index(facing, false);
                int cardinalYaw = OverheadSupportRotation.modelYaw(37, step, cardinalIndex);
                int diagonalYaw = OverheadSupportRotation.modelYaw(37, step, cardinalIndex + 1);
                assertEquals(Math.floorMod(step, 360), Math.floorMod(diagonalYaw - cardinalYaw, 360));
                Vec3 rotated = OverheadSupportRotation.rotatePoint(anchor, pivot, step);
                Vec3 relative = anchor.subtract(pivot);
                double sign = Math.signum(step);
                double cos = Math.sqrt(0.5);
                assertEquals(pivot.x + (relative.x - sign * relative.z) * cos, rotated.x, 1e-7);
                assertEquals(pivot.z + (sign * relative.x + relative.z) * cos, rotated.z, 1e-7);
                assertEquals(anchor.y, rotated.y, 0);
                assertEquals(relative.horizontalDistance(), rotated.subtract(pivot).horizontalDistance(), 1e-7);
                assertPoint(anchor, OverheadSupportRotation.rotatePoint(rotated, pivot, -step), 1e-7);
            }
        }
    }

    @Test
    void diagonalShapeContainsRotatedTrussAndDoesNotClipOverhangs() {
        for (double halfWidth : new double[]{0.0625, 0.25}) {
            for (boolean alongX : new boolean[]{true, false}) {
                VoxelShape base = alongX
                        ? Shapes.box(0, 0.25, 0.5 - halfWidth, 1, 0.75, 0.5 + halfWidth)
                        : Shapes.box(0.5 - halfWidth, 0.25, 0, 0.5 + halfWidth, 0.75, 1);
                var bounds = base.bounds();
                for (int yaw : new int[]{45, -45}) {
                    VoxelShape rotated = OverheadSupportRotation.rotateShape(base, yaw);
                    assertEquals(0.25, rotated.bounds().minY);
                    assertEquals(0.75, rotated.bounds().maxY);
                    for (int u = 0; u <= 16; u++) {
                        for (int v = 0; v <= 16; v++) {
                            Vec3 point = new Vec3(bounds.minX + bounds.getXsize() * u / 16.0, 0.5,
                                    bounds.minZ + bounds.getZsize() * v / 16.0);
                            Vec3 expected = OverheadSupportRotation.rotatePoint(point, PIVOT, yaw);
                            assertTrue(contains(rotated, expected), "Rotated point outside shape: " + expected);
                        }
                    }
                    assertFalse(contains(rotated, new Vec3(0, 0.5, yaw > 0 == alongX ? 1 : 0)));
                    if (halfWidth == 0.25) {
                        assertTrue(rotated.bounds().minX < 0);
                        assertTrue(rotated.bounds().maxX > 1);
                        assertTrue(rotated.bounds().minZ < 0);
                        assertTrue(rotated.bounds().maxZ > 1);
                    }
                }
            }
        }
    }

    private static boolean contains(VoxelShape shape, Vec3 point) {
        return shape.toAabbs().stream().anyMatch(box -> point.x >= box.minX - 1e-9 && point.x <= box.maxX + 1e-9
                && point.y >= box.minY - 1e-9 && point.y <= box.maxY + 1e-9
                && point.z >= box.minZ - 1e-9 && point.z <= box.maxZ + 1e-9);
    }

    private static void assertPoint(Vec3 expected, Vec3 actual, double tolerance) {
        assertEquals(expected.x, actual.x, tolerance);
        assertEquals(expected.y, actual.y, tolerance);
        assertEquals(expected.z, actual.z, tolerance);
    }
}
