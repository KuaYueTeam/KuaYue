package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.wire.ContactLines;
import cn.kycraft.kuayue.overhead_line.wire.PhaseInsulator;
import cn.kycraft.lattice.content.line.LineView;
import cn.kycraft.lattice.content.line.client.LineRenderers;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ModelEvent;

/** Draws the textured runner on the carrier's local axis with its sliding face at wire height. */
@EventBusSubscriber(modid = KuaYue.MODID, value = Dist.CLIENT)
public final class PhaseInsulatorRenderer {
    private static final ModelResourceLocation MODEL = ModelResourceLocation.standalone(
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "block/overhead_line/phase_insulator"));
    // The model spans 30 pixels along X. Keep the wire ends inside the two terminal sleeves.
    static final double SOCKET_OFFSET = PhaseInsulator.LENGTH * .42;

    private PhaseInsulatorRenderer() {}

    /** Shares the carrier marks with the wire mesh so the red conductor stops inside each clamp. */
    @SubscribeEvent
    public static void register(FMLClientSetupEvent event) {
        event.enqueueWork(() -> LineRenderers.trackMarks(ContactLines.CARRIER));
    }

    /** Bakes the same resource used by the construction item, including resource-pack overrides. */
    @SubscribeEvent
    public static void models(ModelEvent.RegisterAdditional event) {
        event.register(MODEL);
    }

    static boolean isRunner(LineView.Mark mark) {
        return mark.kind() == LineView.Kind.INLINE && mark.fitting().filter(PhaseInsulator.TYPE::equals).isPresent();
    }

    static void render(ClientLevel level, PoseStack stack, VertexConsumer out, Vec3 camera, LineView.Mark mark, double radius) {
        var mc = Minecraft.getInstance();
        var axis = mark.direction();
        var at = mark.point().subtract(camera);
        int light = LevelRenderer.getLightColor(level, BlockPos.containing(mark.point()));
        stack.pushPose();
        stack.translate(at.x, at.y, at.z);
        stack.mulPose(Axis.YP.rotation((float) Math.atan2(-axis.z, axis.x)));
        stack.mulPose(Axis.ZP.rotation((float) Math.atan2(axis.y, axis.horizontalDistance())));
        stack.scale((float) (PhaseInsulator.LENGTH * 16 / 30), 1, 1);
        stack.translate(-.5, -radius - .25 / 16, -.5);
        mc.getBlockRenderer().getModelRenderer().renderModel(stack.last(), out, null,
                mc.getModelManager().getModel(MODEL), 1, 1, 1, light, OverlayTexture.NO_OVERLAY);
        stack.popPose();
    }
}
