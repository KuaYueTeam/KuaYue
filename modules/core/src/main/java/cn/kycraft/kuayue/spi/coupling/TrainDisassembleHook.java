package cn.kycraft.kuayue.spi.coupling;

import com.simibubi.create.content.trains.entity.Train;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

public final class TrainDisassembleHook {
    private static final List<Consumer<Train>> LISTENERS = new CopyOnWriteArrayList<>();

    private TrainDisassembleHook() {}

    public static void register(Consumer<Train> listener) {
        LISTENERS.add(Objects.requireNonNull(listener));
    }

    public static void beforeDisassemble(Train train) {
        if (train == null) return;
        for (var listener : LISTENERS) listener.accept(train);
    }
}
