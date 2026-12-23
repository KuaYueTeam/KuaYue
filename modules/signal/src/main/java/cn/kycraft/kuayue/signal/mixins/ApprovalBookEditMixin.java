package cn.kycraft.kuayue.signal.mixins;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ApprovalBookEditMixin {
    // Reuse vanilla's filtered page updates. The separate vanilla signing handler only accepts its
    // own book.
    @WrapOperation(
            method = "updateBookContents",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/ItemStack;is(Lnet/minecraft/world/item/Item;)Z"))
    private boolean kuayue$editableApproval(
            ItemStack stack, Item item, Operation<Boolean> original) {
        return original.call(stack, item) || stack.is(SignalModule.LINE_APPROVAL.getEntry());
    }
}
