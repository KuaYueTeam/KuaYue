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

    /**
     * Registers a conductor type in the thread-safe global registry.
     *
     * <p>Addons should register custom types during mod initialization before trains are scanned or
     * loaded. Re-registering the exact same instance is idempotent; registering a different
     * {@link ConductorType} under an already-registered {@link #id()} throws
     * {@link IllegalArgumentException}.
     */
    public static ConductorType register(ConductorType type) {
        Objects.requireNonNull(type, "type");
        ConductorType existing = REGISTRY.putIfAbsent(type.id(), type);
        if (existing != null && existing != type) {
            throw new IllegalArgumentException("Duplicate conductor type: " + type.id());
        }
        return type;
    }

    public static @Nullable ConductorType get(@Nullable ResourceLocation id) {
        return id == null ? null : REGISTRY.get(id);
    }

    public static boolean contains(@Nullable ResourceLocation id) {
        return id != null && REGISTRY.containsKey(id);
    }

    /** Returns an unmodifiable view of all registered conductor types. */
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
