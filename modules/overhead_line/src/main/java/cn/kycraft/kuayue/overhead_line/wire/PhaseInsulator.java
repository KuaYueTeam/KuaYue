package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.lattice.content.line.Line;
import cn.kycraft.lattice.content.line.LineNetwork;
import com.simibubi.create.AllItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.Optional;

/** A single runner, installed on the server at the sight ray's first contact surface. */
@EventBusSubscriber(modid = KuaYue.MODID)
public final class PhaseInsulator {
    /** Shared identifier of the fitting and its construction item. */
    public static final ResourceLocation TYPE = ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "phase_insulator");
    /** Occupied length along the contact wire in blocks. */
    public static final double LENGTH = 2;

    private PhaseInsulator() {}

    static Optional<Line.Attachment> at(Line carrier, double station) {
        return at(carrier, station, 0);
    }

    static Optional<Line.Attachment> at(Line carrier, double station, double margin) {
        return carrier.attachments().stream().filter(f -> f.slot() == 0 && f.type().equals(TYPE)
                && station >= f.from() - margin && station <= f.to() + margin).findFirst();
    }

    static Line install(LineNetwork net, Line carrier, double station) {
        if (!carrier.type().equals(ContactLines.CARRIER)) throw new IllegalArgumentException("Expected a contact span");
        return net.attach(carrier, Line.Attachment.inline(TYPE, 0, station, LENGTH));
    }

    private record Target(Line carrier, double station, Vec3 point) {}

    private static Optional<Target> pick(LineNetwork net, Vec3 eye, Vec3 end) {
        for (var hit : net.sweep(eye, end, .15)) {
            Line line = net.line(hit.line());
            if (!line.type().equals(ContactLines.CARRIER)) continue;
            var path = net.path(line.id());
            double station = path.project(eye.lerp(end, (hit.enter() + hit.leave()) * .5));
            return Optional.of(new Target(line, station, path.at(station)));
        }
        return Optional.empty();
    }

    /** Handles an unobstructed click into the air, including the Create wrench. */
    @SubscribeEvent
    public static void useInAir(PlayerInteractEvent.RightClickItem event) {
        if (event.getEntity() instanceof ServerPlayer player && use(player, event.getHand())) {
            event.setCancellationResult(InteractionResult.CONSUME);
            event.setCanceled(true);
        }
    }

    /** Also handles a wire in front of a targeted block. The block itself limits reach. */
    @SubscribeEvent
    public static void useOnBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getEntity() instanceof ServerPlayer player && use(player, event.getHand())) {
            event.setCancellationResult(InteractionResult.CONSUME);
            event.setCanceled(true);
        }
    }

    static boolean use(ServerPlayer player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (stack.isEmpty() || player.isSpectator() || !player.mayBuild()) return false;
        boolean wrench = AllItems.WRENCH.isIn(stack);
        if (!wrench && !stack.is(BuiltInRegistries.ITEM.get(TYPE))) return false;
        var level = player.serverLevel();
        var eye = player.getEyePosition();
        var reach = eye.add(player.getViewVector(1).scale(player.blockInteractionRange()));
        var end = level.clip(new ClipContext(eye, reach, ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, player)).getLocation();
        var net = LineNetwork.get(level);
        var target = pick(net, eye, end).orElse(null);
        if (target == null) return false;
        var pos = BlockPos.containing(target.point());
        if (!level.mayInteract(player, pos)) return false;
        var carrier = target.carrier();
        if (wrench) {
            var device = at(carrier, target.station());
            if (device.isEmpty()) return false;
            net.detach(carrier, device.get());
            if (!player.hasInfiniteMaterials())
                player.getInventory().placeItemBackInInventory(new ItemStack(BuiltInRegistries.ITEM.get(TYPE)));
        } else {
            try {
                install(net, carrier, target.station());
            } catch (IllegalArgumentException noSpace) {
                player.displayClientMessage(Component.translatable("kuayue.overhead_line.phase_insulator.no_room"), true);
                return true;
            }
            if (!player.hasInfiniteMaterials()) stack.shrink(1);
        }
        player.swing(hand, true);
        level.playSound(null, pos, wrench ? SoundEvents.METAL_BREAK : SoundEvents.METAL_PLACE,
                SoundSource.BLOCKS, .7f, 1.2f);
        return true;
    }
}
