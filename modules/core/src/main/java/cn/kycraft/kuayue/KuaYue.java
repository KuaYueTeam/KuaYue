package cn.kycraft.kuayue;

import io.micronaut.context.ApplicationContext;

import cn.kycraft.lattice.LatticeRegistry;
import cn.kycraft.lattice.inject.ModApplicationContext;
import cn.kycraft.lattice.registration.Registry;
import cn.kycraft.lattice.registration.data_driven.pipeline.RegistryClaim;

import net.minecraft.resources.ResourceLocation;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Shared module identity and services. The distribution owns the NeoForge entry point. */
public final class KuaYue {
    public static final String MODID = "kuayue";
    private static volatile ApplicationContext context;
    public static final Registry REGISTRY = LatticeRegistry.getRegistryOf(MODID);
    private static final Set<RegistryClaim.RegistryKey> RESERVED_CLAIMS =
            ConcurrentHashMap.newKeySet();

    private KuaYue() {}

    public static ApplicationContext getContext() {
        ApplicationContext current = context;
        if (current != null) return current;
        synchronized (KuaYue.class) {
            if (context == null) context = ModApplicationContext.create(KuaYue.class);
            return context;
        }
    }

    public static void setContext(ApplicationContext initialized) {
        context = initialized;
    }

    public static void reserveClaim(String registry, ResourceLocation id) {
        RESERVED_CLAIMS.add(new RegistryClaim.RegistryKey(registry, id));
    }

    public static Set<RegistryClaim.RegistryKey> reservedClaims() {
        return Set.copyOf(RESERVED_CLAIMS);
    }
}
