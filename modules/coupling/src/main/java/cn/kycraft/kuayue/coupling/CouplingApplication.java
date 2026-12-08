package cn.kycraft.kuayue.coupling;

import cn.kycraft.kuayue.coupling.client.CouplingClientSetup;
import cn.kycraft.kuayue.coupling.conductor.AllConductorTypes;
import cn.kycraft.kuayue.coupling.conductor.ConductorHelper;
import cn.kycraft.kuayue.coupling.conductor.DefaultConductorProvider;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.coupling.event.CouplingServerEvents;
import cn.kycraft.kuayue.coupling.event.TrainCrashEvent;
import cn.kycraft.kuayue.coupling.network.TrainCouplingPayloads;
import cn.kycraft.kuayue.coupling.schedule.ScheduleHandler;
import cn.kycraft.kuayue.spi.coupling.TrainCouplingHook;
import com.mojang.logging.LogUtils;
import com.simibubi.create.content.trains.entity.Train;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import net.createmod.catnip.data.Pair;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.slf4j.Logger;

@Context
public class CouplingApplication {

    private static final Logger LOGGER = LogUtils.getLogger();

    @Inject
    @Named("modEventBus")
    IEventBus modEventBus;

    @PostConstruct
    public void init() {
        AllConductorTypes.init();
        CouplingDeviceSystem.register();
        DefaultConductorProvider.registerBuiltinTags();
        modEventBus.addListener(RegisterPayloadHandlersEvent.class, TrainCouplingPayloads::register);
        NeoForge.EVENT_BUS.register(new CouplingServerEvents());
        if (FMLEnvironment.dist.isClient()) {
            CouplingClientSetup.register(modEventBus);
        }
        TrainCouplingHook.install(new TrainCouplingHook() {
            @Override
            public boolean onTrainCollision(Train train, Train other) {
                float trainSpeed = (float) train.speed;
                float otherSpeed = (float) other.speed;
                float deltaSpeed = Math.abs(trainSpeed - otherSpeed);
                if (deltaSpeed <= 0.0001f) {
                    return false;
                }
                float reverseCoefficient = Math.max(
                        0f,
                        Math.min(ConductorHelper.MAX_SAFE_COLLISION_SPEED / deltaSpeed, 1f)
                );
                Pair<Float, Float> speedAfterCrash =
                        ConductorHelper.momentumExchange(train, other, reverseCoefficient);
                if (speedAfterCrash == null) {
                    return false;
                }
                ConductorHelper.gentlyCrash(train, speedAfterCrash.getFirst());
                ConductorHelper.gentlyCrash(other, speedAfterCrash.getSecond());
                NeoForge.EVENT_BUS.post(new TrainCrashEvent(
                        train.id,
                        other.id,
                        deltaSpeed,
                        reverseCoefficient,
                        Pair.of(trainSpeed, otherSpeed),
                        speedAfterCrash
                ));
                return true;
            }

            @Override
            public void onTrainWrite(Train train, CompoundTag tag) {
                ScheduleHandler.get().saveScheduleHolder(train, tag);
            }

            @Override
            public void onTrainRead(Train train, CompoundTag tag) {
                ScheduleHandler.get().readScheduleHolder(train, tag);
            }
        });
        LOGGER.info("KuaYue coupling module initialized.");
    }
}
