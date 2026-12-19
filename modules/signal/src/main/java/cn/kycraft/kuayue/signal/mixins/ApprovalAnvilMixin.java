package cn.kycraft.kuayue.signal.mixins;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(AnvilMenu.class)
public abstract class ApprovalAnvilMixin {
    // Vanilla consumes the whole right slot at material cost zero, including on Shift-click.
    @WrapMethod(method = "onTake")
    private void kuayue$keepSeal(Player player, ItemStack result, Operation<Void> original) {
        var menu = (AnvilMenu) (Object) this;
        var right = menu.getSlot(1);
        var stamp = right.getItem();
        boolean stamping =
                menu.getSlot(0).getItem().is(SignalModule.PENDING_LINE_CARD.getEntry())
                        && stamp.is(SignalModule.SEAL.getEntry());
        original.call(player, result);
        if (stamping) right.set(stamp);
    }
}
