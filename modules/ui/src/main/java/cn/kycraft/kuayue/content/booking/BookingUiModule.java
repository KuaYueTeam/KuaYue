package cn.kycraft.kuayue.content.booking;

import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.bus.api.IEventBus;

/** Registers client entry points for the KuaYueOS desktop and its ticket programs. */
@Context
public class BookingUiModule {
    @Inject
    @Named("modEventBus")
    IEventBus modEventBus;

    @Inject net.neoforged.fml.ModContainer container;

    @PostConstruct
    public void init() {
        TicketOfficeComputer.register(modEventBus);
        ComputerHardware.register(modEventBus);
        container.registerConfig(net.neoforged.fml.config.ModConfig.Type.CLIENT, ComputerSettings.SPEC, "kuayue-computer-client.toml");
        modEventBus.addListener(KynNetwork::register);
        KynServer.register();
        KynMailbox.register();
        if (FMLEnvironment.dist == Dist.CLIENT) {
            cn.kycraft.kuayue.content.booking.client.BookingClient.register(modEventBus);
        }
    }
}
