package cn.kycraft.kuayue.driving.mixins;

import cn.kycraft.kuayue.driving.MountedCabDevices;
import cn.kycraft.lattice.content.equipment.DeviceContainer;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;

import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Moving Create blocks are structure entries and do not receive world placement callbacks. */
@Mixin(value = CarriageContraptionEntity.class, remap = false)
public abstract class CarriageEquipmentMixin {
    @Inject(method = "setBlock", at = @At("HEAD"))
    private void kuayue$structureChanged(BlockPos pos, StructureBlockInfo next, CallbackInfo ci) {
        var entity = (CarriageContraptionEntity) (Object) this;
        if (entity.level().isClientSide || entity.getContraption() == null) return;
        var old = entity.getContraption().getBlocks().get(pos);
        if ((old != null && old.state().getBlock() instanceof DeviceContainer)
                == (next != null && next.state().getBlock() instanceof DeviceContainer)) return;
        var pair = TrainDeviceManager.getManager(entity, pos);
        if (pair != null) MountedCabDevices.invalidate(pair.getFirst().carriage(pair.getSecond()));
    }
}
