package cn.kycraft.kuayue.coupling.event;

import net.createmod.catnip.data.Pair;
import net.neoforged.bus.api.Event;

import java.util.UUID;

public final class TrainCrashEvent extends Event {

    private final UUID trainA;
    private final UUID trainB;
    private final float deltaSpeed;
    private final float reverseCoefficient;
    private final Pair<Float, Float> speedsBefore;
    private final Pair<Float, Float> speedsAfter;

    public TrainCrashEvent(
            UUID trainA,
            UUID trainB,
            float deltaSpeed,
            float reverseCoefficient,
            Pair<Float, Float> speedsBefore,
            Pair<Float, Float> speedsAfter
    ) {
        this.trainA = trainA;
        this.trainB = trainB;
        this.deltaSpeed = deltaSpeed;
        this.reverseCoefficient = reverseCoefficient;
        this.speedsBefore = speedsBefore;
        this.speedsAfter = speedsAfter;
    }

    public UUID getTrainA() {
        return trainA;
    }

    public UUID getTrainB() {
        return trainB;
    }

    public float getDeltaSpeed() {
        return deltaSpeed;
    }

    public float getReverseCoefficient() {
        return reverseCoefficient;
    }

    public Pair<Float, Float> getSpeedsBefore() {
        return speedsBefore;
    }

    public Pair<Float, Float> getSpeedsAfter() {
        return speedsAfter;
    }
}
