package cn.kycraft.kuayue.interlocking;

import cn.kycraft.kuayue.interlocking.design.DesignMenu;
import cn.kycraft.kuayue.interlocking.design.RelayDispatch;
import cn.kycraft.kuayue.interlocking.design.RelayEquipment;
import cn.kycraft.kuayue.interlocking.dispatch.InterlockingDispatch;
import cn.kycraft.kuayue.interlocking.survey.SurveyDesignEditor;
import com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@Context
public final class InterlockingModule implements SurveyDesignEditor {
    @Inject @Named("modEventBus")
    IEventBus modEventBus;
    @Inject @Named("forgeEventBus")
    IEventBus forgeEventBus;

    @PostConstruct
    public void init() {
        InterlockingDispatch.registerProvider(RelayDispatch::stations);
        RelayEquipment.register(modEventBus);
        modEventBus.addListener(RegisterPayloadHandlersEvent.class, DesignMenu::register);
        PlayerUIMenuType.register(DesignMenu.ID, DesignMenu::new);
        forgeEventBus.addListener(DesignMenu::commands);
    }

    @Override
    public void open(ServerPlayer player) {
        PlayerUIMenuType.openUI(player, DesignMenu.ID);
    }
}
