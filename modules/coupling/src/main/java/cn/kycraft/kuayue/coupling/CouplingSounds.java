package cn.kycraft.kuayue.coupling;

import cn.kycraft.kuayue.KuaYue;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class CouplingSounds {

    private static final DeferredRegister<SoundEvent> SOUND_EVENTS =
            DeferredRegister.create(Registries.SOUND_EVENT, KuaYue.MODID);

    public static final DeferredHolder<SoundEvent, SoundEvent> COUPLER =
            SOUND_EVENTS.register(
                    "coupler",
                    () -> SoundEvent.createVariableRangeEvent(
                            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "coupler")
                    )
            );

    private CouplingSounds() {}

    public static void register(IEventBus modEventBus) {
        SOUND_EVENTS.register(modEventBus);
    }
}
