package cn.kycraft.kuayue;

import cn.kycraft.kuayue.creative.KuaYueCreativeTabs;
import cn.kycraft.kuayue.train.TrainDataDrivenModule;

import com.mojang.logging.LogUtils;

import io.micronaut.context.annotation.Context;

import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;

import net.neoforged.fml.ModContainer;

import org.slf4j.Logger;

@Context()
public class KuaYueApplication {
    @Inject() ModContainer modContainer;
    Logger logger = LogUtils.getLogger();

    @PostConstruct
    public void init() {
        // Initialize the application
        logger.info("KuaYue initialized.");
        logger.info("Application ID:" + modContainer.getModId());
        modContainer.registerConfig(net.neoforged.fml.config.ModConfig.Type.SERVER,
                cn.kycraft.kuayue.storage.ComputerDisks.CONFIG, "kuayue-computer-server.toml");
        KuaYueCreativeTabs.init();
        TrainDataDrivenModule.install();
    }
}
