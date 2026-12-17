package cn.kycraft.kuayue.coupling.conductor;

import com.simibubi.create.content.trains.GlobalRailwayManager;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

public final class ConductorType {

    @FunctionalInterface
    public interface Factory {
        Conductable create(ConductorType type, Train train, Carriage carriage, boolean isLeading);
    }

    @FunctionalInterface
    public interface Deserializer {
        Conductable deserialize(ConductorType type, @Nullable GlobalRailwayManager railway, CompoundTag nbt);
    }

    private static final Map<ResourceLocation, ConductorType> REGISTRY = new ConcurrentHashMap<>();

    private final ResourceLocation id;
    private final Factory factory;
    private final Deserializer deserializer;

    public ConductorType(ResourceLocation id, Factory factory, Deserializer deserializer) {
        this.id = Objects.requireNonNull(id, "id");
        this.factory = Objects.requireNonNull(factory, "factory");
        this.deserializer = Objects.requireNonNull(deserializer, "deserializer");
    }

    public Conductable build(Train train, Carriage carriage, boolean isLeading) {
        return factory.create(this, train, carriage, isLeading);
    }

    public Conductable build(@Nullable GlobalRailwayManager railway, CompoundTag nbt) {
        return deserializer.deserialize(this, railway, nbt);
    }

    public ResourceLocation id() {
        return id;
    }

    public static ConductorType register(ConductorType type) {
        Objects.requireNonNull(type, "type");
        REGISTRY.put(type.id(), type);
        return type;
    }

    public static @Nullable ConductorType get(ResourceLocation id) {
        return REGISTRY.get(id);
    }

    public static boolean contains(ResourceLocation id) {
        return REGISTRY.containsKey(id);
    }

    public static Map<ResourceLocation, ConductorType> all() {
        return Collections.unmodifiableMap(REGISTRY);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof ConductorType other)) {
            return false;
        }
        return id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return "ConductorType{" + id + '}';
    }
}
