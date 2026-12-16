package cn.kycraft.kuayue.parts.core.panel.signage;

import cn.kycraft.kuayue.parts.KuaYueTrainPanelModule;
import cn.kycraft.kuayue.parts.core.panel.TrainPanelBlock;
import cn.kycraft.kuayue.parts.core.panel.door.OpenableTrainDoor;
import com.simibubi.create.api.behaviour.movement.MovementBehaviour;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import cn.kycraft.lattice.registration.minecraft.block_entity.BlockEntityReg;
import cn.kycraft.lattice.registration.minecraft.block_entity.BlockEntityRendererReg;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BlockEntityTypeAddBlocksEvent;

/**
 * Registers the host {@link TrainPanelSignageBlockEntity}, its renderer, and Create contraption
 * movement behaviour inside {@code :modules:train-parts}.
 */
@Context
public class TrainPanelSignageRegistries {

    public static final BlockEntityReg<TrainPanelSignageBlockEntity> EDITABLE_PANEL_BE =
            BlockEntityReg.of("editable_panel", TrainPanelSignageBlockEntity::new)
                    .validBlocks((id, block) -> block instanceof TrainPanelBlock)
                    .setParent(KuaYueTrainPanelModule.RUNTIME_REGISTRY_GROUP);

    public static final BlockEntityRendererReg<TrainPanelSignageBlockEntity> EDITABLE_PANEL_RENDERER =
            new BlockEntityRendererReg<TrainPanelSignageBlockEntity>(() -> TrainPanelSignageRenderer::new)
                    .withBlockEntity(EDITABLE_PANEL_BE::getEntry)
                    .setParent(EDITABLE_PANEL_BE);

    @Inject
    @Named("modEventBus")
    IEventBus modEventBus;

    @PostConstruct
    public void init() {
        modEventBus.addListener(TrainPanelSignageRegistries::onAddBlockEntityBlocks);
        TrainPanelSignageMovementBehaviour behaviour = new TrainPanelSignageMovementBehaviour();
        MovementBehaviour.REGISTRY.registerProvider(
                block -> (block instanceof TrainPanelBlock
                        && !OpenableTrainDoor.isDoor(block)
                        && TrainPanelSignageHost.supportsSignage(block.defaultBlockState()))
                        ? behaviour
                        : null
        );
        MovementBehaviour.REGISTRY.invalidate();
    }

    private static void onAddBlockEntityBlocks(BlockEntityTypeAddBlocksEvent event) {
        Block[] panels = BuiltInRegistries.BLOCK.stream()
                .filter(block -> block instanceof TrainPanelBlock)
                .toArray(Block[]::new);
        if (panels.length > 0) {
            event.modify(EDITABLE_PANEL_BE.getEntry(), panels);
        }
    }
}
