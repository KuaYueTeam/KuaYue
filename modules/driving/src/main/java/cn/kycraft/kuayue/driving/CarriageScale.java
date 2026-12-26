package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.create.compat.drive.ExternalTrainCarriers;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.drive.TrainDynamicsSystem;
import cn.kycraft.lattice.create.interaction.CarriagePartPicker;
import cn.kycraft.lattice.create.interaction.ContraptionBlockView;
import cn.kycraft.lattice.create.interaction.ContraptionInteractionShapes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.Locale;

/** Reads a consist on demand. The driver's declared gross weight is never a mass source. */
public final class CarriageScale extends Item {
    CarriageScale() {
        super(new Properties().stacksTo(1));
    }

    /** Resolve the hit again on the server. No client-supplied train ID is used. */
    public static CarriagePartPicker.Hit<BlockPos> pick(Player player) {
        double reach = player.blockInteractionRange() + 3;
        return CarriagePartPicker.pick(player, 1, (entity, car, ray) -> {
            var blocks = new ContraptionBlockView(car, player.level());
            for (var entry : car.getBlocks().values()) {
                var pos = entry.pos();
                if (pos.distToCenterSqr(ray.origin()) > reach * reach) continue;
                var state = entry.state();
                var shape = ContraptionInteractionShapes.shape(state, car, player.level(), pos,
                        () -> state.getShape(blocks, pos));
                shape.forAllBoxes((x, y, z, a, b, c) ->
                        ray.box(pos, pos, new AABB(x, y, z, a, b, c).move(pos)));
            }
        });
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (player instanceof ServerPlayer server && !server.getCooldowns().isOnCooldown(this)) {
            var hit = pick(player);
            if (hit == null) return InteractionResultHolder.pass(stack);
            var address = TrainDeviceManager.getManager(hit.entity(), hit.owner());
            if (address == null) return InteractionResultHolder.pass(stack);
            server.getCooldowns().addCooldown(this, 10);
            weigh(server, address.getFirst());
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    static void block(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getItemStack().getItem() instanceof CarriageScale)
                || !ModList.get().isLoaded("sable")
                || !SableMass.inBounds(event.getLevel(), event.getPos())) return;
        event.setUseBlock(net.neoforged.neoforge.common.util.TriState.FALSE);
        if (event.getLevel() instanceof ServerLevel level && event.getEntity() instanceof ServerPlayer player) {
            var hit = ExternalTrainCarriers.inspect(level, event.getPos());
            if (hit == null || player.isSpectator() || level.getBlockState(event.getPos()).isAir()
                    || player.getEyePosition().distanceTo(hit.worldPosition()) > player.blockInteractionRange() + 1)
                return;
            if (player.getCooldowns().isOnCooldown(event.getItemStack().getItem())) return;
            player.getCooldowns().addCooldown(event.getItemStack().getItem(), 10);
            var masses = ModList.get().isLoaded("loconautics")
                    ? LkjLoconautics.weigh(level, hit.id()) : java.util.List.<Double>of();
            if (!masses.isEmpty()) {
                for (int i = 0; i < masses.size(); i++) report(player, i, masses.get(i), "sable");
            } else {
                var consist = hit.devices() == null ? java.util.List.<ExternalTrainCarriers.Carrier>of()
                        : ExternalTrainCarriers.carriers(hit.devices().trainManager());
                if (consist.size() <= 1) report(player, 0, SableMass.read(level, hit.id()), "sable");
                else for (var carrier : consist) report(player, carrier.location(BlockPos.ZERO).carriageIndex(),
                        SableMass.read(carrier.level(), carrier.bodyId()), "sable");
            }
            event.setCancellationResult(InteractionResult.SUCCESS);
            event.setCanceled(true);
        }
    }

    private static final class SableMass {
        static boolean inBounds(Level level, BlockPos pos) {
            var container = dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level);
            return container != null && container.inBounds(pos);
        }

        static double read(ServerLevel level, java.util.UUID id) {
            var container = dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level);
            if (container != null && container.getSubLevel(id)
                    instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel body
                    && body.getSelfMassTracker() != null) return body.getSelfMassTracker().getMass();
            return Double.NaN;
        }
    }

    static void weigh(ServerPlayer player, TrainDeviceManager manager) {
        var dynamics = manager.getSystem(TrainDynamicsSystem.TYPE);
        int index = 0;
        for (var car : manager.carriages()) {
            var equipment = car.equipment();
            if (equipment != null) report(player, index, equipment.massKg(), "kg");
            else if (dynamics != null) report(player, index, dynamics.basicVehicle.massKg(), "basic");
            else report(player, index, Double.NaN, "unknown");
            index++;
        }
    }

    private static void report(ServerPlayer player, int index, double mass, String unit) {
        player.sendSystemMessage(Component.translatable("message.kuayue.carriage_scale."
                + (Double.isFinite(mass) ? unit : "unknown"), index + 1, String.format(Locale.ROOT, "%.2f", mass)));
    }
}
