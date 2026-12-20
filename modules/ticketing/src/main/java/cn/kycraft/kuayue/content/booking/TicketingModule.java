package cn.kycraft.kuayue.content.booking;

import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import net.minecraft.commands.Commands;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.common.NeoForge;

@Context
public final class TicketingModule {
    @jakarta.inject.Inject
    @jakarta.inject.Named("modEventBus")
    net.neoforged.bus.api.IEventBus modEventBus;
    @PostConstruct
    void init() {
        TicketPrinting.register(modEventBus);
        if (FMLEnvironment.dist == Dist.CLIENT) Client.register();
    }

    private static final class Client {
        static void register() {
            KuaYueOsPrograms.registerBuiltIns(BookingSession.PROGRAMS);
            KuaYueLocalPages.register(KuaYueLocalPages.TICKETS,
                    new KuaYueLocalPages.Page("网络售票", java.util.List.of(), java.util.List.of()));
            KuaYueBrowserSite.register(KuaYueWebTickets::new);
            NeoForge.EVENT_BUS.addListener(Client::commands);
        }

        private static void commands(RegisterClientCommandsEvent event) {
            var dispatcher = event.getDispatcher();
            dispatcher.register(Commands.literal("kuayue_ticket_office")
                    .then(Commands.literal("sale").executes(context -> BookingUiModule.openApplication(BookingSession.SALE)))
                    .then(Commands.literal("refund").executes(context -> BookingUiModule.openApplication(BookingSession.REFUND)))
                    .then(Commands.literal("reservation").executes(context -> BookingUiModule.openApplication(BookingSession.RESERVATION)))
                    .then(Commands.literal("reservation_admin").executes(context -> BookingUiModule.openApplication(BookingSession.RESERVATION_ADMIN)))
                    .then(Commands.literal("data_maintenance").executes(context -> BookingUiModule.openApplication(BookingSession.DATA_MAINTENANCE)))
                    .then(Commands.literal("query").executes(context -> BookingUiModule.openApplication(BookingSession.GENERAL_QUERY)))
                    .then(Commands.literal("routes").executes(context -> BookingUiModule.openApplication(BookingSession.ROUTES)))
                    .then(Commands.literal("monitor").executes(context -> BookingUiModule.openApplication(BookingSession.MONITOR)))
                    .then(Commands.literal("flash_report").executes(context -> BookingUiModule.openApplication(BookingSession.FLASH_REPORT)))
                    .then(Commands.literal("electronic_reports").executes(context -> BookingUiModule.openApplication(BookingSession.E_REPORTS)))
                    .then(Commands.literal("plans").executes(context -> BookingUiModule.openApplication(BookingSession.PLANS)))
                    .then(Commands.literal("ticket_stock").executes(context -> BookingUiModule.openApplication(BookingSession.TICKET_STOCK)))
                    .then(Commands.literal("front_audit").executes(context -> BookingUiModule.openApplication(BookingSession.FRONT_AUDIT)))
                    .then(Commands.literal("revenue").executes(context -> BookingUiModule.openApplication(BookingSession.REVENUE)))
                    .then(Commands.literal("emergency").executes(context -> BookingUiModule.openApplication(BookingSession.EMERGENCY))));
        }
    }
}
