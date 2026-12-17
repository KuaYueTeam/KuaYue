package cn.kycraft.kuayue.mixins;

import com.simibubi.create.content.trains.entity.Train;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Train.class)
public interface TrainAccessor {

    @Accessor("stress")
    double[] kuayue$getStress();

    @Accessor("stress")
    void kuayue$setStress(double[] stress);
}
