package cn.kycraft.kuayue.distribution;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.spi.ui.SharedPanel;
import cn.kycraft.kuayue.notice.NightlyNoticeNetwork;
import cn.kycraft.kuayue.notice.NightlyNoticeServerEvents;
import cn.kycraft.kuayue.packs.bootstrap.KuaYueContentRegistrationProvider;
import cn.kycraft.kuayue.packs.bootstrap.KuaYuePackBootstrap;
import cn.kycraft.kuayue.packs.network.PackSetConfigurationGate;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.core.resource.ResourceSystem;
import cn.kycraft.lattice.inject.ModApplicationContext;
import cn.kycraft.lattice.registration.data_driven.DataDrivenRegistrationProviders;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@Mod(KuaYue.MODID)
public final class KuaYueMod {
    public KuaYueMod(IEventBus modEventBus, ModContainer modContainer) {
        modEventBus.addListener(
                RegisterPayloadHandlersEvent.class, PackSetConfigurationGate::registerPayloads);
        modEventBus.addListener(
                RegisterPayloadHandlersEvent.class, NightlyNoticeNetwork::registerPayloads);
        NeoForge.EVENT_BUS.addListener(
                PlayerEvent.PlayerLoggedInEvent.class,
                NightlyNoticeServerEvents::onPlayerLoggedIn);
        modEventBus.addListener(RegisterPayloadHandlersEvent.class, SharedPanel::register);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post.class, SharedPanel::tick);
        KuaYuePackBootstrap.initialize(FMLPaths.GAMEDIR.get(), modContainer, modEventBus);
        DataDrivenRegistrationProviders.install(
                KuaYue.MODID, KuaYueContentRegistrationProvider::build);
        // Content registration can be triggered by any eager application bean.
        // Install all definition providers before starting that context.
        cn.kycraft.kuayue.dispatch.document.RailwayForms.register(modEventBus);
        cn.kycraft.kuayue.train.TrainDataDrivenModule.install();
        cn.kycraft.kuayue.parts.core.factory.BlockFactories.install();
        cn.kycraft.kuayue.parts.bogeys.data.BogeyDataDrivenModule.install();
        cn.kycraft.kuayue.parts.tracks.TrackDataDrivenModule.install();
        var context = ModApplicationContext.create(KuaYue.class);
        KuaYue.setContext(context);
        ModApplicationContext.init(context, modEventBus, modContainer);
        // Required services for the complete distribution, after eager bean initialization.
        cn.kycraft.kuayue.storage.Workstation.Programs.verify();
        cn.kycraft.kuayue.dispatch.StationFeed.provider();
        cn.kycraft.kuayue.dispatch.StationFeed.advice();
        cn.kycraft.kuayue.spi.coupling.TrainCouplingHook.get();
        KuaYue.REGISTRY.register(modEventBus);
        if (net.neoforged.fml.loading.FMLEnvironment.dist
                == net.neoforged.api.distmarker.Dist.CLIENT) {
            KuaYue.REGISTRY.registerClient(modEventBus);
            cn.kycraft.kuayue.dispatch.document.client.RailwayFormRenderer.register(modEventBus);
        }
        modEventBus.addListener(
                AddPackFindersEvent.class,
                event ->
                        KuaYuePackBootstrap.installResources(
                                Lattice.getBean(ResourceSystem.class)));
        // Keep the setup hook for launch paths that do not build a PackRepository.
        modEventBus.addListener(
                FMLCommonSetupEvent.class,
                event ->
                        event.enqueueWork(
                                () ->
                                        KuaYuePackBootstrap.installResources(
                                                Lattice.getBean(ResourceSystem.class))));
    }
}
