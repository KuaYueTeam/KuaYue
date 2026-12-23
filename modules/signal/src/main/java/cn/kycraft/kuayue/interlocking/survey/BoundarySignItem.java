package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.interlocking.signal.ConfiguredSignalBlock;

import com.simibubi.create.content.trains.track.ITrackBlock;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.*;
import net.minecraft.world.level.block.Block;

public final class BoundarySignItem extends BlockItem {
    public BoundarySignItem(Block b, Item.Properties p) {
        super(b, p);
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        if (context.getHand() != InteractionHand.MAIN_HAND) return InteractionResult.FAIL;
        if (!(context.getPlayer() instanceof ServerPlayer player)) return InteractionResult.SUCCESS;
        var block = context.getLevel().getBlockState(context.getClickedPos()).getBlock();
        if (block instanceof ITrackBlock || block instanceof ConfiguredSignalBlock<?>) {
            BoundaryEditor.choose(player, context.getClickedPos(), null);
            return InteractionResult.SUCCESS;
        }
        var place = new BlockPlaceContext(context);
        var target = BoundaryEditor.pending(player);
        if (target == null) return InteractionResult.FAIL;
        var result = super.place(place);
        if (result.consumesAction()) BoundaryEditor.placed(player, place.getClickedPos(), target);
        return result;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        return InteractionResult.FAIL;
    }
}
