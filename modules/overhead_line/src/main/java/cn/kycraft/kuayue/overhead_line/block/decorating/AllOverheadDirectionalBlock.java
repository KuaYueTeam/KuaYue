package cn.kycraft.kuayue.overhead_line.block.decorating;

import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.block.support.variants.NormalOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.block.support.variants.NormalOverheadSupportBlock.TrussShape;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import cn.kycraft.lattice.registration.minecraft.block.BlockReg;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class AllOverheadDirectionalBlock {
    private static final String PARAM_SHAPE = "shape";

    private AllOverheadDirectionalBlock() {}

    public static BlockReg<NormalOverheadSupportBlock> createRegistration(String id, @Nullable JsonObject params) {
        // Decorative directional blocks never take part in wire removal.
        return createRegistration(id, params, readShape(params), List.of(), false);
    }

    public static BlockReg<NormalOverheadSupportBlock> createSupportRegistration(String id, @Nullable JsonObject params) {
        List<Vec3> connectionsPoints = readConnectionsPoints(id,params);
        // Only wire-carrying supports opt into sneak-wrench wire/support removal.
        TrussShape shape = params == null || !params.has(PARAM_SHAPE) || params.get(PARAM_SHAPE).isJsonNull()
                ? TrussShape.FULL_BLOCK : readShape(params);
        return createRegistration(id, params, shape, connectionsPoints, true);
    }

    private static BlockReg<NormalOverheadSupportBlock> createRegistration(String id, @Nullable JsonObject params,
                                                                           TrussShape shape, List<Vec3> connectionsPoints,
                                                                           boolean wrenchRemovalEnabled) {
        ResourceLocation model = readModel(params, "model", null);
        ResourceLocation itemModel = readModel(params, "item_model", model);
        int yaw = readInt(params, "model_yaw", 0);
        int yawStep = readModelYawStep(params);
        Vec3 modelOffset = readModelOffset(id, params);
        int connectionMax = readConnectionMax(id, params);
        int electronicWireSlots = readElectronicWireSlots(id, params);
        List<AABB> modelBoxes = readModelBoxes(id, params);
        if (!modelBoxes.isEmpty() && model == null) {
            throw new IllegalArgumentException(id + ": model_boxes or model_bounds requires a model");
        }
        BlockReg<NormalOverheadSupportBlock> registration = BlockReg.of(id, properties ->
                model == null
                        ? new NormalOverheadSupportBlock(properties, shape, connectionsPoints, connectionMax,
                                wrenchRemovalEnabled)
                        : new ModelledOverheadSupportBlock(
                                cn.kycraft.kuayue.overhead_line.block.support.EndWeight.MODEL.equals(model.getPath())
                                        ? properties.dynamicShape() : properties, shape, model, itemModel, yaw, yawStep,
                                modelOffset, connectionsPoints, connectionMax, wrenchRemovalEnabled, electronicWireSlots,
                                modelBoxes));
        registration.withBlockItem(id, () -> BlockItem::new);
        return registration;
    }

    private static ResourceLocation readModel(@Nullable JsonObject params, String key, @Nullable ResourceLocation fallback) {
        return params == null || !params.has(key) || params.get(key).isJsonNull()
                ? fallback : ResourceLocation.parse(params.get(key).getAsString());
    }

    static int readModelYawStep(@Nullable JsonObject params) {
        // Degrees per placement step: +/-90 keeps four directions; +/-45 enables eight.
        return readInt(params, "model_yaw_step", 90);
    }

    static int readConnectionMax(String id, @Nullable JsonObject params) {
        if (params == null || !params.has("connection_max")) return Integer.MAX_VALUE;
        JsonElement value = params.get("connection_max");
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()) {
            try {
                int max = value.getAsBigDecimal().intValueExact();
                if (max >= 0) return max;
            } catch (NumberFormatException | ArithmeticException ignored) {}
        }
        throw new IllegalArgumentException(id + ": connection_max must be a non-negative integer");
    }

    static int readElectronicWireSlots(String id, @Nullable JsonObject params) {
        String key = "electronic_wire_slots";
        if (params == null || !params.has(key)) return 1;
        JsonElement value = params.get(key);
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()) {
            try {
                int slots = value.getAsBigDecimal().intValueExact();
                if (slots == 1 || slots == 2) return slots;
            } catch (NumberFormatException | ArithmeticException ignored) {}
        }
        throw new IllegalArgumentException(id + ": electronic_wire_slots must be 1 or 2");
    }

    /** Cuboids in native OBJ block units, before the registered model yaw and offset. */
    static List<AABB> readModelBoxes(String id, @Nullable JsonObject params) {
        if (params == null || !params.has("model_boxes")) {
            AABB bounds = readModelBounds(id, params);
            return bounds == null ? List.of() : List.of(bounds);
        }

        String path = id + ": model_boxes";
        if (params.has("model_bounds")) {
            throw new IllegalArgumentException(path + " cannot be used with model_bounds");
        }
        JsonElement value = params.get("model_boxes");
        if (!value.isJsonArray() || value.getAsJsonArray().size() == 0) {
            throw new IllegalArgumentException(path + " must be a non-empty array of cuboids");
        }
        JsonArray values = value.getAsJsonArray();
        List<AABB> boxes = new ArrayList<>(values.size());
        for (int i = 0; i < values.size(); i++) {
            boxes.add(readModelBox(values.get(i), path + "[" + i + "]"));
        }
        return List.copyOf(boxes);
    }

    static @Nullable AABB readModelBounds(String id, @Nullable JsonObject params) {
        if (params == null || !params.has("model_bounds")) return null;
        return readModelBox(params.get("model_bounds"), id + ": model_bounds");
    }

    private static AABB readModelBox(JsonElement value, String path) {
        if (!value.isJsonArray() || value.getAsJsonArray().size() != 6) {
            throw new IllegalArgumentException(path + " must be [minX, minY, minZ, maxX, maxY, maxZ]");
        }
        JsonArray values = value.getAsJsonArray();
        double[] bounds = new double[6];
        for (int i = 0; i < bounds.length; i++) {
            bounds[i] = readFiniteCoordinate(values.get(i), path + "[" + i + "]");
        }
        for (int axis = 0; axis < 3; axis++) {
            if (bounds[axis] >= bounds[axis + 3]) {
                throw new IllegalArgumentException(path + " must have min < max on every axis");
            }
        }
        return new AABB(bounds[0], bounds[1], bounds[2], bounds[3], bounds[4], bounds[5]);
    }

    private static int readInt(@Nullable JsonObject params, String key, int fallback) {
        return params == null || !params.has(key) || params.get(key).isJsonNull()
                ? fallback : params.get(key).getAsInt();
    }

    private static Vec3 readModelOffset(String id, @Nullable JsonObject params) {
        if (params == null || !params.has("model_offset")) return Vec3.ZERO;
        JsonElement value = params.get("model_offset");
        String path = id + ": model_offset";
        if (!value.isJsonArray() || value.getAsJsonArray().size() != 3) {
            throw new IllegalArgumentException(path + " must be an array [x, y, z]");
        }
        JsonArray offset = value.getAsJsonArray();
        return new Vec3(readFiniteCoordinate(offset.get(0), path + ".x"),
                readFiniteCoordinate(offset.get(1), path + ".y"),
                readFiniteCoordinate(offset.get(2), path + ".z"));
    }

    private static List<Vec3> readConnectionsPoints(String id, @Nullable JsonObject params){
        if (params == null) return List.of();
        String key = "connection_points";
        if (!params.has(key)) return List.of();
        JsonElement value = params.get(key);
        if (!value.isJsonArray()){throw new IllegalArgumentException(id + "的" + key + "必须是挂点数组哦");}
        JsonArray array = value.getAsJsonArray();
        List<Vec3> points = new ArrayList<>(array.size());
        for (int i = 0 ; i < array.size() ; i++){
            JsonElement entry = array.get(i);
            String path = id + "的" + key + "[" + i + "]";
            if (!entry.isJsonArray() || entry.getAsJsonArray().size() != 3){throw new IllegalArgumentException(path + "必须是包含三个坐标的数组[x,y,z]哦");}
            JsonArray point = entry.getAsJsonArray();
            double x = readFiniteCoordinate(point.get(0), path + ".x");
            double y = readFiniteCoordinate(point.get(1), path + ".y");
            double z = readFiniteCoordinate(point.get(2), path + ".z");
            points.add(new Vec3(x,y,z));
        }
        return List.copyOf(points);
    }

    private static double readFiniteCoordinate(JsonElement value , String path){
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()){throw new IllegalArgumentException(path + "必须是数字哦");}
        double number = value.getAsDouble();
        if (!Double.isFinite(number)){throw new IllegalArgumentException(path + "必须是有限数字哦");}
        return number;
    }

    private static TrussShape readShape(@Nullable JsonObject params) {
        if (params == null || !params.has(PARAM_SHAPE) || params.get(PARAM_SHAPE).isJsonNull()) {
            return TrussShape.SMALL;
        }
        return switch (params.get(PARAM_SHAPE).getAsString().toLowerCase(Locale.ROOT)) {
            case "big" -> TrussShape.BIG;
            case "pillar" -> TrussShape.PILLAR;
            case "full" -> TrussShape.FULL_BLOCK;
            default -> TrussShape.SMALL;
        };
    }
}
