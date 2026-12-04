package cn.kycraft.kuayue.signage;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.parts.core.panel.TrainPanelBlock;
import cn.kycraft.kuayue.parts.core.panel.door.OpenableTrainDoor;
import cn.kycraft.kuayue.parts.core.panel.editable.TrainPanelEditableHooks;
import cn.kycraft.kuayue.signage.contraption.SignageMovementBehaviour;
import cn.kycraft.kuayue.signage.handler.SignagePanelHandler;
import cn.kycraft.kuayue.signage.init.SignageFactories;
import cn.kycraft.kuayue.signage.init.SignageRegistries;
import com.simibubi.create.api.behaviour.movement.MovementBehaviour;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import lib.kasuga.registration.RegistryGroup;
import net.neoforged.bus.api.IEventBus;

/**
 * Signage module bootstrap: registers data-driven signage item factories, KasugaLibNext
 * registries (block entity, renderer, menus, screens, payload), Create contraption movement
 * rendering, and hooks into {@code train-parts}.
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
        registerContraptionRendering();
    }

    private static void registerContraptionRendering() {
        SignageMovementBehaviour behaviour = new SignageMovementBehaviour();
        MovementBehaviour.REGISTRY.registerProvider(
                block -> (block instanceof TrainPanelBlock && !OpenableTrainDoor.isDoor(block)) ? behaviour : null
        );
        MovementBehaviour.REGISTRY.invalidate();
    }
}
