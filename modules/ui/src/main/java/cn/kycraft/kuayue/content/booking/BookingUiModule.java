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

    /**
     * Opens the desktop on one ticket program. Used by client command branches that live in
     * another content module, which only need the launcher and not the session internals.
     */
    public static int openApplication(KuaYueOsSession.Program program) {
        return Client.open(program);
    }
}
