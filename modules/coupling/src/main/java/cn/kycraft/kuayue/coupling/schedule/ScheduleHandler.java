package cn.kycraft.kuayue.coupling.schedule;

import cn.kycraft.kuayue.spi.coupling.ScheduleTracker;
import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.nbt.CompoundTag;

public final class ScheduleHandler {

    public static final String SCHEDULE_OWNER_TAG = "kuayue_schedule_owner";

    private static final ScheduleHandler INSTANCE = new ScheduleHandler();

    private ScheduleHandler() {}

    public static ScheduleHandler get() {
        return INSTANCE;
    }

    public void attachScheduleToCarriage(Train train, int carriageIndex) {
        if (train instanceof ScheduleTracker tracker) {
            tracker.kuayue$setScheduleOwnerIndex(carriageIndex);
        }
    }

    public int getScheduleOwner(Train train) {
        if (train instanceof ScheduleTracker tracker) {
            return tracker.kuayue$getScheduleOwnerIndex();
        }
        return -1;
    }

    public void detachSchedule(Train train) {
        attachScheduleToCarriage(train, -1);
    }

    public boolean isScheduleAttached(Train train) {
        return getScheduleOwner(train) >= 0;
    }

    public void saveScheduleHolder(Train train, CompoundTag tag) {
        int owner = getScheduleOwner(train);
        if (owner >= 0) {
            tag.putInt(SCHEDULE_OWNER_TAG, owner);
        }
    }

    public void readScheduleHolder(Train train, CompoundTag tag) {
        if (tag.contains(SCHEDULE_OWNER_TAG)) {
            attachScheduleToCarriage(train, tag.getInt(SCHEDULE_OWNER_TAG));
        } else {
            detachSchedule(train);
        }
    }
}
