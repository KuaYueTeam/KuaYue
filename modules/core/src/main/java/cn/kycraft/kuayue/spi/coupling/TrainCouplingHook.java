package cn.kycraft.kuayue.spi.coupling;

import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;

import java.util.Objects;

public interface TrainCouplingHook {

    TrainCouplingHook NO_OP = new TrainCouplingHook() {};

    final class Holder {
        private static volatile TrainCouplingHook instance = NO_OP;

        private Holder() {}

        public static TrainCouplingHook get() {
            return instance;
        }

        public static void set(TrainCouplingHook hook) {
            instance = Objects.requireNonNull(hook, "hook");
        }
    }

    static TrainCouplingHook get() {
        return Holder.get();
    }

    static void install(TrainCouplingHook hook) {
        Holder.set(hook);
    }

    /**
     * @return {@code true} to cancel Create's default {@link Train#crash()} handling.
     */
    default boolean onTrainCollision(Train train, Train other) {
        return false;
    }

    default void onTrainWrite(Train train, CompoundTag tag) {}

    /**
     * Persists coupling-related train data with access to Minecraft registry lookups.
     */
    default void onTrainWrite(Train train, CompoundTag tag, HolderLookup.Provider registries) {
        onTrainWrite(train, tag);
    }

    default void onTrainRead(Train train, CompoundTag tag) {}

    /**
     * Restores coupling-related train data with access to Minecraft registry lookups.
     */
    default void onTrainRead(Train train, CompoundTag tag, HolderLookup.Provider registries) {
        onTrainRead(train, tag);
    }

    /**
     * Notifies the coupling module when a schedule is assigned to a specific carriage of {@code train}.
     */
    default void onScheduleAssigned(Train train, int carriageIndex) {}
}
