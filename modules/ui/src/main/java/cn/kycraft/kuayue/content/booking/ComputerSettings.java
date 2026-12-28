package cn.kycraft.kuayue.content.booking;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class ComputerSettings {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();
    private static final ModConfigSpec.BooleanValue WORLD =
            BUILDER.comment("Show physical CRTs and allow sneak + use on them. Normal use opens the desktop fullscreen.")
                    .define("enableWorldComputerUI", true);
    static final ModConfigSpec SPEC = BUILDER.build();
    public static boolean world() { return !SPEC.isLoaded() || WORLD.get(); }
}
