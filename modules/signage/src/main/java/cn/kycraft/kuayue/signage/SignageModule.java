package cn.kycraft.kuayue.signage;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.parts.core.panel.editable.TrainPanelEditableHooks;
import cn.kycraft.kuayue.signage.client.SignageClientEvents;
import cn.kycraft.kuayue.signage.handler.SignagePanelHandler;
import cn.kycraft.kuayue.signage.init.SignageFactories;
import cn.kycraft.kuayue.signage.init.SignageRegistries;
import cn.kycraft.kuayue.signage.network.LaqueredBoardUpdatePayload;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import lib.kasuga.registration.RegistryGroup;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;

/**
 * Signage module bootstrap: registers data-driven signage item factories, editable panel
 * block entity / menu / network payloads, and hooks into {@code train-parts}.
 */
@Context
public class SignageModule {

    public static final RegistryGroup REGISTRY_GROUP = new RegistryGroup()
            .setParent(KuaYue.REGISTRY);

    @Inject
    @Named("modEventBus")
    IEventBus modEventBus;

    @PostConstruct
    public void init() {
        SignageFactories.register();
        SignageRegistries.init(modEventBus);
        TrainPanelEditableHooks.register(new SignagePanelHandler());
        modEventBus.addListener(LaqueredBoardUpdatePayload::register);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            SignageClientEvents.register(modEventBus);
        }
    }
}
