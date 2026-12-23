package cn.kycraft.kuayue.interlocking;

import cn.kycraft.kuayue.interlocking.dispatch.StationMonitor;
import cn.kycraft.kuayue.interlocking.cbi.CbiEquipment;
import cn.kycraft.kuayue.interlocking.design.CbiOperatorMenu;
import cn.kycraft.kuayue.interlocking.design.CbiOperatorPackets;
import cn.kycraft.kuayue.interlocking.design.DesignMenu;
import cn.kycraft.kuayue.interlocking.design.RelayDispatch;
import cn.kycraft.kuayue.interlocking.design.RelayEquipment;
import cn.kycraft.kuayue.interlocking.dispatch.InterlockingDispatch;
import cn.kycraft.kuayue.storage.Workstation;
import com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@Context
public final class InterlockingModule {
    @Inject @Named("modEventBus")
    IEventBus modEventBus;
    @Inject @Named("forgeEventBus")
    IEventBus forgeEventBus;

    @PostConstruct
    public void init() {
        StationMonitor.register(CbiOperatorMenu::monitor);
        cn.kycraft.kuayue.interlocking.dispatch.StationFeed.register(CbiOperatorMenu.stationFeed());
        InterlockingDispatch.registerProvider(RelayDispatch::stations);
        RelayEquipment.register(modEventBus);
        CbiEquipment.register(modEventBus);
        modEventBus.addListener(RegisterPayloadHandlersEvent.class, DesignMenu::register);
        modEventBus.addListener(RegisterPayloadHandlersEvent.class, CbiOperatorPackets::register);
        PlayerUIMenuType.register(DesignMenu.ID, DesignMenu::new);
        PlayerUIMenuType.register(CbiOperatorMenu.ID, CbiOperatorMenu::new);
        Workstation.Programs.register(Workstation.Software.DESIGN, DesignMenu::open);
        Workstation.Programs.register(Workstation.Software.CBI, CbiOperatorMenu::open);
        forgeEventBus.addListener(DesignMenu::commands);
        forgeEventBus.addListener(CbiOperatorMenu::onContainerClosed);
    }
}
