package cn.kycraft.kuayue.coupling.schedule;

import cn.kycraft.kuayue.spi.coupling.ScheduleTracker;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.schedule.Schedule;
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
        return getScheduleOwner(train) >= 0 && train.runtime.getSchedule() != null;
    }

    public void transferSchedule(Train from, Train to, int targetCarriageIndex) {
        Schedule schedule = from.runtime.getSchedule();
        if (schedule == null) {
            return;
        }
        boolean auto = from.runtime.isAutoSchedule;
        int currentEntry = from.runtime.currentEntry;
        boolean paused = from.runtime.paused;

        from.runtime.discardSchedule();
        detachSchedule(from);

        to.runtime.setSchedule(schedule, auto);
        to.runtime.currentEntry = currentEntry;
        to.runtime.paused = paused;
        attachScheduleToCarriage(to, targetCarriageIndex);
    }

    public void handleMerge(
            Train loco,
            Train attached,
            boolean isLocoHead,
            boolean shouldReverseCarriages,
            int oldLocoSize,
            int oldAttachedSize
    ) {
        if (loco == null || attached == null) {
            return;
        }
        int locoOwner = getScheduleOwner(loco);
        if (locoOwner < 0 && loco.runtime.getSchedule() != null) {
            locoOwner = 0;
        }
        if (locoOwner >= 0) {
            attachScheduleToCarriage(loco, isLocoHead ? locoOwner + oldAttachedSize : locoOwner);
        }

        int attachedOwner = getScheduleOwner(attached);
        if (attachedOwner < 0 && attached.runtime.getSchedule() != null) {
            attachedOwner = 0;
        }
        if (attachedOwner < 0 || attached.runtime.getSchedule() == null) {
            return;
        }

        if (loco.runtime.getSchedule() != null) {
            // Both trains have schedules: preserve loco's schedule and discard the attached train's runtime schedule.
            attached.runtime.discardSchedule();
            detachSchedule(attached);
            return;
        }

        int mappedAttachedIndex = shouldReverseCarriages
                ? (oldAttachedSize - 1 - attachedOwner)
                : attachedOwner;
        int targetIndex = isLocoHead ? mappedAttachedIndex : (oldLocoSize + mappedAttachedIndex);
        transferSchedule(attached, loco, targetIndex);
    }

    public void handleDivide(Train original, Train newTrain, int splitIndex) {
        if (original == null || newTrain == null || original.runtime.getSchedule() == null) {
            return;
        }
        int owner = getScheduleOwner(original);
        if (owner < 0) {
            owner = 0;
        }
        if (owner > splitIndex) {
            int targetIndex = owner - splitIndex - 1;
            transferSchedule(original, newTrain, targetIndex);
        }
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
