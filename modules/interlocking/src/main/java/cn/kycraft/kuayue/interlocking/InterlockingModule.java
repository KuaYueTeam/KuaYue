package cn.kycraft.kuayue.interlocking;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.storage.SoftwareReg;
import cn.kycraft.kuayue.dispatch.StationMonitor;
import cn.kycraft.kuayue.interlocking.cbi.CbiEquipment;
import cn.kycraft.kuayue.interlocking.design.CbiOperatorMenu;
import cn.kycraft.kuayue.interlocking.design.CbiOperatorPackets;
import cn.kycraft.kuayue.interlocking.design.DesignMenu;
import cn.kycraft.kuayue.interlocking.design.RelayDispatch;
import cn.kycraft.kuayue.interlocking.design.RelayEquipment;
import cn.kycraft.kuayue.interlocking.dispatch.InterlockingDispatch;
import com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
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
        cn.kycraft.kuayue.dispatch.StationFeed.register(CbiOperatorMenu.stationFeed());
        InterlockingDispatch.registerProvider(RelayDispatch::stations);
        RelayEquipment.register(modEventBus);
        CbiEquipment.register(modEventBus);
        modEventBus.addListener(RegisterPayloadHandlersEvent.class, DesignMenu::register);
        modEventBus.addListener(RegisterPayloadHandlersEvent.class, CbiOperatorPackets::register);
        PlayerUIMenuType.register(DesignMenu.ID, DesignMenu::new);
        PlayerUIMenuType.register(CbiOperatorMenu.ID, CbiOperatorMenu::new);
        SoftwareReg.of("design", "6502 联锁设计台", 3, DesignMenu::open).setParent(KuaYue.REGISTRY);
        SoftwareReg.of("cbi", "计算机联锁操表", 5, CbiOperatorMenu::open).setParent(KuaYue.REGISTRY);
        forgeEventBus.addListener(DesignMenu::commands);
        forgeEventBus.addListener(CbiOperatorMenu::onContainerClosed);
    }
}
