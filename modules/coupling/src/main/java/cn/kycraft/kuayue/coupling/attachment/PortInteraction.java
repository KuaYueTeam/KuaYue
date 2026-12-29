package cn.kycraft.kuayue.coupling.attachment;

import cn.kycraft.kuayue.coupling.network.TrainCouplingPayloads.LinkMotion;

import com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.neoforged.neoforge.network.PacketDistributor;

import org.joml.Vector3f;

import java.util.*;

/** Server-owned two-click gestures. A loose cable stays in the player's inventory until seated. */
public final class PortInteraction extends MovingInteractionBehaviour {
    private record Selection(
            ResourceKey<Level> dimension, UUID train, int slot, LinkMotion motion, long until) {
        SocketHit resolve(ServerPlayer player) {
            if (dimension != player.level().dimension()
                    || player.level().getGameTime() >= until
                    || player.getInventory().selected != slot
                    || player.hasDisconnected()) return null;
            var src = SocketHit.find(player.level(), motion.vehicle(), motion.pos(), motion.port());
            if (src == null
                    || !Objects.equals(src.trainId(), train)
                    || !src.canUse(player)
                    || src.port().mate() != null) return null;
            var held = player.getMainHandItem();
            return (src.port().line().valve()
                            ? held.isEmpty()
                            : held.is(EndFittings.CABLE.get()) && src.port().exposed())
                    ? src
                    : null;
        }
    }

    private static final Map<ServerPlayer, Selection> PENDING = new HashMap<>();

    public static void clear() {
        PENDING.clear();
    }

    public static void tick() {
        PENDING.entrySet()
                .removeIf(
                        entry -> {
                            var player = entry.getKey();
                            if (entry.getValue().resolve(player) != null) return false;
                            if (!player.hasDisconnected())
                                send(player, entry.getValue().motion, LinkMotion.CANCEL);
                            return true;
                        });
    }

    public static boolean accepts(ItemStack hand) {
        return hand.isEmpty() || hand.is(EndFittings.CABLE.get());
    }

    @Override
    public boolean handlePlayerInteraction(
            Player player, InteractionHand hand, BlockPos pos, AbstractContraptionEntity entity) {
        if (!(entity instanceof CarriageContraptionEntity)
                || hand != InteractionHand.MAIN_HAND
                || !accepts(player.getMainHandItem())) return false;
        if (player.level().isClientSide) return true;
        var target = SocketHit.pick(player, 1);
        return target != null
                && target.entity() == entity
                && target.fitting().pos().equals(pos)
                && operate(player, target);
    }

    private static void send(ServerPlayer player, LinkMotion motion, byte action) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(
                player,
                new LinkMotion(
                        player.getId(), motion.vehicle(), motion.pos(), motion.port(), action));
    }

    private static void sound(SocketHit hit, SoundEvent sound, float pitch) {
        var p = hit.outlet(1);
        hit.level().playSound(null, p.x, p.y, p.z, sound, SoundSource.BLOCKS, .55f, pitch);
    }

    private static void feedback(ServerPlayer player, SocketHit hit, boolean good) {
        var p = hit.outlet(1);
        var color = good ? new Vector3f(.12f, .95f, .24f) : new Vector3f(1, .065f, .035f);
        player.serverLevel()
                .sendParticles(
                        new DustParticleOptions(color, .55f),
                        p.x,
                        p.y,
                        p.z,
                        6,
                        .07,
                        .06,
                        .07,
                        .015);
    }

    static boolean operate(Player user, SocketHit hit) {
        return operate(user, hit, user.isShiftKeyDown());
    }

    static boolean operate(Player user, SocketHit hit, boolean detach) {
        if (!(user instanceof ServerPlayer player)
                || hit == null
                || !hit.canUse(player)
                || !accepts(player.getMainHandItem())) return false;
        var port = hit.port();
        var held = player.getMainHandItem();
        boolean hose = port.line().valve();
        boolean cable = held.is(EndFittings.CABLE.get());
        var request =
                new LinkMotion(
                        player.getId(),
                        hit.entityId(),
                        hit.fitting().pos(),
                        port.id(),
                        LinkMotion.SELECT);
        var selected = PENDING.get(player);
        var source = selected == null ? null : selected.resolve(player);
        if (selected != null && (source == null || source.port().id().equals(port.id()) || detach)) {
            PENDING.remove(player);
            send(player, selected.motion, LinkMotion.CANCEL);
            if (source != null && !detach) return message(player, "cancel");
            source = null;
        }

        if (busy(player, port)) return message(player, "busy");
        if (detach) {
            if (port.mate() == null) return message(player, "cancel");
            var peer = hit.peer();
            if (peer == null || !port.coupled(peer.port())) return message(player, "missing");
            int refundCount =
                    port.drainRefundableCables() + peer.port().drainRefundableCables();
            port.toggle(peer.port());
            for (int r = 0; r < refundCount; r++) {
                player.getInventory()
                        .placeItemBackInInventory(new ItemStack(EndFittings.CABLE.get()));
            }
            peer.changed();
            hit.changed();
            sound(hit, SoundEvents.CHAIN_BREAK, 1.2f);
        } else if (source == null && hose && !cable && (hit.valveHandle() || port.mate() != null)) {
            port.toggleValve();
            hit.changed();
            sound(hit, SoundEvents.LEVER_CLICK, port.open() ? 1.2f : .8f);
        } else if (source != null) {
            if (!source.fits(hit)) {
                feedback(player, hit, false);
                return message(player, "missing");
            }
            int priorRefunds =
                    source.port().takePendingRefundCables() + port.takePendingRefundCables();
            for (int r = 0; r < priorRefunds; r++) {
                player.getInventory()
                        .placeItemBackInInventory(new ItemStack(EndFittings.CABLE.get()));
            }
            if (cable) {
                source.port().installCable(port, !player.isCreative());
                held.consume(1, player);
            } else source.port().toggle(port);
            PENDING.remove(player);
            source.changed();
            hit.changed();
            send(player, selected.motion, LinkMotion.JOIN);
            feedback(player, hit, source.port().line().equals(port.line()));
            sound(hit, SoundEvents.CHAIN_PLACE, 1.35f);
        } else if (port.mate() != null) {
            return message(player, "occupied");
        } else if (!hose && (!cable || !port.exposed())) {
            port.toggleLid();
            hit.changed();
            send(player, request, port.exposed() ? LinkMotion.OPEN : LinkMotion.CLOSE);
            sound(
                    hit,
                    port.exposed()
                            ? SoundEvents.IRON_TRAPDOOR_OPEN
                            : SoundEvents.IRON_TRAPDOOR_CLOSE,
                    1.5f);
            return message(player, port.exposed() ? "lid_open" : "lid_closed");
        } else {
            if (hose && cable) return message(player, "missing");
            PENDING.put(
                    player,
                    new Selection(
                            player.level().dimension(),
                            hit.trainId(),
                            player.getInventory().selected,
                            request,
                            player.level().getGameTime() + 600));
            send(player, request, LinkMotion.SELECT);
            sound(hit, hose ? SoundEvents.CHAIN_HIT : SoundEvents.IRON_TRAPDOOR_CLOSE, 1.55f);
            return message(player, hose ? "select" : "select_cable");
        }
        if (source != null && !source.port().line().equals(port.line()))
            player.displayClientMessage(EndFittingBlock.status(port, source.port()), true);
        else player.displayClientMessage(Component.empty(), true);
        return true;
    }

    private static boolean busy(ServerPlayer player, EndPort port) {
        for (var entry : PENDING.entrySet())
            if (entry.getKey() != player && entry.getValue().motion.port().equals(port.id()))
                return true;
        return false;
    }

    private static boolean message(Player player, String key) {
        player.displayClientMessage(Component.translatable("gui.kuayue.end_fitting." + key), true);
        return true;
    }

    public static void update(AbstractContraptionEntity entity, CarriagePorts.Mount fitting) {
        if (entity == null || entity.level().isClientSide || entity.getContraption() == null) {
            return;
        }
        if (fitting.port().pendingRefundCables() > 0
                && entity instanceof CarriageContraptionEntity cce
                && cce.getContraption() instanceof com.simibubi.create.content.trains.entity.CarriageContraption cc) {
            FittingPlacement.settlePendingCables(cce, cc.getAssemblyDirection(), fitting);
        }
        if (fitting.socket() != null) return;
        var info = entity.getContraption().getBlocks().get(fitting.pos());
        if (info == null || !(info.state().getBlock() instanceof EndFittingBlock)) return;
        var tag = info.nbt() == null ? new net.minecraft.nbt.CompoundTag() : info.nbt().copy();
        tag.put("Port", fitting.port().save());
        var state =
                info.state()
                        .setValue(EndFittingBlock.LINKED, fitting.port().mate() != null)
                        .setValue(EndFittingBlock.OPEN, fitting.port().exposed());
        if (state != info.state() || !tag.equals(info.nbt()))
            entity.setBlock(fitting.pos(), new StructureBlockInfo(fitting.pos(), state, tag));
    }
}
