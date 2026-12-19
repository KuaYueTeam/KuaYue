package cn.kycraft.kuayue.content.booking;

import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.commands.Commands;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Registers client entry points for the KuaYueOS desktop and its ticket programs. */
@Context
public class BookingUiModule {
    @Inject
    @Named("modEventBus")
    IEventBus modEventBus;

    @PostConstruct
    public void init() {
        TicketOfficeComputer.register(modEventBus);
        modEventBus.addListener(KynNetwork::register);
        KynServer.register();
        KynMailbox.register();
        if (FMLEnvironment.dist == Dist.CLIENT) {
            Client.register(modEventBus);
        }
    }

    private static class Client {
        /**
         * Setting {@code KUAYUE_BOOKING_PREVIEW=1} starts the workbench from the Minecraft title screen.
         */
        private static boolean preview;
        private static int previewTicks;
        private static net.minecraft.client.multiplayer.ClientPacketListener connection;
        private static KuaYueOsSession session;

        static void register(IEventBus modEventBus) {
            preview = System.getenv("KUAYUE_BOOKING_PREVIEW") != null;
            modEventBus.addListener(Client::registerIconReload);
            NeoForge.EVENT_BUS.addListener(Client::registerCommand);
            TicketOfficeComputerView.register(NeoForge.EVENT_BUS);
            NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ClientTickEvent.Post event) ->
                    TicketOfficeComputerPanel.updatePlacement());
            if (preview) {
                NeoForge.EVENT_BUS.addListener(Client::tickPreview);
            }
        }

        private static void registerIconReload(net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent event) {
            event.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener)
                    KuaYueDesktop::reloadIconOffsets);
        }

        private static void tickPreview(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
            var minecraft = Minecraft.getInstance();
            if (minecraft.screen instanceof net.minecraft.client.gui.screens.TitleScreen && ++previewTicks == 30) {
                launch(null, minecraft.screen);
            }
        }

        private static void registerCommand(RegisterClientCommandsEvent event) {
            var dispatcher = event.getDispatcher();
            dispatcher.register(Commands.literal("kuayueos2000").executes(context -> open(null)));
            dispatcher.register(Commands.literal("kuayue_ticket_office")
                    .then(Commands.literal("sale").executes(context -> open(KuaYueOsSession.SALE)))
                    .then(Commands.literal("refund").executes(context -> open(KuaYueOsSession.REFUND)))
                    .then(Commands.literal("reservation").executes(context -> open(KuaYueOsSession.RESERVATION)))
                    .then(Commands.literal("reservation_admin").executes(context -> open(KuaYueOsSession.RESERVATION_ADMIN)))
                    .then(Commands.literal("data_maintenance").executes(context -> open(KuaYueOsSession.DATA_MAINTENANCE)))
                    .then(Commands.literal("query").executes(context -> open(KuaYueOsSession.GENERAL_QUERY)))
                    .then(Commands.literal("routes").executes(context -> open(KuaYueOsSession.ROUTES)))
                    .then(Commands.literal("monitor").executes(context -> open(KuaYueOsSession.MONITOR)))
                    .then(Commands.literal("flash_report").executes(context -> open(KuaYueOsSession.FLASH_REPORT)))
                    .then(Commands.literal("electronic_reports").executes(context -> open(KuaYueOsSession.E_REPORTS)))
                    .then(Commands.literal("plans").executes(context -> open(KuaYueOsSession.PLANS)))
                    .then(Commands.literal("ticket_stock").executes(context -> open(KuaYueOsSession.TICKET_STOCK)))
                    .then(Commands.literal("front_audit").executes(context -> open(KuaYueOsSession.FRONT_AUDIT)))
                    .then(Commands.literal("revenue").executes(context -> open(KuaYueOsSession.REVENUE)))
                    .then(Commands.literal("emergency").executes(context -> open(KuaYueOsSession.EMERGENCY))));
        }

        private static int open(KuaYueOsSession.Program program) {
            var minecraft = Minecraft.getInstance();
            // Chat closes itself after the command. Open the window on the next client task.
            minecraft.tell(() -> launch(program, null));
            return 1;
        }

        private static void launch(KuaYueOsSession.Program program, Screen outside) {
            var minecraft = Minecraft.getInstance();
            try {
                if (session == null || connection != minecraft.getConnection()) {
                    connection = minecraft.getConnection();
                    session = null;
                    KuaYueOsRecovery.activate(null);
                    session = new KuaYueOsSession(outside);
                }
                KuaYueOsRecovery.activate(session);
                session.open(program);
            } catch (RuntimeException error) {
                KuaYueOsRecovery.failedLaunch(session, outside, () -> launch(program, outside), error);
            }
        }
    }
}
