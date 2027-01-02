package cn.kycraft.kuayue.overhead_line.block.support.variants;

import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Four or eight directions, clockwise from east, selected by the model yaw step. */
public final class OverheadSupportRotation {
    private static final Direction[] CARDINALS = {Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.NORTH};
    private static final Vec3 SHAPE_PIVOT = new Vec3(0.5, 0, 0.5);
    private static final int SHAPE_SEGMENTS = 8;

    private OverheadSupportRotation() {}

    public static int index(Direction facing, boolean diagonal) {
        int cardinal = switch (facing) {
            case EAST -> 0;
            case SOUTH -> 1;
            case WEST -> 2;
            case NORTH -> 3;
            default -> throw new IllegalArgumentException("Expected horizontal support facing: " + facing);
        };
        return cardinal * 2 + (diagonal ? 1 : 0);
    }

    public static Direction facing(int index) {
        return CARDINALS[Math.floorMod(index, 8) / 2];
    }

    public static boolean diagonal(int index) {
        return (index & 1) != 0;
    }

    public static int placementIndex(float playerYaw, boolean fullBlock) {
        // Minecraft yaw starts at south; trusses retain their opposite-facing placement.
        return Math.floorMod(Mth.floor(playerYaw / 45.0F + 0.5F) + 2 + (fullBlock ? 0 : 4), 8);
    }

    public static int mirror(int index, Mirror mirror) {
        return Math.floorMod(switch (mirror) {
            case NONE -> index;
            case LEFT_RIGHT -> -index;
            case FRONT_BACK -> 4 - index;
        }, 8);
    }

    public static boolean usesEightDirections(int yawStep) {
        return yawStep == 45 || yawStep == -45;
    }

    public static int modelYaw(int baseYaw, int yawStep, int index) {
        int normalized = Math.floorMod(index, 8);
        // Eight-way steps span the full index; other values retain their legacy cardinal meaning.
        int steps = usesEightDirections(yawStep) ? normalized : normalized / 2;
        return Math.floorMod(baseYaw + steps * yawStep, 360);
    }

    /** Same world-space rotation as the renderer's negative yaw, without float precision loss. */
    public static Vec3 rotatePoint(Vec3 point, Vec3 pivot, int yaw) {
        double radians = Math.toRadians(yaw);
        double cos = Math.cos(radians);
        double sin = Math.sin(radians);
        double x = point.x - pivot.x;
        double z = point.z - pivot.z;
        return new Vec3(pivot.x + x * cos - z * sin, point.y, pivot.z + x * sin + z * cos);
    }

    /** Conservative outline/collision approximation, including portions outside the block. */
    public static VoxelShape rotateShape(VoxelShape shape, int yaw) {
        VoxelShape result = Shapes.empty();
        for (var box : shape.toAabbs()) {
            boolean alongX = box.getXsize() >= box.getZsize();
            for (int part = 0; part < SHAPE_SEGMENTS; part++) {
                double start = (double) part / SHAPE_SEGMENTS;
                double end = (double) (part + 1) / SHAPE_SEGMENTS;
                double x0 = alongX ? Mth.lerp(start, box.minX, box.maxX) : box.minX;
                double x1 = alongX ? Mth.lerp(end, box.minX, box.maxX) : box.maxX;
                double z0 = alongX ? box.minZ : Mth.lerp(start, box.minZ, box.maxZ);
                double z1 = alongX ? box.maxZ : Mth.lerp(end, box.minZ, box.maxZ);
                double minX = Double.POSITIVE_INFINITY;
                double minZ = Double.POSITIVE_INFINITY;
                double maxX = Double.NEGATIVE_INFINITY;
                double maxZ = Double.NEGATIVE_INFINITY;
                for (double x : new double[]{x0, x1}) {
                    for (double z : new double[]{z0, z1}) {
                        Vec3 corner = rotatePoint(new Vec3(x, 0, z), SHAPE_PIVOT, yaw);
                        minX = Math.min(minX, corner.x);
                        minZ = Math.min(minZ, corner.z);
                        maxX = Math.max(maxX, corner.x);
                        maxZ = Math.max(maxZ, corner.z);
                    }
                }
                result = Shapes.or(result, Shapes.box(minX, box.minY, minZ, maxX, box.maxY, maxZ));
            }
        }
        return result.optimize();
    }
}
