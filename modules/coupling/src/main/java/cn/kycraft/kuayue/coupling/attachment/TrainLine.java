package cn.kycraft.kuayue.coupling.attachment;

import net.minecraft.resources.ResourceLocation;

import java.util.*;

/** The interface specifies the mating type and size. A line specifies what the car carries. */
public record TrainLine(
        ResourceLocation id, boolean valve, boolean mechanical, ResourceLocation connector) {
    private static final Map<ResourceLocation, TrainLine> TYPES = new LinkedHashMap<>();
    public static final TrainLine COUPLER = builtin("mechanical_coupler", false, true, "jan");
    public static final TrainLine BRAKE = builtin("brake_pipe", true, false, "air_hose");
    public static final TrainLine RESERVOIR =
            builtin("main_reservoir_pipe", true, false, "air_hose");
    public static final TrainLine CONTROL =
            builtin("multiple_unit_control", false, false, "control_plug");
    public static final TrainLine INFORMATION =
            builtin("train_communication", false, false, "communication_plug");
    public static final TrainLine POWER = builtin("train_power", false, false, "power_plug");

    public TrainLine(ResourceLocation id, boolean valve, boolean mechanical) {
        this(id, valve, mechanical, id);
    }

    private static TrainLine builtin(String name, boolean valve, boolean mechanical, String plug) {
        return register(
                new TrainLine(
                        ResourceLocation.fromNamespaceAndPath("kuayue", name),
                        valve,
                        mechanical,
                        ResourceLocation.fromNamespaceAndPath("kuayue", plug)));
    }

    public boolean electrical() {
        return !valve && !mechanical;
    }

    public boolean fits(TrainLine other) {
        return equals(other)
                || (!mechanical
                        && !other.mechanical
                        && valve == other.valve
                        && connector.equals(other.connector));
    }

    public static TrainLine register(TrainLine line) {
        if (TYPES.putIfAbsent(line.id(), line) != null)
            throw new IllegalArgumentException("Duplicate line " + line.id());
        return line;
    }

    public static TrainLine get(ResourceLocation id) {
        return TYPES.get(id);
    }

    public static List<TrainLine> types() {
        return List.copyOf(TYPES.values());
    }
}
