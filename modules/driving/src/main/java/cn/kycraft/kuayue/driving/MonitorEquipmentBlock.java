package cn.kycraft.kuayue.driving;

import com.simibubi.create.content.equipment.wrench.IWrenchable;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Fixed-role equipment; there is no user-built wiring graph. */
public final class MonitorEquipmentBlock extends Block implements EntityBlock, IWrenchable {
    public enum Kind {
        HOST,
        CREATE,
        KASUGA,
        LOCONAUTICS,
        SIMURAIL
    }

    private final Kind kind;

    public MonitorEquipmentBlock(Properties properties, Kind kind) {
        super(properties);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MonitorEquipmentBlockEntity(pos, state);
    }
}
