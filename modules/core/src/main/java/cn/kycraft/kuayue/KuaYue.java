package cn.kycraft.kuayue;

import io.micronaut.context.ApplicationContext;

import cn.kycraft.lattice.LatticeRegistry;
import cn.kycraft.lattice.inject.ModApplicationContext;
import cn.kycraft.lattice.registration.Registry;

/** Shared module identity and services. The distribution owns the NeoForge entry point. */
public final class KuaYue {
    public static final String MODID = "kuayue";
    public static final ApplicationContext context = ModApplicationContext.create(KuaYue.class);
    public static final Registry REGISTRY = LatticeRegistry.getRegistryOf(MODID);

    private KuaYue() {}

    public static ApplicationContext getContext() {
        return context;
    }
}
