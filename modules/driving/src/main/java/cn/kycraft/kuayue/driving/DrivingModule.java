package cn.kycraft.kuayue.driving;

import cn.kycraft.kuayue.interlocking.signal.circuit.InsulatorPassageEvent;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;

@Context
public final class DrivingModule {
    @Inject
    ModContainer modContainer;
    @Inject @Named("modEventBus")
    IEventBus modEventBus;
    @Inject @Named("forgeEventBus")
    IEventBus forgeEventBus;

    @PostConstruct
    public void init() {
        modContainer.registerConfig(ModConfig.Type.SERVER, LkjConfig.SPEC, "kuayue-lkj-server.toml");
        cn.kycraft.kuayue.driving.workspace.LkjWorkspaceMenu.registerSoftware();
        CabModule.register(modEventBus);
        forgeEventBus.addListener(this::insulatedPassage);
        forgeEventBus.addListener(CarriageScale::block);
    }

    private void insulatedPassage(InsulatorPassageEvent event) {
        var car = event.train().findCarriage(event.axle().carriageId());
        var monitor = car == null ? null : car.getSystem(MonitorModule.DEVICE);
        if (monitor != null) monitor.insulatedPassage(event.axle(), event.joint());
    }
}
