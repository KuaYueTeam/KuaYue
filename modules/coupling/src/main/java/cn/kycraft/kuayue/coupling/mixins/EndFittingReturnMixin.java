package cn.kycraft.kuayue.coupling.mixins;

import cn.kycraft.kuayue.coupling.attachment.FittingPlacement;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.simibubi.create.content.trains.entity.Train;

import net.minecraft.core.*;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = Train.class, remap = false)
public abstract class EndFittingReturnMixin {
    @WrapOperation(
            method = "disassemble",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/simibubi/create/content/trains/entity/Train;canDisassemble()Z"))
    private boolean kuayue$checkBothSides(
            Train train, Operation<Boolean> original, Direction dir, BlockPos station) {
        if (!original.call(train) || !FittingPlacement.canReturn(train, dir, station)) return false;
        for(int i=1;i<train.carriages.size();i++) FittingPlacement.releaseCable(train,i-1,true);
        return true;
    }
}
