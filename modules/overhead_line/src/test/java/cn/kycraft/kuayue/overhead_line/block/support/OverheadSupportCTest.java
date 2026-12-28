package cn.kycraft.kuayue.overhead_line.block.support;

import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.block.support.variants.NormalOverheadSupportBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class OverheadSupportCTest {
    private static OverheadSupportAdjustment validFor(OverheadSupportType rig, float messengerY, float offsetX) {
        return new OverheadSupportAdjustment(.05f, messengerY, .02f, -.02f, offsetX, .1f, .1f, 15f);
    }

    @Test
    void cAndC2RegisterAsDistinctCompositeModelSupports() {
        for (var type : new OverheadSupportType[]{OverheadSupportType.C, OverheadSupportType.C2}) {
            assertTrue(type.isComposite());
            assertEquals(2, type.armCount());
            assertEquals(type.blockId(), BuiltInRegistries.BLOCK.getKey(
                    BuiltInRegistries.BLOCK.get(type.blockId())));
            var registered = BuiltInRegistries.BLOCK.get(type.blockId());
            assertTrue(registered instanceof ModelledOverheadSupportBlock);
            var block = (ModelledOverheadSupportBlock) registered;
            var state = block.defaultBlockState().setValue(NormalOverheadSupportBlock.FACING, Direction.EAST);
            assertEquals(type, OverheadSupportType.find(state));
            assertNotNull(getClass().getClassLoader().getResource("assets/kuayue/" + type.model().getPath()),
                    "composite registered model resource must exist: " + type.model());
            assertEquals(8, block.getConnectionMax());
            assertEquals(2, block.electronicWireSlots());
            assertTrue(type.supportsMessenger());
            var diagonal = state.setValue(ModelledOverheadSupportBlock.DIAGONAL, true);
            assertNotEquals(block.modelYaw(state), block.modelYaw(diagonal));
            assertEquals(45, Math.floorMod(block.modelYaw(diagonal) - block.modelYaw(state), 360));
        }
        assertEquals(OverheadSupportType.A2, OverheadSupportType.C.arm(0).rigType());
        assertEquals(-0.4f, OverheadSupportType.C.arm(0).lateralOffset());
        assertEquals(OverheadSupportType.A1, OverheadSupportType.C.arm(1).rigType());
        assertEquals(0.4f, OverheadSupportType.C.arm(1).lateralOffset());
        assertEquals(OverheadSupportType.A1, OverheadSupportType.C2.arm(0).rigType());
        assertEquals(-0.4f, OverheadSupportType.C2.arm(0).lateralOffset());
        assertEquals(OverheadSupportType.A2, OverheadSupportType.C2.arm(1).rigType());
        assertEquals(0.4f, OverheadSupportType.C2.arm(1).lateralOffset());
    }

    @Test
    void blockItemsAreRegisteredForBothCompositeSupports() {
        var items = net.minecraft.core.registries.BuiltInRegistries.ITEM;
        for (var type : new OverheadSupportType[]{OverheadSupportType.C, OverheadSupportType.C2})
            assertTrue(items.containsKey(type.blockId()), "missing item for " + type.blockId());
    }

    @Test
    void pairValidationUsesEachArmsOwnEnvelope() {
        // messenger_y 0.4 is valid for A1 but outside A2's 0.3 maximum.
        var a1Only = validFor(OverheadSupportType.A1, 0.4f, 0.1f);
        var zero = OverheadSupportAdjustment.ZERO;
        assertTrue(OverheadSupportType.A1.accepts(OverheadSupportType.A1.blockId(),
                new OverheadSupportAdjustments(a1Only, zero)));
        assertTrue(OverheadSupportType.C.accepts(OverheadSupportType.C.blockId(),
                new OverheadSupportAdjustments(zero, a1Only)));
        assertFalse(OverheadSupportType.C.accepts(OverheadSupportType.C.blockId(),
                new OverheadSupportAdjustments(a1Only, zero)));
        assertTrue(OverheadSupportType.C2.accepts(OverheadSupportType.C2.blockId(),
                new OverheadSupportAdjustments(a1Only, zero)));
        assertFalse(OverheadSupportType.C2.accepts(OverheadSupportType.C2.blockId(),
                new OverheadSupportAdjustments(zero, a1Only)));
        assertFalse(OverheadSupportType.C.accepts(OverheadSupportType.C2.blockId(),
                new OverheadSupportAdjustments(zero, zero)));
        // Single-arm types normalise through pair validation with no second hanger.
        assertFalse(OverheadSupportType.A1.accepts(OverheadSupportType.A1.blockId(),
                new OverheadSupportAdjustments(zero, new OverheadSupportAdjustment(0, 0, 0, 0, 0, 0, 0, 10f))));
        var bothValidForC = new OverheadSupportAdjustments(
                validFor(OverheadSupportType.A2, 0.2f, 0.2f),
                validFor(OverheadSupportType.A1, 0.4f, 0.3f));
        assertTrue(OverheadSupportType.C.accepts(OverheadSupportType.C.blockId(), bothValidForC));
        assertFalse(OverheadSupportType.C2.accepts(OverheadSupportType.C2.blockId(), bothValidForC),
                "C2 swaps the arm envelopes");
        var nan = new float[]{0, Float.NaN, 0, 0, 0, 0, 0, 0};
        assertFalse(OverheadSupportType.C.accepts(OverheadSupportType.C.blockId(),
                new OverheadSupportAdjustments(OverheadSupportAdjustment.of(nan), zero)));
    }

    @Test
    void nbtPairRoundTripsAndOldSingleSavesStayReadable() {
        var left = validFor(OverheadSupportType.A2, 0.1f, 0.2f);
        var right = validFor(OverheadSupportType.A1, 0.25f, -0.1f);
        var pair = new OverheadSupportAdjustments(left, right);
        var tag = new CompoundTag();
        pair.saveInto(tag, OverheadSupportType.C);
        assertTrue(tag.contains(OverheadSupportAdjustments.PRIMARY_KEY));
        assertTrue(tag.contains(OverheadSupportAdjustments.SECONDARY_KEY));
        assertEquals(pair, OverheadSupportAdjustments.loadFrom(tag, OverheadSupportType.C));

        // Missing secondary compound means zero second hanger for C/C2.
        var legacy = new CompoundTag();
        legacy.put(OverheadSupportAdjustments.PRIMARY_KEY, left.save());
        assertEquals(new OverheadSupportAdjustments(left, OverheadSupportAdjustment.ZERO),
                OverheadSupportAdjustments.loadFrom(legacy, OverheadSupportType.C));

        // Old A/B-style saves have only SupportAdjustment and read exactly as before.
        var oldSingle = new CompoundTag();
        oldSingle.put(OverheadSupportAdjustments.PRIMARY_KEY, right.save());
        assertEquals(new OverheadSupportAdjustments(right, OverheadSupportAdjustment.ZERO),
                OverheadSupportAdjustments.loadFrom(oldSingle, OverheadSupportType.A1));
        assertEquals(OverheadSupportAdjustments.ZERO,
                OverheadSupportAdjustments.loadFrom(new CompoundTag(), OverheadSupportType.A1));
        var corrupt = new CompoundTag();
        corrupt.put(OverheadSupportAdjustments.SECONDARY_KEY, right.save());
        corrupt.putFloat("SupportAdjustment", Float.NaN);
        assertEquals(OverheadSupportAdjustments.ZERO,
                OverheadSupportAdjustments.loadFrom(corrupt, OverheadSupportType.C));
        // An out-of-envelope secondary falls back to zero instead of poisoning the primary.
        var invalidSecondary = new CompoundTag();
        pair.saveInto(invalidSecondary, OverheadSupportType.C);
        invalidSecondary.getCompound(OverheadSupportAdjustments.SECONDARY_KEY).putFloat("messenger_y", 0.9f);
        assertEquals(new OverheadSupportAdjustments(left, OverheadSupportAdjustment.ZERO),
                OverheadSupportAdjustments.loadFrom(invalidSecondary, OverheadSupportType.C));
    }

    @Test
    void bothHangersResolveIndependentlyAndC2SwapsTheArms() {
        var pos = new BlockPos(7, 64, -9);
        var leftEdit = new OverheadSupportAdjustment(.1f, .1f, .02f, -.02f, .2f, 0, 0, 0);
        var rightEdit = new OverheadSupportAdjustment(-.05f, .05f, .03f, -.03f, -.1f, .05f, .05f, 25f);
        var leftOnly = new OverheadSupportAdjustments(leftEdit, OverheadSupportAdjustment.ZERO);
        var rightOnly = new OverheadSupportAdjustments(OverheadSupportAdjustment.ZERO, rightEdit);
        var cLeftZero = anchor(OverheadSupportType.C, OverheadSupportAdjustments.ZERO, pos, 0,
                "overheadlinewirepoint_left");
        var cLeftBase = anchor(OverheadSupportType.C, leftOnly, pos, 0, "overheadlinewirepoint_left");
        var cRightBase = anchor(OverheadSupportType.C, leftOnly, pos, 0, "overheadlinewirepoint_right");
        assertVec(cLeftZero, anchor(OverheadSupportType.C, rightOnly, pos, 0, "overheadlinewirepoint_left"));
        assertTrue(cLeftBase.distanceTo(cLeftZero) > .1, "left edit moves the left anchor");
        var cLeftChanged = anchor(OverheadSupportType.C,
                new OverheadSupportAdjustments(new OverheadSupportAdjustment(.1f, .1f, .02f, -.02f,
                        .4f, 0, 0, 0), OverheadSupportAdjustment.ZERO), pos, 0,
                "overheadlinewirepoint_left");
        assertTrue(cLeftChanged.distanceTo(cLeftBase) > .1);
        var cRightUnchangedByLeft = anchor(OverheadSupportType.C,
                new OverheadSupportAdjustments(new OverheadSupportAdjustment(.1f, .1f, .02f, -.02f,
                        .4f, 0, 0, 0), OverheadSupportAdjustment.ZERO), pos, 0,
                "overheadlinewirepoint_right");
        assertEquals(cRightBase, cRightUnchangedByLeft);
        assertVec(cLeftZero, anchor(OverheadSupportType.C, rightOnly, pos, 0,
                "overheadlinewirepoint_left"));

        var cRightBaseFromLeftOnly = anchor(OverheadSupportType.C, leftOnly, pos, 0,
                "overheadlinewirepoint_right");
        var cRightWithRightEdit = anchor(OverheadSupportType.C, rightOnly, pos, 0,
                "overheadlinewirepoint_right");
        assertTrue(cRightWithRightEdit.distanceTo(cRightBaseFromLeftOnly) > .1);
        assertEquals(cRightBase, cRightBaseFromLeftOnly);

        // Contact anchors follow the same arm split.
        var contactLeft = anchor(OverheadSupportType.C, leftOnly, pos, 0, "contactwirepoint_left");
        var contactRight = anchor(OverheadSupportType.C, leftOnly, pos, 0, "contactwirepoint_right");
        assertNotEquals(contactLeft, contactRight);
        assertTrue(OverheadSupportPose.anchor(OverheadSupportType.C, leftOnly, pos, 0,
                "unknown_anchor").isEmpty());

        // C left = A2 at -0.4, right = A1 at +0.4 (world Z at yaw 0).
        var expectedCLeft = OverheadSupportPose.anchor(OverheadSupportType.A2, leftEdit, pos, 0,
                "overheadlinewirepoint").orElseThrow().add(0, 0, -0.4);
        assertVec(expectedCLeft, cLeftBase);
        var expectedCRight = OverheadSupportPose.anchor(OverheadSupportType.A1, OverheadSupportAdjustment.ZERO,
                pos, 0, "overheadlinewirepoint").orElseThrow().add(0, 0, 0.4);
        assertVec(expectedCRight, cRightBase);
        // C2 swaps them: left = A1 at -0.4, right = A2 at +0.4.
        var expectedC2Left = OverheadSupportPose.anchor(OverheadSupportType.A1, leftEdit, pos, 0,
                "overheadlinewirepoint").orElseThrow().add(0, 0, -0.4);
        assertVec(expectedC2Left, anchor(OverheadSupportType.C2, leftOnly, pos, 0,
                "overheadlinewirepoint_left"));
        var expectedC2Right = OverheadSupportPose.anchor(OverheadSupportType.A2, rightEdit, pos, 0,
                "contactwirepoint").orElseThrow().add(lateralShift(rightEdit.rotationY(), 0.4f));
        assertVec(expectedC2Right, anchor(OverheadSupportType.C2, rightOnly, pos, 0,
                "contactwirepoint_right"));
    }

    private static Vec3 lateralShift(float rotationY, float lateralOffset) {
        var shift = new org.joml.Matrix4f().rotationY((float) Math.toRadians(rotationY))
                .transformPosition(new org.joml.Vector3f(0, 0, lateralOffset));
        return new Vec3(shift.x, shift.y, shift.z);
    }

    private static void assertVec(Vec3 expected, Vec3 actual) {
        assertEquals(0, expected.distanceTo(actual), 1e-6, () -> expected + " != " + actual);
    }

    @Test
    void blockEntityPersistsBothHangersAndOldSingleSaves() {
        var pos = new BlockPos(3, 64, 5);
        var cBlock = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.C.blockId());
        var cState = cBlock.defaultBlockState().setValue(NormalOverheadSupportBlock.FACING, Direction.NORTH);
        var pair = new OverheadSupportAdjustments(
                validFor(OverheadSupportType.A2, 0.15f, 0.2f),
                validFor(OverheadSupportType.A1, 0.35f, -0.2f));
        var entity = new OverheadModelBlockEntity(pos, cState);
        entity.applySupportAdjustments(pair);
        assertEquals(pair, entity.supportAdjustments());
        assertEquals(pair.arm0(), entity.supportAdjustment());
        var tag = new CompoundTag();
        entity.saveAdditional(tag, null);
        assertTrue(tag.contains(OverheadSupportAdjustments.PRIMARY_KEY, net.minecraft.nbt.Tag.TAG_COMPOUND));
        assertTrue(tag.contains(OverheadSupportAdjustments.SECONDARY_KEY, net.minecraft.nbt.Tag.TAG_COMPOUND));
        var loaded = new OverheadModelBlockEntity(pos, cState);
        loaded.loadAdditional(tag, null);
        assertEquals(pair, loaded.supportAdjustments());
        assertThrows(IllegalArgumentException.class, () -> loaded.applySupportAdjustments(
                new OverheadSupportAdjustments(validFor(OverheadSupportType.A1, 0.4f, 0.1f),
                        OverheadSupportAdjustment.ZERO)));

        var a1Block = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.A1.blockId());
        var a1State = a1Block.defaultBlockState().setValue(NormalOverheadSupportBlock.FACING, Direction.EAST);
        var oldSave = new CompoundTag();
        oldSave.put(OverheadSupportAdjustments.PRIMARY_KEY, pair.arm1().save());
        var oldLoaded = new OverheadModelBlockEntity(pos, a1State);
        oldLoaded.loadAdditional(oldSave, null);
        assertEquals(new OverheadSupportAdjustments(pair.arm1(), OverheadSupportAdjustment.ZERO),
                oldLoaded.supportAdjustments());
        var savedAgain = new CompoundTag();
        oldLoaded.saveAdditional(savedAgain, null);
        assertFalse(savedAgain.contains(OverheadSupportAdjustments.SECONDARY_KEY),
                "single-arm supports keep writing the legacy single compound");
    }


    @Test
    void compositeMirrorReflectsArmsAnchorsAndEditedDataWithoutSwappingArmIds() {
        var pos = new BlockPos(4, 64, -3);
        var edit = new OverheadSupportAdjustments(
                validFor(OverheadSupportType.A2, 0.12f, 0.25f),
                validFor(OverheadSupportType.A1, 0.31f, -0.18f));
        for (var type : new OverheadSupportType[]{OverheadSupportType.C, OverheadSupportType.C2}) {
            var block = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(type.blockId());
            for (var facing : Direction.values()) {
                if (!facing.getAxis().isHorizontal()) continue;
                for (boolean diagonal : new boolean[]{false, true}) {
                    var state = block.defaultBlockState()
                            .setValue(NormalOverheadSupportBlock.FACING, facing)
                            .setValue(ModelledOverheadSupportBlock.DIAGONAL, diagonal);
                    for (var mirror : new Mirror[]{Mirror.LEFT_RIGHT, Mirror.FRONT_BACK}) {
                        var mirrored = state.mirror(mirror);
                        assertTrue(block.mirrored(mirrored), type + " " + facing + " " + mirror);
                        assertFalse(block.mirrored(state));
                        for (var bone : new String[]{"overheadlinewirepoint_left", "contactwirepoint_left",
                                "overheadlinewirepoint_right", "contactwirepoint_right"}) {
                            var original = OverheadSupportPose.anchor(type, edit, pos,
                                    block.modelYaw(state), bone, false).orElseThrow();
                            var actual = OverheadSupportPose.anchor(type, edit, pos,
                                    block.modelYaw(mirrored), bone, block.mirrored(mirrored)).orElseThrow();
                            assertVec(reflect(original, pos, mirror), actual);
                        }
                        var point = new org.joml.Vector3f(.3f, .4f, -.2f);
                        for (int arm = 0; arm < 2; arm++) {
                            var lateral = type.arm(arm).lateralOffset();
                            var originalRoot = OverheadSupportPose.placement(block.modelYaw(state),
                                    edit.arm(arm), lateral, false);
                            var mirroredRoot = OverheadSupportPose.placement(block.modelYaw(mirrored),
                                    edit.arm(arm), lateral, true);
                            var originalPoint = originalRoot.transformPosition(new org.joml.Vector3f(point));
                            var mirroredPoint = mirroredRoot.transformPosition(new org.joml.Vector3f(point));
                            assertVec(reflect(new Vec3(originalPoint.x, originalPoint.y, originalPoint.z), BlockPos.ZERO, mirror),
                                    new Vec3(mirroredPoint.x, mirroredPoint.y, mirroredPoint.z));
                        }
                    }
                }
            }
        }
    }


    @Test
    void compositeRegisteredModelPathsAndGenericLayersUseExistingArmAssets() throws Exception {
        String json;
        try (var stream = getClass().getClassLoader().getResourceAsStream(
                "data/kuayue/lattice_content/overhead_line.json")) {
            assertNotNull(stream, "lattice_content resource must be packaged");
            json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        var root = com.google.gson.JsonParser.parseString(json).getAsJsonObject();
        for (var type : OverheadSupportType.compositeTypes()) {
            var entry = root.getAsJsonArray("blocks").asList().stream()
                    .map(element -> element.getAsJsonObject())
                    .filter(object -> type.blockId().toString().equals(object.get("id").getAsString()))
                    .findFirst().orElseThrow(() -> new AssertionError("missing " + type.blockId()));
            var params = entry.getAsJsonObject("params");
            for (var key : new String[]{"model", "item_model"}) {
                String declared = params.get(key).getAsString();
                String path = declared.substring(declared.indexOf(':') + 1);
                assertNotNull(getClass().getClassLoader().getResource("assets/kuayue/" + path),
                        type + " " + key + " must point to an existing asset: " + declared);
            }
            var block = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(type.blockId());
            assertNotNull(getClass().getClassLoader().getResource("assets/kuayue/" + block.model().getPath()));
            for (int arm = 0; arm < type.armCount(); arm++) {
                var rig = type.arm(arm).rigType();
                assertNotNull(getClass().getClassLoader().getResource("assets/kuayue/" + rig.model().getPath()),
                        type + " arm " + arm + " rig asset");
            }
            var state = block.defaultBlockState().setValue(NormalOverheadSupportBlock.FACING, Direction.EAST);
            var layers = OverheadModelLayer.forState(state, OverheadModelPose.Adjustment.IDENTITY);
            assertEquals(2, layers.size(), type + " generic layers expand to both rigs");
            assertEquals(type.arm(0).rigType().model(), layers.get(0).model());
            assertEquals(type.arm(1).rigType().model(), layers.get(1).model());
            var mirroredLayers = OverheadModelLayer.forState(
                    state.setValue(ModelledOverheadSupportBlock.MIRRORED, true),
                    OverheadModelPose.Adjustment.IDENTITY);
            assertEquals(2, mirroredLayers.size());
            assertEquals(layers.get(0).model(), mirroredLayers.get(0).model());
        }
    }

    private static Vec3 reflect(Vec3 point, BlockPos pos, Mirror mirror) {
        return switch (mirror) {
            case LEFT_RIGHT -> new Vec3(point.x, point.y, 2 * (pos.getZ() + .5) - point.z);
            case FRONT_BACK -> new Vec3(2 * (pos.getX() + .5) - point.x, point.y, point.z);
            case NONE -> point;
        };
    }
    private static Vec3 anchor(OverheadSupportType type, OverheadSupportAdjustments value,
                               BlockPos pos, int yaw, String bone) {
        return OverheadSupportPose.anchor(type, value, pos, yaw, bone).orElseThrow();
    }
}
