package cn.kycraft.kuayue.content.booking;

import cn.kycraft.kuayue.storage.Workstation.Software;
import com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.*;
import java.util.*;

final class ComputerHardware {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("kuayue");
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("kuayue");
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, "kuayue");
    static final DeferredBlock<PeripheralBlock> READER = BLOCKS.register("ic_card_reader", () -> new PeripheralBlock(true));
    static final DeferredBlock<PeripheralBlock> PRINTER = BLOCKS.register("drawing_printer", () -> new PeripheralBlock(false));
    static final DeferredHolder<BlockEntityType<?>, BlockEntityType<OfficeDevice>> DEVICE =
            ENTITIES.register("office_device", () -> BlockEntityType.Builder.of(OfficeDevice::new,
                    TicketOfficeComputer.BLOCK.get(), READER.get(), PRINTER.get()).build(null));

    static void register(IEventBus bus) {
        ITEMS.registerSimpleBlockItem(READER);
        ITEMS.registerSimpleBlockItem(PRINTER);
        for (var program : Software.values())
            ITEMS.register(program.key() + "_floppy", () -> new Floppy(program));
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS)
                ITEMS.getEntries().forEach(item -> event.accept(item.get()));
        });
        bus.addListener(ComputerNetwork::register);
        PlayerUIMenuType.register(PrinterMenu.ID, p -> new PrinterMenu(null));
    }

    static final class Floppy extends Item {
        final Software program;
        Floppy(Software program) {
            super(new Properties().stacksTo(1));
            this.program = program;
        }

        @Override public InteractionResult useOn(UseOnContext context) {
            if (!(context.getLevel().getBlockEntity(context.getClickedPos()) instanceof OfficeDevice pc)
                    || !pc.computer()) return InteractionResult.PASS;
            if (context.getPlayer() instanceof ServerPlayer player)
                ComputerNetwork.show(player, pc, "install", program.name());
            return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
        }
    }
}
