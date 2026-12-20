package cn.kycraft.kuayue.parts.bogeys.data;

import io.micronaut.context.annotation.Context;

import jakarta.annotation.PostConstruct;

import cn.kycraft.lattice.registration.data_driven.TypeHandlerRegistry;
import cn.kycraft.lattice.registration.data_driven.context.RegBuildContext;
import cn.kycraft.lattice.registration.data_driven.pipeline.DataDrivenBuildHooks;
import cn.kycraft.lattice.registration.data_driven.property.JsonPropertyParser;

import net.minecraft.world.level.block.SoundType;

/** Registers the stage-one bogey schemas and their KuaYue-specific property extension. */
@Context
public final class BogeyDataDrivenModule {
    /**
     * Installs bogey type handlers before Lattice processes the mod JSON index.
     */
    @PostConstruct
    public void init() {
        install();
    }

    private static boolean installed;

    public static synchronized void install() {
        if (installed) return;
        DataDrivenBuildHooks.registerFinalizer(
                "kuayue",
                (context, prepared) -> {
                    if (context instanceof RegBuildContext registrationContext) {
                        BogeyRuntimeRegistration.ensure(registrationContext);
                    }
                    return null;
                });
        JsonPropertyParser.getInstance()
                .registerCompiler(
                        "netherite_block",
                        (key, value) -> {
                            if (!value.isJsonPrimitive()
                                    || !value.getAsJsonPrimitive().isBoolean()
                                    || !value.getAsBoolean()) {
                                return null;
                            }
                            return properties -> {
                                properties.sound(SoundType.NETHERITE_BLOCK);
                                return properties;
                            };
                        });
        JsonPropertyParser.getInstance()
                .registerStrictCompiler(
                        "netherite_block",
                        value ->
                                value != null
                                        && value.isJsonPrimitive()
                                        && value.getAsJsonPrimitive().isBoolean());
        TypeHandlerRegistry.register(new BogeySizeTypeHandler());
        TypeHandlerRegistry.register(new BogeyMotionTypeHandler());
        TypeHandlerRegistry.register(new BogeyModelTypeHandler());
        TypeHandlerRegistry.register(new BogeyBlockTypeHandler());
        TypeHandlerRegistry.register(new BogeyStyleTypeHandler());
        TypeHandlerRegistry.register(new BogeyStyleVariantsTypeHandler());
        installed = true;
    }
}
