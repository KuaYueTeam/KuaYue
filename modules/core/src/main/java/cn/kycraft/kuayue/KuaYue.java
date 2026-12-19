package cn.kycraft.kuayue;

import io.micronaut.context.ApplicationContext;
import cn.kycraft.kuayue.packs.bootstrap.KuaYuePackBootstrap;
import cn.kycraft.kuayue.packs.bootstrap.KuaYueContentRegistrationProvider;
import cn.kycraft.kuayue.packs.network.PackSetConfigurationGate;
import cn.kycraft.kuayue.train.TrainDataDrivenModule;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.LatticeRegistry;
import cn.kycraft.lattice.inject.ModApplicationContext;
import cn.kycraft.lattice.core.resource.ResourceSystem;
import cn.kycraft.lattice.registration.Registry;
import cn.kycraft.lattice.registration.data_driven.DataDrivenRegistrationProviders;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@Mod(KuaYue.MODID)
public class KuaYue {
    public static final ApplicationContext context = ModApplicationContext.create(KuaYue.class);
    public static final String MODID = "kuayue";

    public static final Registry REGISTRY = LatticeRegistry.getRegistryOf(MODID);
    public KuaYue(IEventBus modEventBus, ModContainer modContainer) {
        modEventBus.addListener(RegisterPayloadHandlersEvent.class, PackSetConfigurationGate::registerPayloads);
        KuaYuePackBootstrap.initialize(FMLPaths.GAMEDIR.get(), modContainer, modEventBus);
        DataDrivenRegistrationProviders.install(
                MODID,
                KuaYueContentRegistrationProvider::build
        );
        TrainDataDrivenModule.install();
        ModApplicationContext.init(context, modEventBus, modContainer);
        modEventBus.addListener(AddPackFindersEvent.class, event ->
                KuaYuePackBootstrap.installResources(
                        Lattice.getBean(ResourceSystem.class)
                ));
        // Keep the setup hook for launch paths that do not build a PackRepository.
        modEventBus.addListener(FMLCommonSetupEvent.class, event ->
                event.enqueueWork(() -> KuaYuePackBootstrap.installResources(
                        Lattice.getBean(ResourceSystem.class)
                )));
    }

    public static ApplicationContext getContext() {
        return context;
    }
}
