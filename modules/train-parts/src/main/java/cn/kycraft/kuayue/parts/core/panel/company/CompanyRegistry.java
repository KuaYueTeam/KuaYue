package cn.kycraft.kuayue.parts.core.panel.company;

import cn.kycraft.kuayue.parts.KuaYueTrainPanelModule;
import io.micronaut.context.annotation.Context;
import cn.kycraft.lattice.registration.RegistryGroup;
import cn.kycraft.lattice.registration.minecraft.block.BlockReg;
import cn.kycraft.lattice.registration.minecraft.block.BlockRegConfigurations;
import cn.kycraft.lattice.registration.minecraft.block_entity.BlockEntityReg;

@Context
public class CompanyRegistry {
    public static final RegistryGroup COMPANY_REGISTRY = new RegistryGroup()
            .configure(BlockRegConfigurations.adopt(block -> block
                    .noCollission()
                    .strength(1.5f, 3f)
                    .requiresCorrectToolForDrops()))
            .setParent(KuaYueTrainPanelModule.RUNTIME_REGISTRY_GROUP);

    public static final BlockReg<CompanyTrainPanel> COMPANY_TRAIN_PANEL =
            BlockReg.of("company_panel_block", CompanyTrainPanel::new)
                    .setParent(COMPANY_REGISTRY);

    public static final BlockReg<CompanyTrainDoor> COMPANY_TRAIN_DOOR =
            BlockReg.of("company_panel_door", CompanyTrainDoor::new)
                    .setParent(COMPANY_REGISTRY);

    public static final BlockReg<CompanyTrainDoor.Sliding> COMPANY_SLIDING_DOOR =
            BlockReg.of("company_panel_sliding_door", CompanyTrainDoor.Sliding::new)
                    .setParent(COMPANY_REGISTRY);

    public static final BlockReg<CompanyTrainSlab> COMPANY_FLOOR =
            BlockReg.of("company_panel_floor", p -> new CompanyTrainSlab(p, false))
                    .setParent(COMPANY_REGISTRY);

    public static final BlockReg<CompanyTrainSlab> COMPANY_CARPORT =
            BlockReg.of("company_panel_carport", p -> new CompanyTrainSlab(p, true))
                    .setParent(COMPANY_REGISTRY);

    public static final BlockEntityReg<CompanyTrainBlockEntity> COMPANY_TRAIN_BLOCK_ENTITY =
            BlockEntityReg.of("company_panel", CompanyTrainBlockEntity::new)
                    .validBlocks(
                            COMPANY_TRAIN_PANEL::getEntry,
                            COMPANY_TRAIN_DOOR::getEntry,
                            COMPANY_SLIDING_DOOR::getEntry,
                            COMPANY_FLOOR::getEntry,
                            COMPANY_CARPORT::getEntry
                    )
                    .setParent(COMPANY_REGISTRY);
}
