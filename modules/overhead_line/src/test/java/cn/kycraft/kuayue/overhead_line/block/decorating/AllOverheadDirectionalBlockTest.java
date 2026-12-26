package cn.kycraft.kuayue.overhead_line.block.decorating;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AllOverheadDirectionalBlockTest {
    @Test
    void readsConfiguredCapacityAndDefaultsToUnlimited() {
        assertEquals(8, read("{\"connection_max\":8}"));
        assertEquals(0, read("{\"connection_max\":0}"));
        assertEquals(Integer.MAX_VALUE, read("{}"));
    }

    @Test
    void rejectsInvalidCapacityWithoutTruncationOrCoercion() {
        for (String invalid : new String[]{"-1", "1.5", "2147483648", "\"8\"", "null", "true"}) {
            assertThrows(IllegalArgumentException.class, () -> read("{\"connection_max\":" + invalid + "}"));
        }
    }

    @Test
    void defaultsToNinetyDegreeModelYawStep() {
        assertEquals(90, AllOverheadDirectionalBlock.readModelYawStep(null));
        JsonObject params = new JsonObject();
        assertEquals(90, AllOverheadDirectionalBlock.readModelYawStep(params));
        params.add("model_yaw_step", com.google.gson.JsonNull.INSTANCE);
        assertEquals(90, AllOverheadDirectionalBlock.readModelYawStep(params));
    }

    @Test
    void readsSignedFourAndEightDirectionSteps() {
        for (int step : new int[]{90, -90, 45, -45}) {
            JsonObject params = new JsonObject();
            params.addProperty("model_yaw_step", step);
            assertEquals(step, AllOverheadDirectionalBlock.readModelYawStep(params));
        }
    }

    @Test
    void dualSlotPolicyIsExplicitAndDoesNotAcceptTruncatedValues() {
        assertEquals(1, AllOverheadDirectionalBlock.readElectronicWireSlots("test", null));
        for (int slots : new int[]{1, 2}) {
            var params = new JsonObject();
            params.addProperty("electronic_wire_slots", slots);
            assertEquals(slots, AllOverheadDirectionalBlock.readElectronicWireSlots("test", params));
        }
        for (String invalid : new String[]{"0", "3", "1.5", "\"2\"", "null", "true"}) {
            var params = JsonParser.parseString("{\"electronic_wire_slots\":" + invalid + "}").getAsJsonObject();
            assertThrows(IllegalArgumentException.class,
                    () -> AllOverheadDirectionalBlock.readElectronicWireSlots("test", params));
        }
    }

    @Test
    void modelBoundsAreOptionalAndRetainOutOfBlockCoordinates() {
        assertNull(AllOverheadDirectionalBlock.readModelBounds("test", null));
        assertNull(AllOverheadDirectionalBlock.readModelBounds("test", new JsonObject()));
        var params = JsonParser.parseString("{\"model_bounds\":[-0.625,-0.484375,-0.3125,0.5,0.75,0.3125]}").getAsJsonObject();
        assertEquals(new AABB(-0.625, -0.484375, -0.3125, 0.5, 0.75, 0.3125),
                AllOverheadDirectionalBlock.readModelBounds("test", params));
    }

    @Test
    void rejectsMalformedOrInvertedModelBounds() {
        for (String invalid : new String[]{"null", "{}", "[]", "[0,0,0,1,1]", "[0,0,0,1,1,1,1]",
                "[0,0,0,0,1,1]", "[0,0,0,1,-1,1]", "[0,0,0,1,1,0]", "[0,0,0,1,1,1e309]",
                "[0,0,0,1,true,1]", "[0,0,0,1,1,\"1\"]"}) {
            var params = JsonParser.parseString("{\"model_bounds\":" + invalid + "}").getAsJsonObject();
            assertThrows(IllegalArgumentException.class, () -> AllOverheadDirectionalBlock.readModelBounds("test", params));
        }
        var withoutModel = JsonParser.parseString("{\"model_bounds\":[0,0,0,1,1,1]}").getAsJsonObject();
        assertThrows(IllegalArgumentException.class,
                () -> AllOverheadDirectionalBlock.createSupportRegistration("test", withoutModel));
    }

    @Test
    void readsModelBoxesAndFallsBackToLegacyBounds() {
        assertEquals(List.of(), readBoxes("{}"));
        var base = new AABB(-0.125, 0, -0.125, 0.125, 0.125, 0.125);
        var column = new AABB(-0.09375, 0.125, -0.09375, 0.09375, 0.5, 0.09375);
        assertEquals(List.of(base, column), readBoxes("""
                {"model_boxes":[[-0.125,0,-0.125,0.125,0.125,0.125],[-0.09375,0.125,-0.09375,0.09375,0.5,0.09375]]}
                """));
        assertEquals(List.of(base), readBoxes("""
                {"model_bounds":[-0.125,0,-0.125,0.125,0.125,0.125]}
                """));
    }

    @Test
    void rejectsMalformedOrConflictingModelBoxes() {
        for (String invalid : List.of("null", "{}", "[]", "[0,0,0,1,1,1]", "[[0,0,0,1,1]]",
                "[[0,0,0,1,1,1],[0,0,0,0,1,1]]", "[[0,0,0,1,1,1e309]]", "[[0,0,0,1,1,\"1\"]]")) {
            assertThrows(IllegalArgumentException.class, () -> readBoxes("{\"model_boxes\":" + invalid + "}"), invalid);
        }
        assertThrows(IllegalArgumentException.class,
                () -> readBoxes("{\"model_boxes\":[[0,0,0,1,1,1]],\"model_bounds\":[0,0,0,1,1,1]}"));
        var withoutModel = JsonParser.parseString("{\"model_boxes\":[[0,0,0,1,1,1]]}").getAsJsonObject();
        assertThrows(IllegalArgumentException.class,
                () -> AllOverheadDirectionalBlock.createSupportRegistration("test", withoutModel));
    }

    private static List<AABB> readBoxes(String json) {
        return AllOverheadDirectionalBlock.readModelBoxes("kuayue:test_support", JsonParser.parseString(json).getAsJsonObject());
    }

    private static int read(String json) {
        return AllOverheadDirectionalBlock.readConnectionMax("kuayue:test_support", JsonParser.parseString(json).getAsJsonObject());
    }
}
