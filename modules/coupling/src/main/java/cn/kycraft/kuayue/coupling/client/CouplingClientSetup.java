package cn.kycraft.kuayue.coupling.client;

import cn.kycraft.kuayue.coupling.attachment.PortInteraction;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.coupling.network.TrainCouplingPayloads;

import com.simibubi.create.AllItems;

import dev.engine_room.flywheel.lib.model.baked.PartialModel;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.UUID;

public final class CouplingClientSetup {

    static final PartialModel HOSE_JOINT =
            PartialModel.of(
                    ResourceLocation.fromNamespaceAndPath("kuayue", "block/fittings/knuckle"));

    private CouplingClientSetup() {}

    // Vanilla handles use before LocalPlayer samples the sneak key and sends its update.
    // Keep a fixed fitting on the vanilla block-use path, after that movement packet.
    private record FixedClick(LocalPlayer player, BlockHitResult hit, UUID port, boolean sneak) {}
    private static FixedClick afterMovement;

    private static void finishInput(ClientTickEvent.Post event) {
        var click = afterMovement;
        afterMovement = null;
        if (click == null) return;
        var mc = Minecraft.getInstance();
        if (mc.player != click.player() || mc.gameMode == null || mc.screen != null
                || mc.player.isShiftKeyDown() != click.sneak()) return;
        var current = LinkPreview.aim(mc, 1);
        if (current == null || current.entity() != null || !current.port().id().equals(click.port())) return;
        var hand = InteractionHand.MAIN_HAND;
        if (mc.gameMode.useItemOn(mc.player, hand, click.hit()).shouldSwing()) mc.player.swing(hand);
    }

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(CouplerOverlayHandler::registerGuiLayers);
        LinkPreview.register();
        NeoForge.EVENT_BUS.addListener(CouplingClientSetup::finishInput);
        cn.kycraft.kuayue.coupling.client.diagnostics.TesterLayout.register();
        modEventBus.addListener(FittingRenderer::register);
        NeoForge.EVENT_BUS.addListener(VehicleEndRenderer::addStaticParts);
        NeoForge.EVENT_BUS.addListener(
                EventPriority.HIGHEST, CouplingClientSetup::onInteractionKey);
    }

    private static void onInteractionKey(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) {
            return;
        }
        if (mc.player
                .getMainHandItem()
                .is(cn.kycraft.kuayue.coupling.attachment.EndFittings.TESTER.get())) {
            if (mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit
                    && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                    && mc.player.level().getBlockState(hit.getBlockPos()).is(
                            cn.kycraft.kuayue.coupling.diagnostics.VehicleMonitor.TESTER_TARGETS)) return;
            if (event.getHand() == InteractionHand.MAIN_HAND
                    && cn.kycraft.kuayue.coupling.diagnostics.VehicleMonitor.pick(mc.player)
                            != null) {
                event.setCanceled(true);
                event.setSwingHand(true);
                PacketDistributor.sendToServer(
                        new cn.kycraft.kuayue.coupling.diagnostics.VehiclePackets.Inspect());
            }
            return;
        }
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        var player = mc.player;
        boolean sneaking = mc.options.keyShift.isDown();
        boolean socketTool = PortInteraction.accepts(player.getMainHandItem());
        if (socketTool || AllItems.WRENCH.isIn(player.getMainHandItem())) {
            var target = LinkPreview.aim(mc, 1);
            if (target != null) {
                if (LinkPreview.pressed) {
                    event.setCanceled(true);
                    event.setSwingHand(false);
                    return;
                }
                if (!socketTool && target.entity() != null) return;
                LinkPreview.pressed = true;
                var id = target.port().id();
                if (target.entity() != null) {
                    event.setCanceled(true);
                    event.setSwingHand(true);
                    PacketDistributor.sendToServer(new TrainCouplingPayloads.SocketRequest(id, sneaking));
                } else if (player.isShiftKeyDown() != sneaking && mc.hitResult instanceof BlockHitResult hit) {
                    event.setCanceled(true);
                    event.setSwingHand(false);
                    afterMovement = new FixedClick(player, hit, id, sneaking);
                }
                return;
            }
            if (socketTool) return;
        }
        CouplerOverlayHandler.AimedCouplerTarget aimed =
                CouplerOverlayHandler.findAimedTarget(mc, 1.0f);
        if (aimed == null) {
            return;
        }
        if (sneaking) {
            event.setCanceled(true);
            event.setSwingHand(true);
            float initialOffset = 0.0f;
            CouplingDeviceSystem device = CouplingDeviceSystem.get(aimed.train());
            int idx = aimed.carriageIndex();
            if (device != null && idx >= 0 && idx < device.getCarriages().size()) {
                initialOffset = device.getCarriages().get(idx).heightOffset;
            }
            mc.setScreen(new CarriageHeightScreen(aimed.train().id, idx, initialOffset));
            return;
        }
        if (!aimed.canDivide()) {
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(true);
        PacketDistributor.sendToServer(
                new TrainCouplingPayloads.TrainDivideRequestPayload(
                        aimed.train().id, aimed.splitIndex()));
    }
}
