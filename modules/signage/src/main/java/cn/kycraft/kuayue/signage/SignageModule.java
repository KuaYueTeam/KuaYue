package cn.kycraft.kuayue.signage;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.signage.client.renderer.DefaultSignageRenderer;
import cn.kycraft.kuayue.signage.handler.SignagePanelHandler;
import cn.kycraft.kuayue.signage.init.SignageFactories;
import cn.kycraft.kuayue.signage.init.SignageRegistries;
import cn.kycraft.kuayue.spi.signage.SignageSpi;
import cn.kycraft.kuayue.spi.signage.client.SignageClientSpi;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import cn.kycraft.lattice.registration.RegistryGroup;
import net.neoforged.fml.loading.FMLEnvironment;

/**
 * Signage module bootstrap: registers data-driven signage item factories, KasugaLibNext
 * registries (creative tab, menus, screens, payload), and Signage SPI handlers/renderers in {@code core}.
 */
@Context
public class SignageModule {

    public static final RegistryGroup REGISTRY_GROUP = new RegistryGroup()
            .setParent(KuaYue.REGISTRY);

    @PostConstruct
    public void init() {
        SignageRegistries.init();
        SignageFactories.register();
        SignageSpi.registerInteractionHandler(new SignagePanelHandler());
        if (FMLEnvironment.dist.isClient()) {
            registerClientRenderer();
        }
    }

    private static void registerClientRenderer() {
        SignageClientSpi.registerRenderer(new DefaultSignageRenderer());
    }
}
