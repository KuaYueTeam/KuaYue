package cn.kycraft.kuayue.update;

import cn.kycraft.kuayue.update.tds.BogeyWeightDeviceSystem;
import com.mojang.logging.LogUtils;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

/**
 * Entry point for the KuaYue {@code update} module, registering 2.0 TDS upgrade targets
 * and automatic 1.0 -> 2.0 migration hooks.
 */
@Context
public class UpdateApplication {

    private static final Logger LOGGER = LogUtils.getLogger();

    @PostConstruct
    public void init() {
        BogeyWeightDeviceSystem.register();
        NeoForge.EVENT_BUS.register(new UpdateServerEvents());
        LOGGER.info("KuaYue update module initialized.");
    }
}
