package cn.kycraft.kuayue.mixins;

import cn.kycraft.kuayue.spi.coupling.ScheduleTracker;
import cn.kycraft.kuayue.spi.coupling.TrainCouplingHook;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.schedule.ScheduleItem;
import cn.kycraft.lattice.create.content.train.CarriageContraptionEntityAccess;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ScheduleItem.class, remap = false)
public abstract class ScheduleItemMixin {

    @Inject(
            method = "handScheduleTo",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/simibubi/create/content/trains/schedule/ScheduleRuntime;setSchedule(Lcom/simibubi/create/content/trains/schedule/Schedule;Z)V"
            )
    )
    private void kuayue$trackScheduleOwnerCarriage(
            ItemStack stack,
            Player player,
            LivingEntity interactionTarget,
            InteractionHand usedHand,
            CallbackInfoReturnable<InteractionResult> cir
    ) {
        if (interactionTarget == null) {
            return;
        }
        if (!(interactionTarget.getRootVehicle() instanceof CarriageContraptionEntity cce)) {
            return;
        }
        Carriage carriage = cce instanceof CarriageContraptionEntityAccess access
                ? access.lattice$getCarriage()
                : cce.getCarriage();
        if (carriage == null || carriage.train == null) {
            return;
        }
        Train train = carriage.train;
        int index = train.carriages.indexOf(carriage);
        if (index >= 0 && train instanceof ScheduleTracker tracker) {
            tracker.kuayue$setScheduleOwnerIndex(index);
            TrainCouplingHook.get().onScheduleAssigned(train, index);
        }
    }
}
