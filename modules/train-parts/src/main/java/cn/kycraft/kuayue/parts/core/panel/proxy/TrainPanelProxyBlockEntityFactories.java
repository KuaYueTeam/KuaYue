package cn.kycraft.kuayue.parts.core.panel.proxy;

import com.google.gson.JsonObject;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.factory.FactoryRegistry;
import cn.kycraft.lattice.registration.minecraft.block_entity.BlockEntityReg;
import cn.kycraft.lattice.rendering.models.mc.proxies.BlockEntityProxyDefinitions;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelBlockFactories;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

@Context
public final class TrainPanelProxyBlockEntityFactories {
    public static final String BE_TYPE = "train_panel_proxy_be";
    private static final Map<Block, BlockEntityType<?>> PANEL_TYPES = new ConcurrentHashMap<>();

    static @Nullable BlockEntity createEntity(BlockPos pos, BlockState state) {
        BlockEntityType<?> type = PANEL_TYPES.get(state.getBlock());
        return type == null ? null : type.create(pos, state);
    }

    /** Returns whether a data-driven panel proxy owns this block entity type. */
    public static boolean isPanelProxy(BlockEntityType<?> type) {
        return PANEL_TYPES.containsValue(type);
    }

    @PostConstruct
    public void init() {
        FactoryRegistry.registerBlockEntity(BE_TYPE, TrainPanelProxyBlockEntityFactories::create);
    }

    private static Reg<?, ?> create(
            String id,
            Supplier<Block[]> validBlocks,
            @Nullable JsonObject params
    ) {
        ProxyModelBlockFactories.ModelSettings settings =
                ProxyModelBlockFactories.parseModelSettings(params);
        BlockEntityReg<TrainPanelProxyBlockEntity> registration =
                new BlockEntityReg<>(
                        id,
                        reg -> (pos, state) -> new TrainPanelProxyBlockEntity(
                                reg.getEntry(),
                                pos,
                                state,
                                settings
                        )
                );
        registration.withProperty(Collection.class, values -> {
            values.addAll(Arrays.asList(validBlocks.get()));
            return values;
        });
        registration.onRegistered(type -> {
            for (Block block : validBlocks.get()) {
                settings.selection().validate(block.defaultBlockState());
                PANEL_TYPES.put(block, type);
            }
            BlockEntityProxyDefinitions.register(
                    type,
                    registration.getResourceLocation(),
                    TrainPanelProxyBlockEntity::createComposition
            );
        });
        return registration;
    }
}
