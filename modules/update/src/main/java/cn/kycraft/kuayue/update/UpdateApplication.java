package cn.kycraft.kuayue.update;

import cn.kycraft.kuayue.parts.core.panel.signage.PanelSignage;
import cn.kycraft.kuayue.update.alias.LegacyAliasRegistrar;
import cn.kycraft.kuayue.update.tds.BogeyWeightDeviceSystem;
import com.mojang.logging.LogUtils;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

/**
 * Entry point for the KuaYue {@code update} module, registering 1.0 -> 2.0 NeoForge registry aliases,
 * 2.0 TDS upgrade targets, and automatic migration lifecycle hooks.
 */
@Context
public class UpdateApplication {

    private static final Logger LOGGER = LogUtils.getLogger();

    @Inject
    @Named("modEventBus")
    IEventBus modEventBus;

    @PostConstruct
    public void init() {
        modEventBus.addListener(LegacyAliasRegistrar::onRegister);
        PanelSignage.registerLegacyReader(UpdateManager.getInstance().signageUpgrader()::readDocument);
        BogeyWeightDeviceSystem.register();
        NeoForge.EVENT_BUS.register(new UpdateServerEvents());
        LOGGER.info("KuaYue update module initialized.");
    }
}
