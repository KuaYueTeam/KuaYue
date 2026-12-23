package cn.kycraft.kuayue.content.booking;

import cn.kycraft.kuayue.storage.Workstation;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.*;

public record TerminalPrinter(Workstation computer, SimpleContainer tray) {
    public static TerminalPrinter install(ServerLevel level, BlockPos pos) {
        level.setBlockAndUpdate(pos, TicketOfficeComputer.BLOCK.get().defaultBlockState());
        level.setBlockAndUpdate(pos.east(), ComputerHardware.PRINTER.get().defaultBlockState());
        var computer = (OfficeDevice) level.getBlockEntity(pos);
        var printer = (OfficeDevice) level.getBlockEntity(pos.east());
        computer.installed.add(Workstation.Software.DESIGN);
        return new TerminalPrinter(computer.connect(Workstation.Software.DESIGN), printer.slots);
    }
}
