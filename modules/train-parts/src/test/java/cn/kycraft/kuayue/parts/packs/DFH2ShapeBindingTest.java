package cn.kycraft.kuayue.parts.packs;

import cn.kycraft.kuayue.parts.core.multiblock.MultiCellCompanionBlockEntity;
import cn.kycraft.kuayue.parts.core.multiblock.MultiCellRegistry;
import cn.kycraft.kuayue.parts.core.panel.TrainPanelBlock;
import cn.kycraft.kuayue.parts.locomotives.dfh.DFH2CabRightDoorBlock;
import cn.kycraft.lattice.registration.minecraft.block.shape.BlockShapeBindings;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelBlock;
import cn.kycraft.lattice.rendering.models.mc.typo.bbmodel.KsgBbModelLoader;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DFH2ShapeBindingTest {

    @Test
    void roofRadiatorLouverShapeAndMultiCellCompanionsMatchRenderedModel() throws Exception {
        Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("kuayue:dfh2_roof_radiator_louver"));
        assertTrue(BlockShapeBindings.isInstalled(block), "Shape bindings must be installed");
        TrainPanelBlock panel = (TrainPanelBlock) block;
        assertTrue(panel.usesShapeCoverage(), "Multi-cell shape coverage must be enabled");

        Path bbPath = Path.of("resources/packs/kuayue-preset-dfh/parcels/dfh2/assets/kuayue/models/block/dfh2/dfh2_roof_radiator_louver.bbmodel");
        var model = KsgBbModelLoader.loadGeometry(
                ResourceLocation.parse("kuayue:models/block/dfh2/dfh2_roof_radiator_louver.bbmodel"),
                Files.readString(bbPath)
        );

        BlockPos anchorPos = new BlockPos(10, 64, 10);
        BlockState companionState = MultiCellRegistry.MULTI_CELL_COMPANION.getEntry().defaultBlockState();

        for (Direction dir : Direction.Plane.HORIZONTAL) {
            for (boolean open : new boolean[]{false, true}) {
                BlockState state = block.defaultBlockState()
                        .setValue(BlockStateProperties.HORIZONTAL_FACING, dir)
                        .setValue(BlockStateProperties.OPEN, open);

                float yaw = ProxyModelBlock.facingYaw(state);
                Transform root = new Transform().translate(0.5f, 0f, 0.5f).rotate(0f, -yaw, 0f, true);

                float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
                float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
                float baseMinX = Float.POSITIVE_INFINITY, baseMaxX = Float.NEGATIVE_INFINITY;
                float baseMinZ = Float.POSITIVE_INFINITY, baseMaxZ = Float.NEGATIVE_INFINITY;
                for (Mesh mesh : model.getMeshes()) {
                    for (Vertex v : mesh.getVertices()) {
                        Vector3f p = root.apply(new Vector3f(v.getPosition()));
                        minX = Math.min(minX, p.x * 16f);
                        minY = Math.min(minY, p.y * 16f);
                        minZ = Math.min(minZ, p.z * 16f);
                        maxX = Math.max(maxX, p.x * 16f);
                        maxY = Math.max(maxY, p.y * 16f);
                        maxZ = Math.max(maxZ, p.z * 16f);
                        if (p.y * 16f < 6.5f) {
                            baseMinX = Math.min(baseMinX, p.x * 16f);
                            baseMaxX = Math.max(baseMaxX, p.x * 16f);
                            baseMinZ = Math.min(baseMinZ, p.z * 16f);
                            baseMaxZ = Math.max(baseMaxZ, p.z * 16f);
                        }
                    }
                }
                // Roof base slab covers both the anchor cell and the multi_cell companion cell seamlessly.
                switch (dir) {
                    case NORTH -> {
                        assertEquals(0.0f, baseMinX, 0.05f, dir + " base minX");
                        assertEquals(16.0f, baseMaxX, 0.05f, dir + " base maxX");
                        assertEquals(0.0f, baseMinZ, 0.05f, dir + " base minZ");
                        assertEquals(32.0f, baseMaxZ, 0.05f, dir + " base maxZ");
                    }
                    case EAST -> {
                        assertEquals(-16.0f, baseMinX, 0.05f, dir + " base minX");
                        assertEquals(16.0f, baseMaxX, 0.05f, dir + " base maxX");
                        assertEquals(0.0f, baseMinZ, 0.05f, dir + " base minZ");
                        assertEquals(16.0f, baseMaxZ, 0.05f, dir + " base maxZ");
                    }
                    case SOUTH -> {
                        assertEquals(0.0f, baseMinX, 0.05f, dir + " base minX");
                        assertEquals(16.0f, baseMaxX, 0.05f, dir + " base maxX");
                        assertEquals(-16.0f, baseMinZ, 0.05f, dir + " base minZ");
                        assertEquals(16.0f, baseMaxZ, 0.05f, dir + " base maxZ");
                    }
                    case WEST -> {
                        assertEquals(0.0f, baseMinX, 0.05f, dir + " base minX");
                        assertEquals(32.0f, baseMaxX, 0.05f, dir + " base maxX");
                        assertEquals(0.0f, baseMinZ, 0.05f, dir + " base minZ");
                        assertEquals(16.0f, baseMaxZ, 0.05f, dir + " base maxZ");
                    }
                    default -> throw new IllegalStateException();
                }

                // Anchor selection shape spans the full rendered model.
                VoxelShape shape = state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, CollisionContext.empty());
                AABB b = shape.bounds();
                assertEquals(minX, b.minX * 16.0, 0.05, dir + " minX");
                assertEquals(minY, b.minY * 16.0, 0.05, dir + " minY");
                assertEquals(minZ, b.minZ * 16.0, 0.05, dir + " minZ");
                assertEquals(maxX, b.maxX * 16.0, 0.05, dir + " maxX");
                assertEquals(maxY, b.maxY * 16.0, 0.05, dir + " maxY");
                assertEquals(maxZ, b.maxZ * 16.0, 0.05, dir + " maxZ");

                // Anchor collision is clipped to [0, 16]^3 because multi_cell coverage is active.
                VoxelShape anchorColl = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, CollisionContext.empty());
                AABB cb = anchorColl.bounds();
                assertEquals(0.0, cb.minX * 16.0, 0.05, dir + " anchor coll minX");
                assertEquals(5.0, cb.minY * 16.0, 0.05, dir + " anchor coll minY");
                assertEquals(0.0, cb.minZ * 16.0, 0.05, dir + " anchor coll minZ");
                assertEquals(16.0, cb.maxX * 16.0, 0.05, dir + " anchor coll maxX");
                assertEquals(12.5, cb.maxY * 16.0, 0.05, dir + " anchor coll maxY");
                assertEquals(16.0, cb.maxZ * 16.0, 0.05, dir + " anchor coll maxZ");

                // Multi-cell footprint covers ONLY the single +Z center-roof overhang (Z in [16, 29] when north).
                List<BlockPos> rel = panel.multiCellFootprint().relativeCells(state);
                Set<BlockPos> expectedRel = switch (dir) {
                    case NORTH -> Set.of(new BlockPos(0, 0, 1));
                    case EAST -> Set.of(new BlockPos(-1, 0, 0));
                    case SOUTH -> Set.of(new BlockPos(0, 0, -1));
                    case WEST -> Set.of(new BlockPos(1, 0, 0));
                    default -> throw new IllegalStateException();
                };
                assertEquals(expectedRel, Set.copyOf(rel), dir + " multi_cell cells");

                // Each companion cell resolves a non-empty sliced shape and matching collision.
                StubBlockGetter level = new StubBlockGetter();
                level.blocks.put(anchorPos, state);
                for (BlockPos offset : rel) {
                    BlockPos compPos = anchorPos.offset(offset);
                    MultiCellCompanionBlockEntity be = new MultiCellCompanionBlockEntity(compPos, companionState);
                    be.setParentOffset(anchorPos.subtract(compPos));
                    level.blocks.put(compPos, companionState);
                    level.entities.put(compPos, be);

                    VoxelShape compShape = companionState.getShape(level, compPos, CollisionContext.empty());
                    VoxelShape compColl = companionState.getCollisionShape(level, compPos, CollisionContext.empty());
                    assertFalse(compShape.isEmpty(), dir + " companion " + offset + " shape must not be empty");
                    assertFalse(
                            Shapes.joinIsNotEmpty(compShape, compColl, BooleanOp.NOT_SAME),
                            dir + " companion " + offset + " collision must match shape"
                    );
                    AABB compBounds = compShape.bounds();
                    assertEquals(0.0, compBounds.minX * 16.0, 0.05, dir + " companion minX");
                    assertEquals(16.0, compBounds.maxX * 16.0, 0.05, dir + " companion maxX");
                    assertEquals(5.0, compBounds.minY * 16.0, 0.05, dir + " companion roof base bottom");
                    assertEquals(12.5, compBounds.maxY * 16.0, 0.05, dir + " companion catwalk top");
                    assertEquals(0.0, compBounds.minZ * 16.0, 0.05, dir + " companion minZ");
                    assertEquals(16.0, compBounds.maxZ * 16.0, 0.05, dir + " companion maxZ");
                }
            }
        }
    }

    @Test
    void walkwayHandrailsSitPointOnePixelFromCarBodyAndMatchShapes() throws Exception {
        Path modelDir = Path.of("resources/packs/kuayue-preset-dfh/parcels/dfh2/assets/kuayue/models/block/dfh2");
        for (String name : List.of(
                "dfh2_walkway_handrail_standard",
                "dfh2_walkway_handrail_transition"
        )) {
            Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("kuayue", name));
            assertTrue(BlockShapeBindings.isInstalled(block), name + " shape bindings must be installed");
            for (DoorHingeSide hinge : DoorHingeSide.values()) {
                String suffix = hinge == DoorHingeSide.LEFT ? "" : "_right";
                String fileName = name + suffix + ".bbmodel";
                var model = KsgBbModelLoader.loadGeometry(
                        ResourceLocation.fromNamespaceAndPath("kuayue", "models/block/dfh2/" + fileName),
                        Files.readString(modelDir.resolve(fileName))
                );
                for (Direction dir : Direction.Plane.HORIZONTAL) {
                    BlockState state = block.defaultBlockState()
                            .setValue(BlockStateProperties.HORIZONTAL_FACING, dir)
                            .setValue(BlockStateProperties.DOOR_HINGE, hinge);
                    float yaw = ProxyModelBlock.facingYaw(state);
                    Transform root = new Transform().translate(0.5f, 0f, 0.5f).rotate(0f, -yaw, 0f, true);

                    float minX = Float.POSITIVE_INFINITY, maxX = Float.NEGATIVE_INFINITY;
                    float minZ = Float.POSITIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
                    for (Mesh mesh : model.getMeshes()) {
                        for (Vertex v : mesh.getVertices()) {
                            Vector3f p = root.apply(new Vector3f(v.getPosition()));
                            minX = Math.min(minX, p.x * 16f);
                            maxX = Math.max(maxX, p.x * 16f);
                            minZ = Math.min(minZ, p.z * 16f);
                            maxZ = Math.max(maxZ, p.z * 16f);
                        }
                    }

                    // Model sits 0.1 px from the car-body side of the handrail cell.
                    switch (dir) {
                        case NORTH -> {
                            assertEquals(15.9f, minZ, 0.01f, name + " " + hinge + " NORTH Z");
                            assertEquals(15.9f, maxZ, 0.01f, name + " " + hinge + " NORTH Z");
                        }
                        case SOUTH -> {
                            assertEquals(0.1f, minZ, 0.01f, name + " " + hinge + " SOUTH Z");
                            assertEquals(0.1f, maxZ, 0.01f, name + " " + hinge + " SOUTH Z");
                        }
                        case EAST -> {
                            assertEquals(0.1f, minX, 0.01f, name + " " + hinge + " EAST X");
                            assertEquals(0.1f, maxX, 0.01f, name + " " + hinge + " EAST X");
                        }
                        case WEST -> {
                            assertEquals(15.9f, minX, 0.01f, name + " " + hinge + " WEST X");
                            assertEquals(15.9f, maxX, 0.01f, name + " " + hinge + " WEST X");
                        }
                    }

                    AABB sb = state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, CollisionContext.empty()).bounds();
                    assertTrue(minX >= sb.minX * 16.0 - 0.05 && maxX <= sb.maxX * 16.0 + 0.05,
                            name + " " + hinge + " " + dir + " X inside shape");
                    assertTrue(minZ >= sb.minZ * 16.0 - 0.05 && maxZ <= sb.maxZ * 16.0 + 0.05,
                            name + " " + hinge + " " + dir + " Z inside shape");
                    assertEquals(17.0, sb.maxY * 16.0, 0.05, name + " " + hinge + " " + dir + " top rail Y");
                }
            }
        }
    }

    @Test
    void centerRoofTransitionMatchesModelAndExtendsSixPixelsTowardCab() throws Exception {
        Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("kuayue:dfh2_center_roof_transition"));
        assertTrue(BlockShapeBindings.isInstalled(block), "Shape bindings must be installed");

        Path bbPath = Path.of("resources/packs/kuayue-preset-dfh/parcels/dfh2/assets/kuayue/models/block/dfh2/dfh2_center_roof_transition.bbmodel");
        var model = KsgBbModelLoader.loadGeometry(
                ResourceLocation.parse("kuayue:models/block/dfh2/dfh2_center_roof_transition.bbmodel"),
                Files.readString(bbPath)
        );

        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockState state = block.defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, dir);
            float yaw = ProxyModelBlock.facingYaw(state);
            Transform root = new Transform().translate(0.5f, 0f, 0.5f).rotate(0f, -yaw, 0f, true);

            float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
            float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
            for (Mesh mesh : model.getMeshes()) {
                for (Vertex v : mesh.getVertices()) {
                    Vector3f p = root.apply(new Vector3f(v.getPosition()));
                    minX = Math.min(minX, p.x * 16f);
                    minY = Math.min(minY, p.y * 16f);
                    minZ = Math.min(minZ, p.z * 16f);
                    maxX = Math.max(maxX, p.x * 16f);
                    maxY = Math.max(maxY, p.y * 16f);
                    maxZ = Math.max(maxZ, p.z * 16f);
                }
            }

            VoxelShape shape = state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, CollisionContext.empty());
            VoxelShape coll = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, CollisionContext.empty());
            assertFalse(Shapes.joinIsNotEmpty(shape, coll, BooleanOp.NOT_SAME), dir + " collision must match shape");
            AABB b = shape.bounds();
            assertEquals(minX, b.minX * 16.0, 0.05, dir + " minX");
            assertEquals(minY, b.minY * 16.0, 0.05, dir + " minY");
            assertEquals(minZ, b.minZ * 16.0, 0.05, dir + " minZ");
            assertEquals(maxX, b.maxX * 16.0, 0.05, dir + " maxX");
            assertEquals(maxY, b.maxY * 16.0, 0.05, dir + " maxY");
            assertEquals(maxZ, b.maxZ * 16.0, 0.05, dir + " maxZ");
        }
    }

    @Test
    void openCorridorDoorAndExteriorWalkwayAllowStandingPlayerThrough() {
        Block cabDoor = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("kuayue:dfh2_cab_door_right"));
        Block wallTransition = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("kuayue:dfh2_engine_room_wall_transition"));
        Block handrailTransition = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("kuayue:dfh2_walkway_handrail_transition"));
        Block wallStandard = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("kuayue:dfh2_engine_room_door_standard"));
        Block handrailStandard = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("kuayue:dfh2_walkway_handrail_standard"));

        // Assemble left-side corridor (facing=north for cabDoor, west for side wall and handrail):
        // cabDoor at (0, 0, 0), wallTransition at (0, 0, 1), handrailTransition at (-1, 0, 1).
        BlockState wallState = wallTransition.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST)
                .setValue(BlockStateProperties.DOOR_HINGE, DoorHingeSide.RIGHT)
                .setValue(BlockStateProperties.OPEN, false);
        BlockState railState = handrailTransition.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST)
                .setValue(BlockStateProperties.DOOR_HINGE, DoorHingeSide.RIGHT);

        VoxelShape wallColl = wallState.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, CollisionContext.empty())
                .move(0.0, 0.0, 1.0);
        VoxelShape railColl = railState.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, CollisionContext.empty())
                .move(-1.0, 0.0, 1.0);

        // Standing Minecraft player is 0.6 blocks (9.6 px) wide, 1.8 blocks (28.8 px) tall.
        // Centered at X = 6.25 px (X in [1.45, 11.05] px), sweeping straight through Z in [-0.5, 1.5].
        VoxelShape playerSweep = Shapes.box(1.45 / 16.0, 0.0, -0.5, 11.05 / 16.0, 1.8, 1.5);

        // 1. Corridor closed: must block player regardless of side door state.
        for (boolean sideOpen : new boolean[]{false, true}) {
            BlockState closedCorridor = cabDoor.defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH)
                    .setValue(DFH2CabRightDoorBlock.OPEN, sideOpen)
                    .setValue(DFH2CabRightDoorBlock.CORRIDOR_OPEN, false);
            VoxelShape closedColl = closedCorridor.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, CollisionContext.empty());
            assertTrue(Shapes.joinIsNotEmpty(closedColl, playerSweep, BooleanOp.AND),
                    "Closed corridor door must block player (sideOpen=" + sideOpen + ")");
        }

        // 2. Corridor open (even with side door closed!): player must pass cleanly past door, transition wall, and handrail.
        for (boolean sideOpen : new boolean[]{false, true}) {
            BlockState openCorridor = cabDoor.defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH)
                    .setValue(DFH2CabRightDoorBlock.OPEN, sideOpen)
                    .setValue(DFH2CabRightDoorBlock.CORRIDOR_OPEN, true);
            VoxelShape openColl = openCorridor.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, CollisionContext.empty());
            VoxelShape combined = Shapes.or(openColl, Shapes.or(wallColl, railColl));
            assertFalse(Shapes.joinIsNotEmpty(combined, playerSweep, BooleanOp.AND),
                    "Open corridor door + transition wall + handrail must allow standing player through (sideOpen=" + sideOpen + ")");
        }

        // 3. Standard walkway section (handrail at (-1,0,0), engine room wall at (0,0,0)) must fit a standing player.
        VoxelShape stdWall = wallStandard.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST)
                .setValue(BlockStateProperties.OPEN, false)
                .getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, CollisionContext.empty());
        VoxelShape stdRail = handrailStandard.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST)
                .setValue(BlockStateProperties.DOOR_HINGE, DoorHingeSide.LEFT)
                .getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, CollisionContext.empty())
                .move(-1.0, 0.0, 0.0);
        VoxelShape walkwayPlayer = Shapes.box(0.95 / 16.0, 0.0, 0.0, 10.55 / 16.0, 1.8, 1.0);
        assertFalse(Shapes.joinIsNotEmpty(Shapes.or(stdWall, stdRail), walkwayPlayer, BooleanOp.AND),
                "Standard exterior walkway between handrail and engine room wall must allow standing player");
    }

    @Test
    void sideRoofIntakeLouverAlignsAndMatchesShapesForBothHinges() throws Exception {
        Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("kuayue:dfh2_side_roof_intake_louver"));
        assertTrue(BlockShapeBindings.isInstalled(block), "Shape bindings must be installed");

        Path modelDir = Path.of("resources/packs/kuayue-preset-dfh/parcels/dfh2/assets/kuayue/models/block/dfh2");
        for (DoorHingeSide hinge : DoorHingeSide.values()) {
            String suffix = hinge == DoorHingeSide.LEFT ? "" : "_right";
            String fileName = "dfh2_side_roof_intake_louver" + suffix + ".bbmodel";
            var model = KsgBbModelLoader.loadGeometry(
                    ResourceLocation.fromNamespaceAndPath("kuayue", "models/block/dfh2/" + fileName),
                    Files.readString(modelDir.resolve(fileName))
            );
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                BlockState state = block.defaultBlockState()
                        .setValue(BlockStateProperties.HORIZONTAL_FACING, dir)
                        .setValue(BlockStateProperties.DOOR_HINGE, hinge);
                float yaw = ProxyModelBlock.facingYaw(state);
                Transform root = new Transform().translate(0.5f, 0f, 0.5f).rotate(0f, -yaw, 0f, true);

                float minX = Float.POSITIVE_INFINITY, maxX = Float.NEGATIVE_INFINITY;
                float minY = Float.POSITIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
                float minZ = Float.POSITIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
                for (Mesh mesh : model.getMeshes()) {
                    for (Vertex v : mesh.getVertices()) {
                        Vector3f p = root.apply(new Vector3f(v.getPosition()));
                        minX = Math.min(minX, p.x * 16f);
                        maxX = Math.max(maxX, p.x * 16f);
                        minY = Math.min(minY, p.y * 16f);
                        maxY = Math.max(maxY, p.y * 16f);
                        minZ = Math.min(minZ, p.z * 16f);
                        maxZ = Math.max(maxZ, p.z * 16f);
                    }
                }
                assertEquals(-2.0f, minY, 0.05f, hinge + " " + dir + " minY");
                assertEquals(9.02f, maxY, 0.05f, hinge + " " + dir + " maxY");

                VoxelShape shape = state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, CollisionContext.empty());
                VoxelShape coll = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, CollisionContext.empty());
                assertFalse(Shapes.joinIsNotEmpty(shape, coll, BooleanOp.NOT_SAME), hinge + " " + dir + " coll == shape");
                AABB b = shape.bounds();
                assertEquals(minX, b.minX * 16.0, 0.05, hinge + " " + dir + " minX");
                assertEquals(maxX, b.maxX * 16.0, 0.05, hinge + " " + dir + " maxX");
                assertEquals(0.0, b.minY * 16.0, 0.05, hinge + " " + dir + " shape minY");
                assertEquals(9.0, b.maxY * 16.0, 0.05, hinge + " " + dir + " shape maxY");
                assertEquals(minZ, b.minZ * 16.0, 0.05, hinge + " " + dir + " minZ");
                assertEquals(maxZ, b.maxZ * 16.0, 0.05, hinge + " " + dir + " maxZ");
            }
        }
    }

    private static final class StubBlockGetter implements BlockGetter {
        final Map<BlockPos, BlockState> blocks = new HashMap<>();
        final Map<BlockPos, BlockEntity> entities = new HashMap<>();

        @Override
        public @Nullable BlockEntity getBlockEntity(BlockPos pos) {
            return entities.get(pos);
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState());
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return Fluids.EMPTY.defaultFluidState();
        }

        @Override
        public int getHeight() {
            return 384;
        }

        @Override
        public int getMinBuildHeight() {
            return -64;
        }
    }
}
