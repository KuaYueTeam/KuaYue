package cn.kycraft.kuayue.coupling.attachment;

import static cn.kycraft.kuayue.coupling.attachment.TrainLine.*;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * Socket positions are measured in model pixels looking at the end of the vehicle. The origin is
 * the bottom centre of the outward face. Positive depth is towards the observer. Facing describes
 * the block, which faces inwards on a few older wagon models.
 */
public record EndLayout(ResourceLocation block, boolean facesIn, List<Socket> sockets) {
    private static final Map<ResourceLocation, EndLayout> MODELS = new LinkedHashMap<>();
    private static final Map<String, Socket> SLOTS = new HashMap<>();

    public record Socket(String key, TrainLine line, double right, double height, double depth) {
        public Vec3 anchor(BlockPos pos, Direction out) {
            return Vec3.atBottomCenterOf(pos)
                    .relative(out, .5 + depth / 16)
                    .relative(out.getCounterClockWise(), right / 16)
                    .add(0, height / 16, 0);
        }

        /** Rear of the standalone north-facing fitting is at [8,8,16]. */
        public Vec3 origin(BlockPos pos, Direction out) {
            return anchor(pos, out).relative(out, .5).subtract(.5, .5, .5);
        }
    }

    private static Socket at(String key, TrainLine line, double x, double y, double depth) {
        return new Socket(key, line, x, y, depth);
    }

    private static void model(
            String name, boolean facesIn, double hookY, double hookDepth, Socket... fittings) {
        var id = ResourceLocation.fromNamespaceAndPath("kuayue", name);
        var sockets = new ArrayList<Socket>();
        sockets.add(at("hook", COUPLER, 0, hookY, hookDepth));
        Collections.addAll(sockets, fittings);
        register(id, facesIn, sockets);
    }

    /** Called during common setup. Socket names, not list indices, identify mounted parts. */
    public static synchronized void register(
            ResourceLocation block, boolean facesIn, List<Socket> sockets) {
        if (MODELS.containsKey(block)
                || sockets.stream().filter(s -> s.line().mechanical()).count() != 1)
            throw new IllegalArgumentException("Invalid vehicle end " + block);
        var indexed = new LinkedHashMap<String, Socket>();
        for (var s : sockets) {
            String key = block + "/" + s.key;
            if (SLOTS.containsKey(key)
                    || indexed.putIfAbsent(key, new Socket(key, s.line, s.right, s.height, s.depth))
                            != null) throw new IllegalArgumentException("Duplicate socket " + key);
        }
        SLOTS.putAll(indexed);
        MODELS.put(block, new EndLayout(block, facesIn, List.copyOf(indexed.values())));
    }

    static {
        // Mirror-image reservoir cocks and two distinct jumper sockets must retain their own UUIDs.
        model(
                "df11_cowcatcher",
                false,
                4.25,
                4.24,
                at("brake", BRAKE, 6.5, 2.75, -3.2),
                at("main_left", RESERVOIR, -10.5, 5.8, -3.2),
                at("main_right", RESERVOIR, 10.5, 5.8, -3.2),
                at("mu", CONTROL, 7, 12.75, -3.05));
        model(
                "df5_cowcatcher",
                false,
                3.8,
                -3.25,
                at("brake", BRAKE, 6, 3, -7.95),
                at("communication", INFORMATION, 8, 7, -8));
        model(
                "hxd3d_cowcatcher",
                false,
                4.5,
                14.65,
                at("brake", BRAKE, 8.5, 3.5, 6.4),
                at("main_left", RESERVOIR, -12.25, 4.75, 6.4),
                at("main_right", RESERVOIR, 12.25, 4.75, 6.4),
                at("mu_left", CONTROL, -10.5, 12.5, 8),
                at("mu_right", CONTROL, 10.5, 12.5, 8),
                at("communication", INFORMATION, -4.5, 12.5, 8),
                at("power_left", POWER, -16.8, 3.75, 6.5),
                at("power_right", POWER, 16.8, 3.75, 6.5));
        model("freight_c70_end_face", true, -11.75, 9.7, at("brake", BRAKE, 7.25, -9.25, -.25));
        model("freight_nx70_end_face", true, -10.8, 9.4, at("brake", BRAKE, 7.75, -8.95, 3.95));
        model("22_coupler", true, 4.1, 8, at("brake", BRAKE, 8.75, 9.1, .96));
        model(
                "new_coupler_25k_1",
                false,
                10,
                8.75,
                at("brake", BRAKE, 8.5, 8.25, .75),
                at("main", RESERVOIR, 12.5, 8.25, .75));
        model(
                "new_coupler_25k_2",
                false,
                10,
                8.75,
                at("brake", BRAKE, 8.5, 8.25, .75),
                at("main", RESERVOIR, 12.5, 8.25, .75));
    }

    public static EndLayout get(ResourceLocation key) {
        return MODELS.get(key);
    }

    public static EndLayout of(BlockState state) {
        return get(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
    }

    public Direction outward(BlockState state) {
        var facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
        return facesIn ? facing.getOpposite() : facing;
    }

    static Socket socket(String key) {
        return SLOTS.get(key);
    }
}
