package cn.kycraft.kuayue;

import io.micronaut.context.ApplicationContext;

import lib.kasuga.KasugaLibRegistry;
import lib.kasuga.inject.ModApplicationContext;
import lib.kasuga.registration.Registry;

/** Shared module identity and services. The distribution owns the NeoForge entry point. */
public final class KuaYue {
    public static final String MODID = "kuayue";
    public static final ApplicationContext context = ModApplicationContext.create(KuaYue.class);
    public static final Registry REGISTRY = KasugaLibRegistry.getRegistryOf(MODID);

    private KuaYue() {}

    public static ApplicationContext getContext() {
        return context;
    }
}
