package cn.kycraft.kuayue.parts.bogeys.core;

import com.simibubi.create.content.trains.bogey.BogeySizes;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.create.CreateModBeans;
import cn.kycraft.lattice.create.client.registration.ClientBogeyRendererRegistry;
import cn.kycraft.lattice.create.client.rendering.BogeyModelRenderer;
import cn.kycraft.lattice.create.client.rendering.ProxyBogeyVisual;
import cn.kycraft.lattice.inject.class_loader.BeanOnlyIn;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Registers KuaYue's shared proxy visualizer with Create on the client. */
@Context
@CreateModBeans
@BeanOnlyIn.Client
public final class KuaYueBogeyClient {

    @Inject
    @Named("modEventBus")
    IEventBus modEventBus;

    @PostConstruct
    void init() {
        modEventBus.addListener(KuaYueBogeyClient::registerBlockEntityRenderer);
        // KuaYue starts its context before Lattice, so resolve the library-owned registry lazily.
        Lattice.afterRunning(modEventBus, this::registerRenderers);
    }

    private static void registerBlockEntityRenderer(EntityRenderersEvent.RegisterRenderers event) {
        BlockEntityType<? extends CommonBogeyBlockEntity> type = CommonBogeyBlock.GLOBAL_BE_TYPE.get();
        if (type == null) return;
        event.registerBlockEntityRenderer(type, BogeyModelRenderer::forVirtualBlock);
    }

    private void registerRenderers() {
        ClientBogeyRendererRegistry renderers =
                Lattice.getBean(ClientBogeyRendererRegistry.class);
        KuaYueBogeyRenderers.install(binding -> register(renderers, binding));
    }

    private void register(
            ClientBogeyRendererRegistry renderers,
            KuaYueBogeyRenderers.Binding binding
    ) {
        renderers.register(
                binding.handle(),
                () -> {
                    BogeySizes.BogeySize size = binding.size().getEntry();
                    return BogeyModelRenderer.forContraption(size, (style, wheelAngle) -> {
                        BogeyModelPlan plan = KuaYueBogeyModels.resolve(style, size.id());
                        return plan == null ? null : plan.bind(wheelAngle, true);
                    });
                },
                (context, partialTick, inContraption) -> new ProxyBogeyVisual(
                        context,
                        binding.size().getEntry(),
                        new KuaYueContraptionBogeyProxy()
                )
        );
    }
}
