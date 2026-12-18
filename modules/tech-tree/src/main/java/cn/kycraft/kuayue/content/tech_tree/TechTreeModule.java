package cn.kycraft.kuayue.content.tech_tree;

import cn.kycraft.kuayue.content.tech_tree.block.BlueprintTableRegistry;
import cn.kycraft.kuayue.content.tech_tree.data.TechTreeReloadHandler;
import cn.kycraft.kuayue.content.tech_tree.net.TechTreeRpc;
import cn.kycraft.kuayue.parts.bogeys.data.BogeyDataDrivenModule;
import cn.kycraft.kuayue.parts.tracks.TrackDataDrivenModule;
import io.micronaut.context.annotation.Context;

import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;

import cn.kycraft.lattice.registration.Registry;
import cn.kycraft.lattice.registration.data_driven.reload.ReloadHandlerRegistry;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Tech tree bootstrap.
 *
 * <p>Order matters: the table (the tree's only entry point), the RPC endpoints, the player
 * attachment and the data-driven reload handler are registered before the first resource reload
 * resolves any {@code tech_tree} json.</p>
 */
@Context
public class TechTreeModule {

    // Registry attachment can start pack preflight immediately; construct these handlers first.
    @Inject
    public BogeyDataDrivenModule bogeyDataDrivenModule;

    @Inject
    public TrackDataDrivenModule trackDataDrivenModule;

    @Inject
    @Named("modEventBus")
    public IEventBus modEventBus;

    @PostConstruct
    public void init() {
        TechTreeAttachments.init(modEventBus);
        TechTreeRpc.register(TechTreeSystem.REGISTRY);
        BlueprintTableRegistry.init();
        ReloadHandlerRegistry.register(new TechTreeReloadHandler(TechTreeManager.get()));
        NeoForge.EVENT_BUS.register(AdvancementProgressListener.class);
        if (net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT) {
            TechTreeKeyMappings.register(modEventBus);
            TechTreeClientEvents.register();
        }
        TechTreeSystem.LOGGER.info("KuaYue tech tree ready.");
    }

    /** Exposes the registry root so the main mod can hang it under its own tree if it wants to. */
    public static Registry registry() {
        return TechTreeSystem.REGISTRY;
    }
}
