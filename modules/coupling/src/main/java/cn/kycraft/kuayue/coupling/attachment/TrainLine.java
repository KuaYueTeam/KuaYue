package cn.kycraft.kuayue.coupling.attachment;

import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Describes a physical through-line carried between carriages.
 *
 * <p>The {@code connector} identifies physical mating shell compatibility; {@code id} identifies
 * the logical function carried over the line. Addons should register custom lines during mod
 * initialization before trains are loaded or scanned. Registration is thread-safe and rejects
 * duplicate IDs with {@link IllegalArgumentException}.
 */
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

    public TrainLine {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(connector, "connector");
    }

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
                || (other != null
                        && !mechanical
                        && !other.mechanical
                        && valve == other.valve
                        && connector.equals(other.connector));
    }

    /**
     * Registers a line type globally. Must be called with a unique {@link #id()}; attempting to
     * register a duplicate ID throws {@link IllegalArgumentException}.
     */
    public static synchronized TrainLine register(TrainLine line) {
        Objects.requireNonNull(line, "line");
        if (TYPES.putIfAbsent(line.id(), line) != null)
            throw new IllegalArgumentException("Duplicate line " + line.id());
        return line;
    }

    public static synchronized @Nullable TrainLine get(@Nullable ResourceLocation id) {
        return id == null ? null : TYPES.get(id);
    }

    /** Returns an immutable snapshot of all registered line types in registration order. */
    public static synchronized List<TrainLine> types() {
        return List.copyOf(TYPES.values());
    }
}
