package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.KuaYue;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;

import java.io.IOException;

/** Continuous premultiplied-alpha screen blit shader used by the composite support preview. */
@EventBusSubscriber(modid = KuaYue.MODID, value = Dist.CLIENT)
public final class PreviewAlphaShader {
    public static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "overhead_preview_alpha");
    private static volatile ShaderInstance loaded;

    private PreviewAlphaShader() {}

    @SubscribeEvent
    public static void register(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(), ID,
                DefaultVertexFormat.POSITION_TEX_COLOR), shader -> loaded = shader);
    }

    public static void bind() {
        var shader = loaded;
        if (shader == null) throw new IllegalStateException("Overhead preview shader is not loaded: " + ID);
        RenderSystem.setShader(() -> shader);
    }
}
