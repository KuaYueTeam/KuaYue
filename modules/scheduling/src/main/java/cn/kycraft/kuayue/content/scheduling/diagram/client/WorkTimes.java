package cn.kycraft.kuayue.content.scheduling.diagram.client;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.DAY_SECONDS;

/** Moving the start keeps the length. Editing the end changes the length across midnight. */
final class WorkTimes {
    final PlanTimeField start, end, duration;

    WorkTimes(int instant, int length) {
        start = new PlanTimeField(instant, false);
        end = new PlanTimeField((instant + length) % DAY_SECONDS, false);
        duration = new PlanTimeField(length);
    }

    void changed(PlanTimeField edited) {
        if (edited == end) {
            duration.derive(Math.floorMod(end.seconds() - start.seconds(), DAY_SECONDS));
        } else {
            end.derive((start.seconds() + duration.seconds()) % DAY_SECONDS);
        }
    }
}
