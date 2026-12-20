package cn.kycraft.kuayue.driving;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import java.util.*;
import java.util.function.BiFunction;

/** Registered equipment semantics, independent of its block, slot and carrier. */
public record DeviceType(
        ResourceLocation id,
        String title,
        Role role,
        BiFunction<UUID, CompoundTag, DeviceRuntime> factory) {
    public enum Role {
        INSTRUMENT,
        EQUIPMENT
    }

    private static final Map<ResourceLocation, DeviceType> TYPES = new LinkedHashMap<>();

    public DeviceType {
        Objects.requireNonNull(id);
        Objects.requireNonNull(title);
        Objects.requireNonNull(role);
        Objects.requireNonNull(factory);
    }

    public static DeviceType register(DeviceType type) {
        if (TYPES.putIfAbsent(type.id, type) != null)
            throw new IllegalArgumentException("Duplicate device type " + type.id);
        return type;
    }

    public static DeviceType find(ResourceLocation id) {
        return TYPES.get(id);
    }

    public static Collection<DeviceType> values() {
        return List.copyOf(TYPES.values());
    }
}
