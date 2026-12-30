package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.storage.DeviceLinks;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.List;

final class SignalTool extends Item {
    final boolean pliers;

    SignalTool(boolean pliers) {
        super(new Properties().stacksTo(1));
        this.pliers = pliers;
    }

    static boolean holding(Player p) {
        return p.getMainHandItem().getItem() instanceof SignalTool
                || p.getOffhandItem().getItem() instanceof SignalTool;
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext ctx) {
        Player player = ctx.getPlayer();
        if (player == null) return InteractionResult.PASS;
        BlockPos hit = ctx.getClickedPos();
        if (player.isShiftKeyDown()) {
            return sneak(player, stack)
                    ? InteractionResult.sidedSuccess(ctx.getLevel().isClientSide)
                    : InteractionResult.PASS;
        } else if (!SignalWiring.supported(ctx.getLevel(), hit)) {
            return InteractionResult.PASS;
        } else if (player instanceof ServerPlayer sp
                && player.mayBuild()
                && !player.isSpectator()
                && sp.canInteractWithBlock(hit, 0)
                && sp.serverLevel().mayInteract(sp, hit)) {
            try {
                RelayEquipment.tell(sp, interact(sp, stack, hit));
            } catch (IllegalArgumentException e) {
                RelayEquipment.tell(sp, e.getMessage());
            }
        }
        return InteractionResult.sidedSuccess(ctx.getLevel().isClientSide);
    }

    private String interact(ServerPlayer player, ItemStack stack, BlockPos hit) {
        var level = player.serverLevel();
        var target = SignalWiring.at(level, hit);
        if (target == null) return "请先安装图纸";
        if (pliers) return WirePackets.cut(player, hit, target);
        String dim = level.dimension().location().toString();
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (!DeviceLinks.hasSelection(tag)) {
            CustomData.update(
                    DataComponents.CUSTOM_DATA,
                    stack,
                    t -> {
                        DeviceLinks.select(t, hit, dim);
                        t.putUUID("WireOrigin", target.remember());
                    });
            return "已选中 " + target.label() + "，右击另一台设备接线";
        }
        DeviceLinks.cancel(stack);
        var start = DeviceLinks.selectedPos(tag);
        if (!dim.equals(DeviceLinks.selectedDim(tag))) return "不能跨维度连接，已取消选中";
        if (!tag.hasUUID("WireOrigin") || !level.mayInteract(player, start)) return "请重新选择接线起点";
        var source = SignalWiring.loadForEdit(level, start);
        if (source == null || !tag.getUUID("WireOrigin").equals(source.id())
                || player.serverLevel() != level || !player.canInteractWithBlock(hit,0)
                || target.tile().isRemoved()) return "设备已变化，请重新选择";
        return new SignalWiring(level, source).change(target, false);
    }

    private boolean sneak(Player player, ItemStack stack) {
        if (!pliers
                && DeviceLinks.hasSelection(
                        stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                                .copyTag())) {
            if (player instanceof ServerPlayer sp && DeviceLinks.cancel(stack))
                RelayEquipment.tell(sp, "已取消接线");
            return true;
        }
        if (player.level().isClientSide) {
            return WirePackets.lock.require().getAsBoolean();
        }
        return player instanceof ServerPlayer sp && WirePackets.canLock(sp);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(
            Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (!player.isShiftKeyDown()) return InteractionResultHolder.pass(stack);
        return sneak(player, stack)
                ? InteractionResultHolder.sidedSuccess(stack, level.isClientSide)
                : InteractionResultHolder.pass(stack);
    }

    @Override
    public void appendHoverText(
            ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        lines.add(
                Component.translatable(getDescriptionId() + ".hint")
                        .withStyle(ChatFormatting.GRAY));
        lines.add(
                Component.translatable("item.kuayue.signal_wire.locate")
                        .withStyle(ChatFormatting.AQUA));
        if (!pliers && DeviceLinks.hasSelection(tag))
            lines.add(
                    Component.translatable(
                                    "item.kuayue.signal_wire.pending",
                                    DeviceLinks.selectedPos(tag).toShortString())
                            .withStyle(ChatFormatting.YELLOW));
    }
}
