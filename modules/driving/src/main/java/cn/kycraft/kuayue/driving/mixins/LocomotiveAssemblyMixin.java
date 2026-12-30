package cn.kycraft.kuayue.driving.mixins;

import cn.kycraft.kuayue.driving.MonitorModule;
import com.simibubi.create.content.contraptions.AssemblyException;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Validate each complete carriage before Create removes any blocks from the world. */
@Mixin(value = Contraption.class, remap = false)
abstract class LocomotiveAssemblyMixin {
    @Inject(method = "searchMovedStructure", at = @At("RETURN"))
    private void kuayue$checkControllers(Level world, BlockPos anchor, Direction direction,
            CallbackInfoReturnable<Boolean> result) throws AssemblyException {
        if (!result.getReturnValueZ() || !((Object) this instanceof CarriageContraption car)) return;
        boolean found = false, keyed = false;
        for (var info : car.getBlocks().values()) {
            if (info.state().getBlock() instanceof cn.kycraft.kuayue.driving.CabBlock
                    && info.nbt() != null && info.nbt().getCompound("Cab").contains("DriverKey")) {
                if (keyed) throw new AssemblyException(Component.translatable("gui.kuayue.duplicate_driver_key"));
                keyed = true;
            }
            if (!info.state().is(MonitorModule.CONTROLLER.get())) continue;
            if (found) throw new AssemblyException(Component.translatable("gui.kuayue.duplicate_locomotive_controller"));
            found = true;
        }
    }
}
