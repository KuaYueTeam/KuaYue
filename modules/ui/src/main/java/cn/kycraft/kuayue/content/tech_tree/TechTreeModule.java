package cn.kycraft.kuayue.content.tech_tree;

import cn.kycraft.kuayue.content.tech_tree.net.TechTreeRpc;
import cn.kycraft.kuayue.parts.bogeys.data.BogeyDataDrivenModule;
import cn.kycraft.kuayue.parts.tracks.TrackDataDrivenModule;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import lib.kasuga.registration.Registry;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddReloadListenerEvent;

/**
 * Tech tree bootstrap.
 *
 * <p>Order matters: the table (the tree's only entry point), the RPC endpoints and the player
 * attachment are registered before the first resource reload resolves any {@code tech_tree} json.</p>
 */
@Context
public class TechTreeModule {

    // Registry attachment can start pack preflight immediately; construct these handlers first.
    @Inject
    BogeyDataDrivenModule bogeyDataDrivenModule;

    @Inject
    TrackDataDrivenModule trackDataDrivenModule;

    @Inject
    @Named("modEventBus")
    IEventBus modEventBus;

    @PostConstruct
    public void init() {
        TechTreeAttachments.init(modEventBus);
        TechTreeRpc.register(TechTreeSystem.REGISTRY);
        BlueprintTableRegistry.init();
        NeoForge.EVENT_BUS.addListener(this::onAddReloadListener);
        NeoForge.EVENT_BUS.register(AdvancementProgressListener.class);
        if (net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT) {
            TechTreeClientEvents.register();
        }
        TechTreeSystem.LOGGER.info("KuaYue tech tree ready.");
    }

    private void onAddReloadListener(AddReloadListenerEvent event) {
        event.addListener(TechTreeManager.get());
        // The cover directory is only read on the client, but the reload event is shared; the listener is
        // harmless on a dedicated server (no covers resolve to a texture there) and keeps one code path.
        event.addListener(BlueprintCoverManager.get());
    }

    /** Exposes the registry root so the main mod can hang it under its own tree if it wants to. */
    static Registry registry() {
        return TechTreeSystem.REGISTRY;
    }
}
