package cn.kycraft.kuayue.parts.tracks;

import cn.kycraft.kuayue.parts.KuaYueTrainPanelModule;
import cn.kycraft.kuayue.parts.tracks.data.TrackTypeHandler;

import com.simibubi.create.AllBlocks;

import io.micronaut.context.annotation.Context;

import jakarta.annotation.PostConstruct;

import cn.kycraft.lattice.registration.data_driven.TypeHandlerRegistry;
import cn.kycraft.lattice.registration.minecraft.creative_tab.CreativeTabReg;

import net.minecraft.network.chat.Component;

/**
 * Registers KuaYue's track data-driven handler and owns the creative tab used by track items.
 *
 * <p>The handler is registered while the Micronaut context is initialized. Lattice's JSON loader
 * resolves handlers later, when the mod registry is dispatched, so the track definition is
 * available during the normal data-driven registration pass.
 */
@Context
public final class TrackDataDrivenModule {

    /**
     * Registers the {@code tracks} handler before Lattice processes the mod's JSON index.
     */
    public static final CreativeTabReg KUAYUE_TEMP_TAB =
            new CreativeTabReg("kuayue_temp_tab")
                    .title(Component.literal("Kuayue Test"))
                    .icon(() -> AllBlocks.RAILWAY_CASING.asStack())
                    .displayItems((params, output) -> {})
                    .setParent(KuaYueTrainPanelModule.RUNTIME_REGISTRY_GROUP);

    /** Registers the {@code tracks} handler before Lattice processes the mod's JSON index. */
    @PostConstruct
    public void registerHandler() {
        install();
    }

    private static boolean installed;

    public static synchronized void install() {
        if (installed) return;
        TypeHandlerRegistry.register(new TrackTypeHandler());
        installed = true;
    }
}
