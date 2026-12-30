package cn.kycraft.kuayue.spi.coupling;

import com.simibubi.create.content.trains.entity.Train;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/** Server-side device handoff checks performed before Create starts disassembly. */
public final class TrainDisassembleHook {
    private static final List<Function<Train, String>> LISTENERS = new CopyOnWriteArrayList<>();

    private TrainDisassembleHook() {}

    /** Register a preflight check. Return an empty string to proceed or a reason to keep the train intact. */
    public static void register(Function<Train, String> listener) {
        LISTENERS.add(Objects.requireNonNull(listener));
    }

    /** Returns the first rejected handoff, or the empty string when disassembly may start. */
    public static String beforeDisassemble(Train train) {
        if (train == null) return "";
        for (var listener : LISTENERS) {
            String reason = listener.apply(train);
            if (!reason.isEmpty()) return reason;
        }
        return "";
    }
}
