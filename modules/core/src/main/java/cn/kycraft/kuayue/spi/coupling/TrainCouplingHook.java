package cn.kycraft.kuayue.spi.coupling;

import cn.kycraft.kuayue.spi.ModuleService;

import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;


public interface TrainCouplingHook {

    final class Holder {
        private static final ModuleService<TrainCouplingHook> instance =
                new ModuleService<>("列车连挂");

        private Holder() {}

        public static TrainCouplingHook get() {
            return instance.require();
        }

        public static void set(TrainCouplingHook hook) {
            instance.bind(hook);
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

    /** Called on the game thread once Create has successfully disassembled this consist. */
    default void onDisassembled(Train train) {}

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
