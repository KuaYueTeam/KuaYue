package cn.kycraft.kuayue.mixins;

import com.simibubi.create.content.trains.entity.CarriageContraption;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(CarriageContraption.class)
public interface CarriageContraptionAccessor {

    @Accessor("forwardControls")
    boolean kuayue$hasForwardControls();

    @Accessor("forwardControls")
    void kuayue$setForwardControls(boolean forwardControls);

    @Accessor("backwardControls")
    boolean kuayue$hasBackwardControls();

    @Accessor("backwardControls")
    void kuayue$setBackwardControls(boolean backwardControls);
}
