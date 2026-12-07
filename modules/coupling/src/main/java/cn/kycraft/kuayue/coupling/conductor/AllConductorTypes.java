package cn.kycraft.kuayue.coupling.conductor;

import cn.kycraft.kuayue.KuaYue;
import net.minecraft.resources.ResourceLocation;

public final class AllConductorTypes {

    public static final ConductorType DUMMY = registerDefault("dummy");
    public static final ConductorType JAN = registerDefault("jan");
    public static final ConductorType LINK = registerDefault("link");
    public static final ConductorType SCREW_LINK = registerDefault("screw_link");
    public static final ConductorType SIMPLE = registerDefault("simple");
    public static final ConductorType LINKLESS = registerDefault("linkless");

    private AllConductorTypes() {}

    private static ConductorType registerDefault(String path) {
        return ConductorType.register(new ConductorType(
                ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, path),
                Conductor::new,
                Conductor::new
        ));
    }

    public static void init() {
        // Trigger static initialization of built-in conductor types.
    }
}
