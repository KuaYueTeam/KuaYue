package cn.kycraft.kuayue.radio;

import io.micronaut.context.annotation.Context;
import jakarta.inject.Named;
import net.neoforged.bus.api.IEventBus;

/** Install the shared GSM-R network, its equipment and network payloads on the mod bus. */
@Context
public final class RadioModule {
    /** Register once during common module construction on each physical side. */
    public RadioModule(@Named("modEventBus") IEventBus bus) {
        GsmEquipment.register(bus);
    }
}
