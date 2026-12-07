package cn.kycraft.kuayue.mixins;

import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import net.createmod.catnip.data.Couple;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(CarriageBogey.class)
public interface CarriageBogeyAccessor {

    @Accessor("isLeading")
    boolean kuayue$isLeading();

    @Accessor("isLeading")
    void kuayue$setLeading(boolean leading);

    @Accessor("points")
    Couple<TravellingPoint> kuayue$getPoints();

    @Accessor("points")
    void kuayue$setPoints(Couple<TravellingPoint> points);
}
